package com.grinderwolf.swm.plugin.world;

import com.grinderwolf.swm.api.exceptions.SlimeException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import com.grinderwolf.swm.plugin.SWMPlugin;
import com.grinderwolf.swm.plugin.config.Messages;
import com.grinderwolf.swm.plugin.format.RegionIndex;
import com.grinderwolf.swm.plugin.format.WorldSnapshot;
import com.grinderwolf.swm.plugin.memory.LegacyStorage;
import com.grinderwolf.swm.plugin.memory.MemoryHandover;
import com.grinderwolf.swm.plugin.memory.MemoryStorage;
import com.grinderwolf.swm.plugin.memory.PathStorage;
import com.grinderwolf.swm.plugin.server.ChunkFlusher;
import com.grinderwolf.swm.plugin.server.DragonBattles;
import com.grinderwolf.swm.plugin.server.GameRules;
import com.grinderwolf.swm.plugin.server.ServerVersion;
import com.grinderwolf.swm.plugin.server.SpawnPoints;
import com.grinderwolf.swm.plugin.server.VoidGenerators;
import com.grinderwolf.swm.plugin.server.WorldLayout;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Adds slime worlds to the server, and stores and removes them again.
 */
public final class WorldManager implements Listener {

    private static final String MARKER_NAME = "name", MARKER_SOURCE = "source", MARKER_READ_ONLY = WorldFolder.READ_ONLY,
            MARKER_STORED = WorldFolder.STORED, MARKER_PROPERTY = "property.";

    /** A world that is part of the server. */
    private static final class ActiveWorld {

        private final SlimeWorldImpl world;
        private final World bukkitWorld;
        private final Object handle;
        private final WorldFolder folder;
        /** Set while the world is unloaded by this class, which then takes care of everything by itself. */
        private boolean unloading;
        /** Whether an automatic save of this world isn't done yet. Only used on the main thread. */
        private boolean saving;
        /** What the data source contains, or null if that's not known. */
        private volatile Stored stored;

        private ActiveWorld(SlimeWorldImpl world, World bukkitWorld, Object handle, WorldFolder folder) {
            this.world = world;
            this.bukkitWorld = bukkitWorld;
            this.handle = handle;
            this.folder = folder;
        }
    }

    /** Describes a stored state of a world, to find out whether there's anything new to store. */
    private static final class Stored {

        private final RegionIndex index;
        private final Map<String, Object> extra;

        private Stored(RegionIndex index, Map<String, Object> extra) {
            this.index = index;
            this.extra = extra;
        }

        private boolean isUnchanged(RegionIndex newIndex, Map<String, Object> newExtra) {
            return extra.equals(newExtra) && index.isUnchanged(newIndex);
        }
    }

