package com.grinderwolf.swm.plugin;

import com.grinderwolf.swm.api.SlimePlugin;
import com.grinderwolf.swm.api.events.*;
import com.grinderwolf.swm.api.exceptions.*;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import com.grinderwolf.swm.api.world.SlimeWorld;
import com.grinderwolf.swm.api.world.WorldConfigs;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import com.grinderwolf.swm.plugin.commands.SwmCommand;
import com.grinderwolf.swm.plugin.config.ApiWorldConfigs;
import com.grinderwolf.swm.plugin.config.Messages;
import com.grinderwolf.swm.plugin.config.Settings;
import com.grinderwolf.swm.plugin.config.WorldData;
import com.grinderwolf.swm.plugin.config.WorldsConfig;
import com.grinderwolf.swm.plugin.format.SnapshotCache;
import com.grinderwolf.swm.plugin.format.SnapshotCodec;
import com.grinderwolf.swm.plugin.format.WorldSnapshot;
import com.grinderwolf.swm.plugin.loaders.Loaders;
import com.grinderwolf.swm.plugin.server.ServerVersion;
import com.grinderwolf.swm.plugin.world.SlimeWorldImpl;
import com.grinderwolf.swm.plugin.world.WorldFolder;
import com.grinderwolf.swm.plugin.world.WorldImporter;
import com.grinderwolf.swm.plugin.world.WorldManager;
import org.bstats.bukkit.Metrics;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public class SWMPlugin extends JavaPlugin implements SlimePlugin {

    /** See https://bstats.org/plugin/bukkit/Revived%20Slime%20World%20Manager/36383 */
    private static final int BSTATS_ID = 36383;

    private final Map<String, SlimeWorldImpl> loadedWorlds = new ConcurrentHashMap<>();
    private final SnapshotCache snapshotCache = new SnapshotCache();
    private final WorldConfigs worldConfigs = new ApiWorldConfigs(this::getWorldsConfig);
    private volatile Settings settings;
    private WorldsConfig worldsConfig;
    private Loaders loaders;
    private WorldManager worldManager;
    private BukkitTask autoSaveTask;
    private Metrics metrics;
    private int dataVersion;

    public static SWMPlugin getInstance() {
        return getPlugin(SWMPlugin.class);
    }

    @Override
    public void onEnable() {
        for (String file : new String[]{"config.yml", "sources.yml", "worlds.yml", "messages.yml"}) {
            if (!new File(getDataFolder(), file).exists()) {
                saveResource(file, false);
            }
        }

        try {
            reloadMessages();
        } catch (IOException | InvalidConfigurationException ex) {
            getLogger().severe("Failed to read messages.yml, so the default messages are used: " + ex.getMessage());
        }

        try {
            reloadConfigs();
            dataVersion = ServerVersion.getDataVersion();
        } catch (IOException | InvalidConfigurationException | IllegalStateException ex) {
            getLogger().log(Level.SEVERE, "Failed to enable the plugin", ex);
            setEnabled(false);
            return;
        }

        loaders = new Loaders(YamlConfiguration.loadConfiguration(new File(getDataFolder(), "sources.yml")), getLogger());
        worldManager = new WorldManager(this, dataVersion);
        getServer().getPluginManager().registerEvents(worldManager, this);

        SwmCommand command = new SwmCommand(this);
        getCommand("swm").setExecutor(command);
        getCommand("swm").setTabCompleter(command);

        worldManager.handleLeftovers();
        loadConfiguredWorlds();
        metrics = new Metrics(this, BSTATS_ID);
    }

    @Override
    public void onDisable() {
        if (metrics != null) {
            metrics.shutdown();
            metrics = null;
        }

        if (worldManager == null) {
            return;
        }

        List<SlimeWorldImpl> worlds = new ArrayList<>(loadedWorlds.values());
        List<SlimeWorldImpl> unused = new ArrayList<>();

        for (SlimeWorldImpl world : worlds) {
            if (worldManager.getActiveWorld(world.getName()) != world) {
                unused.add(world);
            }
        }

        worldManager.shutdown();
        unused.forEach(worldManager::release);
        loadedWorlds.clear();
        loaders.close();
    }

    /**
     * Loads messages.yml. If that fails, the previous messages are still used.
     */
    public void reloadMessages() throws IOException, InvalidConfigurationException {
        Messages.load(new File(getDataFolder(), "messages.yml"));
    }

    /**
     * Loads config.yml and worlds.yml.
     */
    public void reloadConfigs() throws IOException, InvalidConfigurationException {
        WorldsConfig newWorldsConfig = new WorldsConfig(new File(getDataFolder(), "worlds.yml"));
        reloadConfig();
        settings = new Settings(getConfig());
        worldsConfig = newWorldsConfig;

        if (autoSaveTask != null) {
            autoSaveTask.cancel();
            autoSaveTask = null;
        }

        if (settings.getAutoSaveInterval() > 0) {
            long interval = settings.getAutoSaveInterval() * 60L * 20L;
            autoSaveTask = getServer().getScheduler().runTaskTimer(this, () -> worldManager.saveAll(), interval, interval);
        }
    }

    private void loadConfiguredWorlds() {
        for (String worldName : new ArrayList<>(worldsConfig.getWorlds())) {
            WorldData data = worldsConfig.get(worldName);

            if (data == null || !data.isLoadOnStartup() || Bukkit.getWorld(worldName) != null) {
                continue;
            }

            SlimeWorldImpl world = null;

            try {
                SlimeLoader loader = getLoader(data.getDataSource());

                if (loader == null) {
                    throw new IllegalArgumentException("unknown data source " + data.getDataSource());
                }

                world = loadWorld(loader, worldName, data.isReadOnly(), data.toPropertyMap());
                generateWorld(world);
            } catch (Exception ex) {
                if (world != null) {
                    worldManager.release(world);
                }

                getLogger().severe("Failed to load world " + worldName + ": " + describe(ex));

                if (!isExpected(ex)) {
                    getLogger().log(Level.SEVERE, "Here is what went wrong:", ex);
                }
            }
        }
    }

    private static boolean isExpected(Throwable ex) {
        return ex instanceof SlimeException && !(ex instanceof CorruptedWorldException) || ex instanceof IllegalArgumentException;
    }

    /**
     * Turns an exception into something that can be shown to users.
     */
    public static String describe(Throwable ex) {
        while (ex instanceof CompletionException && ex.getCause() != null) {
            ex = ex.getCause();
        }

        if (ex instanceof UnknownWorldException) {
            return Messages.get("reason.unknown-world");
        } else if (ex instanceof WorldAlreadyExistsException) {
            return Messages.get("reason.already-exists");
        } else if (ex instanceof WorldInUseException) {
            return Messages.get("reason.in-use");
        } else if (ex instanceof NewerFormatException) {
            return Messages.get("reason.newer-version", "version", ex.getMessage());
        } else if (ex instanceof CorruptedWorldException) {
            return Messages.get("reason.corrupted");
        } else if (ex instanceof WorldLoadedException) {
            return Messages.get("reason.source-loaded");
        } else if (ex instanceof WorldTooBigException) {
            return Messages.get("reason.not-enough-memory");
        } else if (ex instanceof WorldFolder.ConflictException) {
            return ex.getMessage();
        } else if (ex instanceof SlimeException || ex instanceof IllegalArgumentException) {
            return ex.getMessage();
        }

        if (ex instanceof IllegalStateException && ex.getCause() instanceof IOException) {
            return describe(ex.getCause());
        }

        return ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + ex.getMessage());
    }

    public SnapshotCache getSnapshotCache() {
        return snapshotCache;
    }

    public Settings getSettings() {
        return settings;
    }

    public WorldsConfig getWorldsConfig() {
        return worldsConfig;
    }

    public Loaders getLoaders() {
        return loaders;
    }

    public WorldManager getWorldManager() {
        return worldManager;
    }

    public String getLoaderName(SlimeLoader loader) {
        return loader == null ? null : loaders.getName(loader);
    }

    /** Makes a world available through {@link #getWorld(String)}. */
    public void remember(SlimeWorldImpl world) {
        loadedWorlds.put(world.getName(), world);
    }

    public void forget(SlimeWorldImpl world) {
        loadedWorlds.remove(world.getName(), world);
    }

    // API

    @Override
    public SlimeWorld getWorld(String worldName) {
        return loadedWorlds.get(worldName);
    }

    @Override
    public List<SlimeWorld> getLoadedWorlds() {
        return new ArrayList<>(loadedWorlds.values());
    }

    @Override
    public SlimeWorldImpl loadWorld(SlimeLoader loader, String worldName, boolean readOnly, SlimePropertyMap propertyMap)
            throws UnknownWorldException, IOException, CorruptedWorldException, NewerFormatException, WorldInUseException {
        if (worldManager.getActiveWorld(worldName) != null) {
            throw new IllegalArgumentException(Messages.get("reason.already-loaded", "world", worldName));
        }

        long start = System.currentTimeMillis();
        SlimeWorldImpl world = readWorld(loader, worldName, readOnly, propertyMap);
        remember(world);
        getLogger().info("World " + worldName + " read in " + (System.currentTimeMillis() - start) + "ms.");
        return world;
    }

    /**
     * Reads a world without making it available through {@link #getWorld(String)}.
     */
    public SlimeWorldImpl readWorld(SlimeLoader loader, String worldName, boolean readOnly, SlimePropertyMap propertyMap)
            throws UnknownWorldException, IOException, CorruptedWorldException, NewerFormatException, WorldInUseException {
        Objects.requireNonNull(loader, "Loader cannot be null");
        Objects.requireNonNull(propertyMap, "Properties cannot be null");
        SlimeWorldImpl.checkName(worldName);
        byte[] data = loader.loadWorld(worldName, readOnly);
        boolean success = false;

        try {
            // Worlds that can be changed are only loaded once, so there's nothing to share
            WorldSnapshot snapshot = readOnly ? snapshotCache.decode(loader, worldName, data) : SnapshotCodec.decode(worldName, data);

            if (snapshot.getDataVersion() > dataVersion) {
                throw new NewerFormatException(Messages.get("reason.newer-minecraft", "version", snapshot.getDataVersion(), "server", dataVersion));
            }

            SlimeWorldImpl world = new SlimeWorldImpl(worldName, loader, snapshot, SlimeWorldImpl.mergeProperties(snapshot, propertyMap),
                    readOnly, !readOnly, settings.getCompressionLevel(), snapshotCache);
            // Worlds are often read in the background but generated on the main thread, so do the slow part already
            if (worldManager.needsRegionFiles()) {
                snapshot.pack(dataVersion);
            }

            success = true;
            return world;
        } finally {
            if (!success && !readOnly) {
                loader.unlockWorld(worldName);
            }
        }
    }

    @Override
    public SlimeWorldImpl createEmptyWorld(SlimeLoader loader, String worldName, boolean readOnly, SlimePropertyMap propertyMap)
            throws WorldAlreadyExistsException, IOException {
        Objects.requireNonNull(loader, "Loader cannot be null");
        Objects.requireNonNull(propertyMap, "Properties cannot be null");
        SlimeWorldImpl.checkName(worldName);

        if (loader.worldExists(worldName)) {
            throw new WorldAlreadyExistsException(worldName);
        }

        SlimeWorldImpl world = new SlimeWorldImpl(worldName, loader, new WorldSnapshot(dataVersion, new LinkedHashMap<>()),
                propertyMap.copy(), readOnly, !readOnly, settings.getCompressionLevel(), snapshotCache);
        loader.saveWorld(worldName, world.serialize(), !readOnly);
        remember(world);
        return world;
    }

    private static SlimeWorldImpl checkWorld(SlimeWorld world) {
        Objects.requireNonNull(world, "SlimeWorld cannot be null");

        if (!(world instanceof SlimeWorldImpl)) {
            throw new IllegalArgumentException("This world was not created by SlimeWorldManager.");
        }

        if (!world.isReadOnly() && !world.isLocked()) {
            throw new IllegalArgumentException("This world cannot be loaded, as it has not been locked.");
        }

        return (SlimeWorldImpl) world;
    }

    @Override
    public void generateWorld(SlimeWorld slimeWorld) {
        SlimeWorldImpl world = checkWorld(slimeWorld);

        try {
            worldManager.prepare(world);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to prepare world " + world.getName(), ex);
        }

        generatePrepared(world);
    }

    private World generatePrepared(SlimeWorldImpl world) {
        PreGenerateWorldEvent preEvent = new PreGenerateWorldEvent(world);
        Bukkit.getPluginManager().callEvent(preEvent);

        if (preEvent.isCancelled()) {
            worldManager.discard(world);
            return null;
        }

        long start = System.currentTimeMillis();
        World bukkitWorld = worldManager.generate(world);
        remember(world);
        getLogger().info("World " + world.getName() + " generated in " + (System.currentTimeMillis() - start) + "ms.");
        Bukkit.getPluginManager().callEvent(new PostGenerateWorldEvent(world));
        return bukkitWorld;
    }

    @Override
    public CompletableFuture<Optional<World>> asyncGenerateWorld(SlimeWorld slimeWorld) {
        SlimeWorldImpl world = checkWorld(slimeWorld);

        return async(() -> {
            worldManager.prepare(world);
            return world;
        }).thenCompose(prepared -> {
            try {
                return sync(() -> Optional.ofNullable(generatePrepared(prepared)));
            } catch (RuntimeException ex) { // The plugin has been disabled in the meantime
                worldManager.discard(prepared);
                throw ex;
            }
        });
    }

    @Override
    public CompletableFuture<Void> saveWorld(String worldName) {
        return worldManager.save(worldName, true);
    }

    @Override
    public CompletableFuture<Boolean> unloadWorld(String worldName, boolean save) {
        return worldManager.unload(worldName, save);
    }

    @Override
    public CompletableFuture<World> resetWorld(String worldName) {
        return resetWorld(worldName, null);
    }

    /**
     * @param properties the new properties of the world, or null to keep the current ones.
     */
    public CompletableFuture<World> resetWorld(String worldName, SlimePropertyMap properties) {
        SlimeWorldImpl world = worldManager.getActiveWorld(worldName);

        if (world == null) {
            throw new IllegalArgumentException(Messages.get("reason.not-slime-world", "world", worldName));
        }

        if (world.isPersistent()) {
            throw new IllegalArgumentException(Messages.get("reason.not-resettable", "world", worldName));
        }

        // Read the world first, so that it's still there if that doesn't work
        return async(() -> world.getLoader() == null ? world.recreate()
                : readWorld(world.getLoader(), world.getName(), true, properties == null ? world.getPropertyMap() : properties)).thenCompose(copy ->
                sync(() -> {
                    if (worldManager.getActiveWorld(worldName) != world) {
                        throw new IllegalArgumentException(Messages.get("reason.unloaded"));
                    }

                    return worldManager.unload(worldName, false);
                }).thenCompose(unloaded -> unloaded).thenCompose(unloaded -> {
                    if (!unloaded) {
                        throw new IllegalArgumentException(Messages.get("reason.not-unloaded"));
                    }

                    return asyncGenerateWorld(copy);
                }).thenApply(result -> result.orElseThrow(() -> new IllegalArgumentException(Messages.get("reason.cancelled")))));
    }

    @Override
    public WorldConfigs getWorldConfigs() {
        return worldConfigs;
    }

    @Override
    public void migrateWorld(String worldName, SlimeLoader currentLoader, SlimeLoader newLoader)
            throws IOException, WorldInUseException, WorldAlreadyExistsException, UnknownWorldException {
        Objects.requireNonNull(worldName, "World name cannot be null");
        Objects.requireNonNull(currentLoader, "Current loader cannot be null");
        Objects.requireNonNull(newLoader, "New loader cannot be null");

        if (newLoader.worldExists(worldName)) {
            throw new WorldAlreadyExistsException(worldName);
        }

        try {
            worldManager.migrate(worldName, currentLoader, newLoader);
        } catch (IOException | WorldInUseException | UnknownWorldException ex) {
            throw ex;
        } catch (SlimeException ex) {
            throw new IOException(ex);
        }
    }

    @Override
    public CompletableFuture<Void> asyncRenameWorld(String worldName, String newName, SlimeLoader loader) {
        Objects.requireNonNull(worldName, "World name cannot be null");
        Objects.requireNonNull(loader, "Loader cannot be null");
        SlimeWorldImpl.checkName(newName);

        return async(() -> {
            if (loader.worldExists(newName)) {
                throw new WorldAlreadyExistsException(newName);
            }

            worldManager.rename(worldName, newName, loader);
            return null;
        });
    }

    @Override
    public SlimeLoader getLoader(String dataSource) {
        Objects.requireNonNull(dataSource, "Data source cannot be null");
        return loaders.get(dataSource);
    }

    @Override
    public void registerLoader(String dataSource, SlimeLoader loader) {
        Objects.requireNonNull(dataSource, "Data source cannot be null");
        Objects.requireNonNull(loader, "Loader cannot be null");
        loaders.register(dataSource, loader);
    }

    @Override
    public void importWorld(File worldDir, String worldName, SlimeLoader loader)
            throws WorldAlreadyExistsException, InvalidWorldException, WorldLoadedException, WorldTooBigException, IOException {
        Objects.requireNonNull(worldDir, "World directory cannot be null");
        Objects.requireNonNull(loader, "Loader cannot be null");
        SlimeWorldImpl.checkName(worldName);

        if (loader.worldExists(worldName)) {
            throw new WorldAlreadyExistsException(worldName);
        }

        File directory = worldDir.getCanonicalFile();

        for (World world : Bukkit.getWorlds()) {
            if (world.getWorldFolder().getCanonicalFile().equals(directory)) {
                throw new WorldLoadedException(worldDir.getName());
            }
        }

        try {
            WorldSnapshot snapshot = WorldImporter.read(directory, settings.isPruneEmptyChunks());
            loader.saveWorld(worldName, SnapshotCodec.encode(snapshot, settings.getCompressionLevel()), false);
        } catch (OutOfMemoryError ex) {
            throw new WorldTooBigException(worldDir.getName());
        }
    }

    private <T> CompletableFuture<T> sync(Callable<T> callable) {
        CompletableFuture<T> future = new CompletableFuture<>();

        getServer().getScheduler().runTask(this, () -> {
            try {
                future.complete(callable.call());
            } catch (Throwable ex) {
                future.completeExceptionally(ex);
            }
        });

        return future;
    }

    private <T> CompletableFuture<T> async(Callable<T> callable) {
        CompletableFuture<T> future = new CompletableFuture<>();

        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            try {
                future.complete(callable.call());
            } catch (Throwable ex) {
                future.completeExceptionally(ex);
            }
        });

        return future;
    }

    @Override
    public CompletableFuture<Optional<SlimeWorld>> asyncLoadWorld(SlimeLoader loader, String worldName, boolean readOnly, SlimePropertyMap propertyMap) {
        return async(() -> {
            AsyncPreLoadWorldEvent preEvent = new AsyncPreLoadWorldEvent(loader, worldName, readOnly, propertyMap);
            Bukkit.getPluginManager().callEvent(preEvent);

            if (preEvent.isCancelled()) {
                return Optional.empty();
            }

            SlimeWorld world = loadWorld(preEvent.getSlimeLoader(), preEvent.getWorldName(), preEvent.isReadOnly(), preEvent.getSlimePropertyMap());
            AsyncPostLoadWorldEvent postEvent = new AsyncPostLoadWorldEvent(world);
            Bukkit.getPluginManager().callEvent(postEvent);
            return Optional.ofNullable(postEvent.getSlimeWorld());
        });
    }

    @Override
    public CompletableFuture<Optional<SlimeWorld>> asyncGetWorld(String worldName) {
        return async(() -> {
            AsyncPreGetWorldEvent preEvent = new AsyncPreGetWorldEvent(worldName);
            Bukkit.getPluginManager().callEvent(preEvent);
            SlimeWorld world = preEvent.isCancelled() ? null : getWorld(preEvent.getWorldName());

            if (world == null) {
                return Optional.empty();
            }

            AsyncPostGetWorldEvent postEvent = new AsyncPostGetWorldEvent(world);
            Bukkit.getPluginManager().callEvent(postEvent);
            return Optional.ofNullable(postEvent.getSlimeWorld());
        });
    }

    @Override
    public CompletableFuture<Optional<SlimeWorld>> asyncCreateEmptyWorld(SlimeLoader loader, String worldName, boolean readOnly, SlimePropertyMap propertyMap) {
        return async(() -> {
            AsyncPreCreateEmptyWorldEvent preEvent = new AsyncPreCreateEmptyWorldEvent(loader, worldName, readOnly, propertyMap);
            Bukkit.getPluginManager().callEvent(preEvent);

            if (preEvent.isCancelled()) {
                return Optional.empty();
            }

            SlimeWorld world = createEmptyWorld(preEvent.getSlimeLoader(), preEvent.getWorldName(), preEvent.isReadOnly(), preEvent.getSlimePropertyMap());
            AsyncPostCreateEmptyWorldEvent postEvent = new AsyncPostCreateEmptyWorldEvent(world);
            Bukkit.getPluginManager().callEvent(postEvent);
            return Optional.ofNullable(postEvent.getSlimeWorld());
        });
    }

    @Override
    public CompletableFuture<Void> asyncMigrateWorld(String worldName, SlimeLoader currentLoader, SlimeLoader newLoader) {
        return async(() -> {
            AsyncPreMigrateWorldEvent preEvent = new AsyncPreMigrateWorldEvent(worldName, currentLoader, newLoader);
            Bukkit.getPluginManager().callEvent(preEvent);

            if (!preEvent.isCancelled()) {
                migrateWorld(preEvent.getWorldName(), preEvent.getCurrentLoader(), preEvent.getNewLoader());
                Bukkit.getPluginManager().callEvent(new AsyncPostMigrateWorldEvent(preEvent.getWorldName(), preEvent.getCurrentLoader(), preEvent.getNewLoader()));
            }

            return null;
        });
    }

    @Override
    public CompletableFuture<Void> asyncImportWorld(File worldDir, String worldName, SlimeLoader loader) {
        return async(() -> {
            AsyncPreImportWorldEvent preEvent = new AsyncPreImportWorldEvent(worldDir, worldName, loader);
            Bukkit.getPluginManager().callEvent(preEvent);

            if (!preEvent.isCancelled()) {
                importWorld(preEvent.getWorldDir(), preEvent.getWorldName(), preEvent.getSlimeLoader());
                Bukkit.getPluginManager().callEvent(new AsyncPostImportWorldEvent(preEvent.getWorldDir(), preEvent.getWorldName(), preEvent.getSlimeLoader()));
            }

            return null;
        });
    }
}