    private final SWMPlugin plugin;
    private final int dataVersion;
    private final WorldLayout layout;
    private final ChunkFlusher flusher;
    private final Map<String, ActiveWorld> active = new ConcurrentHashMap<>();
    /** Names of the worlds whose folder is being created or deleted. */
    private final Set<String> busy = ConcurrentHashMap.newKeySet();
    /** Names of the worlds whose folder was created without any chunks. */
    private final Set<String> withoutFiles = ConcurrentHashMap.newKeySet();
    /** The world that is being added to the server. Only used on the main thread. */
    private SlimeWorldImpl generating;
    private WorldFolder generatingFolder;
    private RegionIndex generatingIndex;
    private volatile boolean memoryUnsupported;
    /** Everything that is stored goes through a single thread, so older data can never replace newer. */
    private final ExecutorService storage = Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "RSWM storage"));

    public WorldManager(SWMPlugin plugin, int dataVersion) {
        this.plugin = plugin;
        this.dataVersion = dataVersion;
        this.layout = WorldLayout.detect();
        this.flusher = new ChunkFlusher(plugin.getLogger());

        // These open region files by their name, so there's no way to give them anything else
        if (plugin.getSettings().isInMemory() && dataVersion >= ServerVersion.V1_13 && dataVersion < ServerVersion.V1_18) {
            memoryUnsupported = true;
            plugin.getLogger().info("Worlds can't be kept in memory on this server version, so temporary folders are used instead.");
        }
    }

    public WorldLayout getLayout() {
        return layout;
    }

    private boolean isInMemory() {
        return plugin.getSettings().isInMemory() && !memoryUnsupported;
    }

    private boolean isLegacy() {
        return dataVersion < ServerVersion.V1_13;
    }

    /**
     * Returns whether worlds are given to the server as region files, no matter where they are.
     */
    public boolean needsRegionFiles() {
        return !isInMemory() || !isLegacy();
    }

    private static String key(String worldName) {
        return worldName.toLowerCase(Locale.ROOT);
    }

    public SlimeWorldImpl getActiveWorld(String worldName) {
        ActiveWorld world = active.get(key(worldName));
        return world == null ? null : world.world;
    }

    // Generating worlds

    /**
     * Writes the temporary folder of a world. Can be called from any thread.
     */
    public void prepare(SlimeWorldImpl world) throws IOException {
        String name = world.getName();

        if (Bukkit.getWorld(name) != null || !busy.add(key(name))) {
            throw new IllegalArgumentException(Messages.get("reason.already-loaded", "world", name));
        }

        try {
            // Paper 26.1+ would move a traditional world with that name to where the temporary folder goes
            File traditional = new File(Bukkit.getWorldContainer(), name);

            if (layout == WorldLayout.SHARED && traditional.exists()) {
                throw WorldFolder.conflict(traditional);
            }

            World.Environment environment = getEnvironment(world.getPropertyMap());
            Object id = world.getExtra().get(SlimeWorldImpl.UUID_KEY);
            UUID uuid = world.isPersistent() && id instanceof String ? UUID.fromString((String) id) : null;

            boolean memory = isInMemory();
            Properties marker = createMarker(world, memory);

            if (memory) {
                marker.setProperty(WorldFolder.IN_MEMORY, "true");
                withoutFiles.add(key(name));
            }

            createFolder(name, environment).create(memory ? Collections.emptyMap() : world.getFiles(dataVersion), marker, uuid);
        } catch (IOException | RuntimeException ex) {
            deleteParents(layout.getRoot(name));
            withoutFiles.remove(key(name));
            busy.remove(key(name));
            throw ex;
        }
    }

    private WorldFolder createFolder(String worldName, World.Environment environment) {
        return new WorldFolder(layout.getContainer(), layout.getRoot(worldName), layout.getDimension(worldName, environment));
    }

    private static World.Environment getEnvironment(SlimePropertyMap properties) {
        return World.Environment.valueOf(properties.getValue(SlimeProperties.ENVIRONMENT).toUpperCase(Locale.ROOT));
    }

    /**
     * Gives up a world that has been loaded, but will not be generated.
     */
    public void release(SlimeWorldImpl world) {
        if (getActiveWorld(world.getName()) == world) {
            return;
        }

        plugin.forget(world);

        try {
            unlock(world);
        } catch (IOException | SlimeException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to unlock world " + world.getName(), ex);
        }
    }

    /**
     * Undoes {@link #prepare(SlimeWorldImpl)}.
     */
    public void discard(SlimeWorldImpl world) {
        deleteFolder(layout.getRoot(world.getName()));
        withoutFiles.remove(key(world.getName()));
        busy.remove(key(world.getName()));
    }

    /**
     * Adds a world to the server, once it has been prepared. Must be called on the main thread.
     */
    public World generate(SlimeWorldImpl world) {
        SlimePropertyMap properties = world.getPropertyMap();
        World.Environment environment = getEnvironment(properties);
        WorldFolder folder = createFolder(world.getName(), environment);

        try {
            WorldCreator creator = new WorldCreator(world.getName())
                    .environment(environment)
                    .generator(VoidGenerators.create(properties))
                    .generateStructures(false);
            WorldType type = WorldType.getByName(properties.getValue(SlimeProperties.WORLD_TYPE));

            if (type != null) {
                creator.type(type);
            }

            generating = world;
            generatingFolder = folder;
            generatingIndex = null;
            World bukkitWorld = Bukkit.createWorld(creator);

            if (bukkitWorld == null) {
                throw new IllegalArgumentException(Messages.get("reason.refused", "world", world.getName()));
            }

            if (withoutFiles.contains(key(world.getName()))) { // The server would think that the world is empty
                Bukkit.unloadWorld(bukkitWorld, false);
                throw new IllegalStateException("The server did not announce world " + world.getName());
            }

            ActiveWorld activeWorld = new ActiveWorld(world, bukkitWorld, getHandle(bukkitWorld), folder);
            active.put(key(world.getName()), activeWorld);

            if (environment == World.Environment.THE_END && !properties.getValue(SlimeProperties.DRAGON_BATTLE)) {
                try {
                    DragonBattles.disable(activeWorld.handle);
                } catch (ReflectiveOperationException | RuntimeException ex) {
                    plugin.getLogger().log(Level.WARNING, "Failed to turn off the dragon battle of world " + world.getName(), ex);
                }
            }

            applyProperties(world, bukkitWorld, folder.isInMemory());

            try {
                Map<String, Map<String, byte[]>> files = folder.isInMemory() && isLegacy() ? null : world.getFiles(dataVersion);
                activeWorld.stored = new Stored(folder.isInMemory() ? generatingIndex : RegionIndex.of(files), world.getComparable(captureExtra(activeWorld)));
                world.releaseChunks(files);
            } catch (IOException ex) { // Only means that more memory is used and that it's stored once more than necessary
                plugin.getLogger().log(Level.WARNING, "Failed to release the chunks of world " + world.getName(), ex);
            }

            return bukkitWorld;
        } catch (RuntimeException ex) {
            if (Bukkit.getWorld(world.getName()) == null) {
                deleteFolder(folder.getRoot());
            }

            throw ex;
        } finally {
            generating = null;
            generatingFolder = null;
            withoutFiles.remove(key(world.getName()));
            busy.remove(key(world.getName()));
        }
    }

    private void applyProperties(SlimeWorldImpl world, World bukkitWorld, boolean inMemory) {
        SlimePropertyMap properties = world.getPropertyMap();
        WorldState.apply(bukkitWorld, world.getExtra().get(SlimeWorldImpl.STATE));
        GameRules.setAll(bukkitWorld, properties.getValue(SlimeProperties.GAME_RULES));

        // Servers never release the chunks of worlds that aren't saved. In memory, saving doesn't
        // touch the disk, and what it writes is thrown away once a read-only world is unloaded
        bukkitWorld.setAutoSave(inMemory || !world.isReadOnly());
        bukkitWorld.setDifficulty(Difficulty.valueOf(properties.getValue(SlimeProperties.DIFFICULTY).toUpperCase(Locale.ROOT)));
        bukkitWorld.setSpawnFlags(properties.getValue(SlimeProperties.ALLOW_MONSTERS), properties.getValue(SlimeProperties.ALLOW_ANIMALS));
        bukkitWorld.setPVP(properties.getValue(SlimeProperties.PVP));
        SpawnPoints.apply(bukkitWorld, properties);
    }

    private static Object getHandle(World world) {
        try {
            return world.getClass().getMethod("getHandle").invoke(world);
        } catch (ReflectiveOperationException ex) {
            return world;
        }
    }

    /**
     * Loading the chunks around the spawn is what takes the longest when creating a world, and
     * there's no need for it: they're loaded once players get there.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    @SuppressWarnings("deprecation")
    public void onWorldInit(WorldInitEvent event) {
        if (busy.contains(key(event.getWorld().getName()))) {
            try {
                event.getWorld().setKeepSpawnInMemory(false);
            } catch (RuntimeException | LinkageError ignored) { // Newer versions don't have spawn chunks at all
            }
        }

        if (generating != null && generating.getName().equalsIgnoreCase(event.getWorld().getName())
                && withoutFiles.contains(key(generating.getName()))) {
            try {
                provideChunks(getHandle(event.getWorld()));
                withoutFiles.remove(key(generating.getName()));
            } catch (IOException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to provide the chunks of world " + generating.getName(), ex);
            }
        }
    }

    /**
     * Gives the server the chunks of a world whose folder doesn't contain them. This is the last moment before it reads them.
     */
    private void provideChunks(Object handle) throws IOException {
        try {
            MemoryStorage memory = isLegacy() ? new LegacyStorage(handle, generatingFolder.getDimension(), generating.getSnapshot().getChunks(WorldSnapshot.REGION))
                    : new PathStorage(handle, generatingFolder.getRoot(), generatingFolder.getDimension(), generating.getFiles(dataVersion));
            generatingFolder.setMemory(memory);
            generatingIndex = generatingFolder.index();
        } catch (MemoryStorage.UnsupportedServerException ex) {
            memoryUnsupported = true;
            plugin.getLogger().log(Level.WARNING, "Worlds can't be kept in memory on this server, so temporary folders are used instead. ("
                    + ex.getMessage() + ")", isLegacy() ? null : ex); // Newer servers can change, so the details matter
            generatingFolder.writeChunks(generating.getFiles(dataVersion));
            generatingFolder.writeMarker(createMarker(generating, false));
        }
    }

    // Storing worlds

    private void requireMainThread() {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("Worlds can only be saved and unloaded on the main thread!");
        }
    }

    /**
     * Collects what the server doesn't store inside chunks.
     */
    private Map<String, Object> captureExtra(ActiveWorld world) {
        Map<String, Object> extra = new LinkedHashMap<>(world.world.getExtra());
        extra.put(SlimeWorldImpl.UUID_KEY, world.bukkitWorld.getUID().toString());
        extra.put(SlimeWorldImpl.STATE, WorldState.capture(world.bukkitWorld));
        return extra;
    }

    private void store(ActiveWorld world, WorldFolder.Capture capture, Map<String, Object> extra, boolean force) throws IOException {
        world.world.store(parse(world, capture, extra), force);
    }

    private WorldSnapshot parse(ActiveWorld world, WorldFolder.Capture capture, Map<String, Object> extra) throws IOException {
        return capture.parse(dataVersion, extra, plugin.getSettings().isPruneEmptyChunks(), world.world.getSaveBounds());
    }

    /**
     * Stores a loaded world. Must be called on the main thread, but only flushing and reading its files is done on it.
     */
    public CompletableFuture<Void> save(String worldName, boolean force) {
        requireMainThread();
        ActiveWorld world = active.get(key(worldName));

        if (world == null) {
            throw new IllegalArgumentException(Messages.get("reason.not-slime-world", "world", worldName));
        }

        if (!world.world.isPersistent()) {
            throw new IllegalArgumentException(Messages.get("reason.read-only", "world", worldName));
        }

        CompletableFuture<Void> future = new CompletableFuture<>();

        try {
            flusher.save(world.bukkitWorld, world.folder.isInMemory() ? null : world.folder.getDimension());
            WorldFolder.Capture capture = world.folder.capture();
            RegionIndex index = capture.index();
            Map<String, Object> extra = captureExtra(world);

            storage.execute(() -> {
                try {
                    store(world, capture, extra, force);
                    world.stored = new Stored(index, world.world.getComparable(extra));
                    future.complete(null);
                } catch (Exception | OutOfMemoryError ex) {
                    future.completeExceptionally(ex);
                }
            });
        } catch (IOException ex) {
            future.completeExceptionally(ex);
        }

        return future;
    }

    /**
     * Stores all worlds that have changed, one per second to spread the load.
     */
    public void saveAll() {
        int delay = 0;

        for (ActiveWorld world : active.values()) {
            if (!world.world.isPersistent()) {
                continue;
            }

            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (active.get(key(world.world.getName())) == world && !world.saving) {
                    try {
                        autoSave(world);
                    } catch (IOException ex) {
                        logFailedSave(world, ex);
                    }
                }
            }, delay);
            delay += 20;
        }
    }

    private void logFailedSave(ActiveWorld world, Throwable ex) {
        plugin.getLogger().log(Level.SEVERE, "Failed to save world " + world.world.getName() + ", trying again later", ex);
    }

    /**
     * Stores a world if it has changed. Unlike {@link #save(String, boolean)}, its files are read in the background.
     */
    private void autoSave(ActiveWorld world) throws IOException {
        Map<String, Object> extra = captureExtra(world);
        Map<String, Object> comparable = world.world.getComparable(extra);
        Stored stored = world.stored;

        // Without loaded chunks there's nothing to flush
        if (stored != null && world.bukkitWorld.getLoadedChunks().length == 0 && stored.isUnchanged(world.folder.index(), comparable)) {
            return;
        }

        flusher.save(world.bukkitWorld, world.folder.isInMemory() ? null : world.folder.getDimension());
        RegionIndex index = world.folder.index();

        if (stored != null && stored.isUnchanged(index, comparable)) {
            return;
        }

        world.saving = true;
        storage.execute(() -> {
            WorldSnapshot snapshot = null;

            try {
                WorldFolder.Capture capture = world.folder.capture();

                // The server can write chunks at any time. If it did, the files that were read may not belong together
                if (index.isSame(capture.index()) && index.isSame(world.folder.index())) {
                    snapshot = parse(world, capture, extra);
                }
            } catch (IOException | RuntimeException ignored) { // A chunk was being written. If not, it fails again below
            } catch (OutOfMemoryError ex) {
                logFailedSave(world, ex);
                finishAutoSave(world, false);
                return;
            }

            if (snapshot != null) {
                try {
                    world.world.store(snapshot, false);
                    world.stored = new Stored(index, comparable);
                } catch (Exception | OutOfMemoryError ex) {
                    logFailedSave(world, ex);
                }
            }

            finishAutoSave(world, snapshot == null);
        });
    }

    /**
     * @param retry whether to save the world again without letting the server do anything in the meantime.
     */
    private void finishAutoSave(ActiveWorld world, boolean retry) {
        if (!plugin.isEnabled()) {
            return; // All worlds are stored when the plugin is disabled
        }

        try {
            Bukkit.getScheduler().runTask(plugin, () -> {
                world.saving = false;

                if (retry && active.get(key(world.world.getName())) == world) {
                    save(world.world.getName(), false).whenComplete((result, ex) -> {
                        if (ex != null) {
                            logFailedSave(world, ex);
                        }
                    });
                }
            });
        } catch (RuntimeException ignored) { // The plugin was disabled right now
        }
    }

    // Unloading worlds

    /**
     * Unloads a world. Must be called on the main thread.
     */
    public CompletableFuture<Boolean> unload(String worldName, boolean save) {
        requireMainThread();
        ActiveWorld world = active.get(key(worldName));

        if (world == null) {
            throw new IllegalArgumentException(Messages.get("reason.not-slime-world", "world", worldName));
        }

        boolean store = save && world.world.isPersistent();
        CompletableFuture<Boolean> future = new CompletableFuture<>();

        if (!world.bukkitWorld.getPlayers().isEmpty()) {
            future.complete(false);
            return future;
        }

        Map<String, Object> extra;

        try {
            if (store) {
                world.folder.setCompressed(false); // They're going to be read in a moment
                flusher.save(world.bukkitWorld, world.folder.isInMemory() ? null : world.folder.getDimension());
            }

            extra = captureExtra(world);
        } catch (IOException ex) {
            world.folder.setCompressed(true);
            future.completeExceptionally(ex);
            return future;
        }

        world.unloading = true;

        try {
            if (!Bukkit.unloadWorld(world.bukkitWorld, false)) {
                world.folder.setCompressed(true);
                future.complete(false);
                return future;
            }
        } finally {
            world.unloading = false;
        }

        finishUnload(world, extra, store, future);
        return future;
    }

    /**
     * Handles worlds unloaded by someone else through the Bukkit API.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        ActiveWorld world = active.get(key(event.getWorld().getName()));

        if (world == null || world.unloading || world.bukkitWorld != event.getWorld()) {
            return;
        }

        Map<String, Object> extra = captureExtra(world);

        // Whether the world is going to be saved can't be known here. But by the next tick its folder contains
        // exactly what is supposed to be stored in either case, once the server has written everything.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (Bukkit.getWorld(world.world.getName()) == world.bukkitWorld) {
                return; // The server changed its mind
            }

            flusher.finishWrites(world.handle);
            finishUnload(world, extra, world.world.isPersistent(), new CompletableFuture<>());
        });
    }

    private void finishUnload(ActiveWorld world, Map<String, Object> extra, boolean store, CompletableFuture<Boolean> future) {
        SlimeWorldImpl slimeWorld = world.world;
        String name = slimeWorld.getName();
        File root = world.folder.getRoot();

        busy.add(key(name));
        active.remove(key(name), world);
        plugin.forget(slimeWorld);

        if (!world.folder.isInMemory()) {
            flusher.releaseRegionFiles(world.handle, root);
        }

        storage.execute(() -> {
            Throwable failure = null;

            try {
                if (store) {
                    store(world, world.folder.capture(), extra, true);
                }
            } catch (Exception | OutOfMemoryError ex) {
                failure = ex;
            }

            try {
                unlock(slimeWorld);
            } catch (IOException | SlimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to unlock world " + name, ex);
            }

            if (failure == null) {
                deleteFolder(root);
            } else {
                plugin.getLogger().log(Level.SEVERE, "Failed to store world " + name, failure);
                rescue(world);
                moveToRecovery(root, name);
            }

            busy.remove(key(name));

            if (failure == null) {
                future.complete(true);
            } else {
                future.completeExceptionally(failure);
            }
        });
    }

    private void rescue(ActiveWorld world) {
        try {
            if (world.folder.isInMemory()) {
                try {
                    world.folder.getMemory().verify();
                } catch (IOException ex) { // Not just a problem with the data source, so other worlds would have it, too
                    memoryUnsupported = true;
                }

                world.folder.rescue();
            }
        } catch (IOException | RuntimeException | OutOfMemoryError ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to write world " + world.world.getName() + " to its folder", ex);
        }
    }

    private void unlock(SlimeWorldImpl world) throws IOException, SlimeException {
        synchronized (world) {
            if (world.isLocked() && world.getLoader() != null) {
                world.setLocked(false);
                world.getLoader().unlockWorld(world.getName());
            }
        }
    }

    /**
     * Stores all worlds and releases their locks, as the server is about to stop.
     */
    public void shutdown() {
        storage.shutdown();

        try {
            if (!storage.awaitTermination(2, TimeUnit.MINUTES)) {
                plugin.getLogger().severe("Worlds are still being stored after two minutes, giving up on them.");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }

        for (ActiveWorld world : active.values()) {
            SlimeWorldImpl slimeWorld = world.world;

            if (world.folder.isInMemory()) { // In case only the plugin is reloaded
                MemoryHandover.offer(world.handle, world.folder.getMemory());
            }

            if (!slimeWorld.isPersistent()) {
                continue;
            }

            try {
                flusher.save(world.bukkitWorld, world.folder.isInMemory() ? null : world.folder.getDimension());
                store(world, world.folder.capture(), captureExtra(world), true);
                Properties marker = createMarker(slimeWorld, true);

                if (world.folder.isInMemory()) {
                    marker.setProperty(WorldFolder.IN_MEMORY, "true");
                }

                world.folder.writeMarker(marker);
            } catch (Exception | OutOfMemoryError ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to store world " + slimeWorld.getName()
                        + ". A copy of it will be kept the next time the server starts.", ex);
                rescue(world);
            }

            try {
                unlock(slimeWorld);
            } catch (IOException | SlimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to unlock world " + slimeWorld.getName(), ex);
            }
        }

        active.clear();
    }

    // Migrating worlds

    /**
     * Moves the stored data of a world, which can be loaded, to another data source.
     */
    public void migrate(String worldName, SlimeLoader from, SlimeLoader to) throws IOException, SlimeException {
        SlimeWorldImpl world = getActiveWorld(worldName);

        if (world != null && world.isPersistent() && world.getLoader() == from) {
            synchronized (world) { // Wait for the world to be stored, if it's being stored right now
                to.saveWorld(worldName, from.loadWorld(worldName, true), world.isLocked());
                world.setLoader(to);
                from.unlockWorld(worldName);
                from.deleteWorld(worldName);
            }

            return;
        }

        move(worldName, from, worldName, to);
    }

    /**
     * Changes the name of a stored world, which must not be loaded.
     */
    public void rename(String worldName, String newName, SlimeLoader loader) throws IOException, SlimeException {
        SlimeWorldImpl world = getActiveWorld(worldName);

        if (world != null && world.getLoader() == loader) { // Read-only worlds aren't locked
            throw new IllegalArgumentException(Messages.get("reason.already-loaded", "world", worldName));
        }

        move(worldName, loader, newName, loader);
    }

    private static void move(String worldName, SlimeLoader from, String newName, SlimeLoader to) throws IOException, SlimeException {
        byte[] data = from.loadWorld(worldName, false); // Makes sure it's not in use
        boolean stored = false;

        try {
            to.saveWorld(newName, data, false);
            stored = true;
        } finally {
            from.unlockWorld(worldName);

            if (stored) {
                from.deleteWorld(worldName);
            }
        }
    }

    // Folders

    private Properties createMarker(SlimeWorldImpl world, boolean stored) {
        Properties marker = new Properties();
        marker.setProperty(MARKER_NAME, world.getName());
        marker.setProperty(MARKER_READ_ONLY, String.valueOf(!world.isPersistent()));
        marker.setProperty(MARKER_STORED, String.valueOf(stored));
        String source = plugin.getLoaderName(world.getLoader());

        if (source != null) {
            marker.setProperty(MARKER_SOURCE, source);
        }

        for (Map.Entry<String, Object> property : world.getPropertyMap().toMap().entrySet()) {
            Object value = property.getValue();
            String type = value instanceof String ? "s" : value instanceof Byte ? "b" : value instanceof Float ? "f" : "i";
            marker.setProperty(MARKER_PROPERTY + property.getKey(), type + value);
        }

        return marker;
    }

    private static SlimePropertyMap readProperties(Properties marker) {
        Map<String, Object> values = new LinkedHashMap<>();

        for (String key : marker.stringPropertyNames()) {
            if (key.startsWith(MARKER_PROPERTY)) {
                String value = marker.getProperty(key);
                String content = value.substring(1);
                values.put(key.substring(MARKER_PROPERTY.length()), value.charAt(0) == 's' ? content
                        : value.charAt(0) == 'b' ? (Object) Byte.valueOf(content)
                        : value.charAt(0) == 'f' ? (Object) Float.valueOf(content) : (Object) Integer.valueOf(content));
            }
        }

        return SlimePropertyMap.fromMap(values);
    }

    /**
     * Takes care of the folders left behind by the previous run. The ones of worlds which are still
     * loaded, because the plugin was reloaded, are taken over. All others are removed.
     */
    public void handleLeftovers() {
        for (File root : findManagedFolders()) {
            try {
                Properties marker = WorldFolder.readMarker(root);
                String name = marker.getProperty(MARKER_NAME);
                World bukkitWorld = Bukkit.getWorld(name);
                boolean readOnly = Boolean.parseBoolean(marker.getProperty(MARKER_READ_ONLY));

                boolean inMemory = Boolean.parseBoolean(marker.getProperty(WorldFolder.IN_MEMORY));
                MemoryStorage memory = bukkitWorld != null && inMemory ? MemoryHandover.take(getHandle(bukkitWorld)) : null;

                if (bukkitWorld != null && inMemory && memory == null) {
                    plugin.getLogger().severe("World " + name + " was already loaded, but the plugin that loaded it has not handed it over."
                            + " Its changes will no longer be stored until the server is restarted!");
                } else if (bukkitWorld != null) {
                    adopt(name, bukkitWorld, readOnly, marker, memory);
                } else if (readOnly || Boolean.parseBoolean(marker.getProperty(MARKER_STORED))) {
                    deleteFolder(root);
                } else {
                    plugin.getLogger().warning("The server was not stopped correctly while world " + name + " was loaded.");
                    moveToRecovery(root, name);
                }
            } catch (IOException | RuntimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to handle the folder " + root, ex);
            }
        }

        MemoryHandover.clear();
    }

    private List<File> findManagedFolders() {
        List<File> roots = new ArrayList<>();
        findManagedFolders(layout.getContainer(), roots);
        return roots;
    }

    private void findManagedFolders(File parent, List<File> roots) {
        File[] folders = parent.listFiles(File::isDirectory);

        if (folders != null) {
            for (File folder : folders) {
                if (WorldFolder.isManaged(folder)) {
                    roots.add(folder);
                } else if (WorldFolder.isParent(folder)) {
                    findManagedFolders(folder, roots);
                    deleteParents(new File(folder, "any")); // In case the server crashed after deleting the last world
                }
            }
        }
    }

    private void deleteParents(File root) {
        try {
            WorldFolder.deleteParents(layout.getContainer(), root);
        } catch (IOException ex) { // They're empty, and used again by the next world
            plugin.getLogger().log(Level.WARNING, "Failed to delete the folder of " + root, ex);
        }
    }

    private void adopt(String name, World bukkitWorld, boolean readOnly, Properties marker, MemoryStorage memory) throws IOException {
        SlimePropertyMap properties = readProperties(marker);
        WorldFolder folder = createFolder(name, bukkitWorld.getEnvironment());
        folder.setMemory(memory);
        String source = marker.getProperty(MARKER_SOURCE);
        SlimeLoader loader = source == null ? null : plugin.getLoader(source);
        boolean locked = false;

        if (!readOnly && loader != null) {
            try {
                loader.loadWorld(name, false); // Locks it again
                locked = true;
            } catch (IOException | SlimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to lock world " + name + " again, so its changes will no longer be stored!", ex);
            }
        }

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put(SlimeWorldImpl.STATE, WorldState.capture(bukkitWorld)); // Needed to reset the world
        WorldSnapshot snapshot = folder.capture().parse(dataVersion, extra, plugin.getSettings().isPruneEmptyChunks());
        SlimeWorldImpl world = new SlimeWorldImpl(name, loader, snapshot, properties, readOnly || !locked, locked,
                plugin.getSettings().getCompressionLevel(), plugin.getSnapshotCache());
        world.releaseChunks(loader == null && (memory == null || !isLegacy()) ? snapshot.pack(dataVersion) : null);
        Properties newMarker = createMarker(world, memory != null);

        if (memory != null) {
            newMarker.setProperty(WorldFolder.IN_MEMORY, "true");
        }

        folder.writeMarker(newMarker);
        active.put(key(name), new ActiveWorld(world, bukkitWorld, getHandle(bukkitWorld), folder));
        plugin.remember(world);
        plugin.getLogger().info("World " + name + " was already loaded, taking it over.");
    }

    private void moveToRecovery(File root, String worldName) {
        File target = new File(plugin.getDataFolder(), "recovery/" + worldName.replace('/', '_') + "-" + System.currentTimeMillis());

        try {
            Files.createDirectories(target.getParentFile().toPath());
            Files.move(root.toPath(), target.toPath());
            deleteParents(root);
            plugin.getLogger().warning("Its most recent files were moved to " + target.getPath()
                    + ". If the stored version of the world is missing changes, import that folder.");
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to move " + root + " to " + target + ". Please move it yourself before loading the world again.", ex);
        }
    }

    private void deleteFolder(File root) {
        try {
            WorldFolder.markStored(root);
        } catch (IOException ignored) { // Only matters if the folder can't be deleted either, which is logged below
        }

        for (int attempt = 1; ; attempt++) {
            try {
                WorldFolder.delete(root);
                deleteParents(root);
                return;
            } catch (IOException ex) {
                // Windows can keep files locked for a bit after they have been closed
                if (attempt == 5) {
                    plugin.getLogger().log(Level.WARNING, "Failed to delete " + root + ". It will be deleted later.", ex);
                    return;
                }

                try {
                    Thread.sleep(50L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }
}
