package com.grinderwolf.swm.plugin.world;

import com.grinderwolf.swm.api.exceptions.SlimeException;
import com.grinderwolf.swm.api.exceptions.WorldAlreadyExistsException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import com.grinderwolf.swm.api.world.SlimeWorld;
import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import com.grinderwolf.swm.plugin.config.Messages;
import com.grinderwolf.swm.plugin.format.Nbt;
import com.grinderwolf.swm.plugin.format.SnapshotCache;
import com.grinderwolf.swm.plugin.format.SnapshotCodec;
import com.grinderwolf.swm.plugin.format.WorldSnapshot;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongPredicate;
import java.util.regex.Pattern;

public final class SlimeWorldImpl implements SlimeWorld {

    /** Keys of the extra data stored next to the chunks. */
    static final String PROPERTIES = "properties", UUID_KEY = "uuid", STATE = "state";

    /** One or more parts separated by slashes, none of which consists of nothing but dots. */
    private static final Pattern VALID_NAME = Pattern.compile("(?:\\.*[A-Za-z0-9_-][A-Za-z0-9_.-]*)(?:/\\.*[A-Za-z0-9_-][A-Za-z0-9_.-]*)*");

    private final String name;
    private final SlimePropertyMap properties;
    private final boolean readOnly;
    private final int compressionLevel;
    private volatile SlimeLoader loader;
    private volatile boolean locked;
    private final SnapshotCache cache;
    /** Everything but the chunks, which stays available while the world is part of the server. */
    private volatile Map<String, Object> extra;
    private volatile int dataVersion, chunkCount;
    /** The chunks, or null once the server has them. */
    private volatile WorldSnapshot snapshot;
    /** What replaces the snapshot of a world that isn't stored anywhere. It's smaller, and shared with its template. */
    private volatile Map<String, Map<String, byte[]>> files;

    /** A digest of what was stored last, so that worlds which didn't change aren't stored again. Guarded by this. */
    private byte[] lastDigest;

    public SlimeWorldImpl(String name, SlimeLoader loader, WorldSnapshot snapshot, SlimePropertyMap properties,
                          boolean readOnly, boolean locked, int compressionLevel, SnapshotCache cache) {
        checkName(name);
        this.name = name;
        this.loader = loader;
        this.properties = properties;
        this.readOnly = readOnly;
        this.locked = locked;
        this.compressionLevel = compressionLevel;
        this.cache = cache;
        this.snapshot = snapshot;
        describe(snapshot);
    }

    private void describe(WorldSnapshot snapshot) {
        extra = snapshot.getExtra();
        dataVersion = snapshot.getDataVersion();
        chunkCount = snapshot.getChunks(WorldSnapshot.REGION).size();
    }

    /**
     * World names are used as file names, so they can't be allowed to point somewhere else. Slashes put them into sub-folders.
     */
    public static void checkName(String name) {
        Objects.requireNonNull(name, "World name cannot be null");

        if (!VALID_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException(Messages.get("reason.invalid-name", "name", name));
        }
    }

    /**
     * Combines the properties stored inside a world with the ones provided when loading it, which take precedence.
     */
    public static SlimePropertyMap mergeProperties(WorldSnapshot snapshot, SlimePropertyMap overrides) {
        Object stored = snapshot.getExtra().get(PROPERTIES);
        SlimePropertyMap merged = new SlimePropertyMap();

        if (stored instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> values = (Map<String, Object>) stored;
            merged = SlimePropertyMap.fromMap(values);
        }

        merged.merge(overrides);
        return merged;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public SlimeLoader getLoader() {
        return loader;
    }

    void setLoader(SlimeLoader loader) {
        this.loader = loader;
    }

    @Override
    public SlimePropertyMap getPropertyMap() {
        return properties;
    }

    @Override
    public boolean isReadOnly() {
        return readOnly;
    }

    @Override
    public boolean isLocked() {
        return locked;
    }

    void setLocked(boolean locked) {
        this.locked = locked;
    }

    @Override
    public int getDataVersion() {
        return dataVersion;
    }

    @Override
    public int getChunkCount() {
        return chunkCount;
    }

    Map<String, Object> getExtra() {
        return extra;
    }

    /**
     * Returns the world as it was when it was last stored. That takes a while if the world is part of the server,
     * because its chunks aren't kept in memory a second time.
     */
    public WorldSnapshot getSnapshot() throws IOException {
        WorldSnapshot current = snapshot;

        if (current != null) {
            return current;
        }

        Map<String, Map<String, byte[]>> currentFiles = files;

        if (currentFiles != null) {
            return new WorldFolder.Capture(currentFiles).parse(dataVersion, extra, false);
        }

        try {
            return cache.decode(loader, name, loader.loadWorld(name, true));
        } catch (SlimeException ex) {
            throw new IOException("Failed to read world " + name + " again", ex);
        }
    }

    /**
     * Returns the content of the region files the server is going to load.
     */
    Map<String, Map<String, byte[]>> getFiles(int serverVersion) throws IOException {
        Map<String, Map<String, byte[]>> current = files;
        return current != null ? current : getSnapshot().pack(serverVersion);
    }

    /**
     * Frees the memory used by the chunks, now that the server has them.
     *
     * @param packed the region files, or null if the server uses the chunks themselves.
     */
    void releaseChunks(Map<String, Map<String, byte[]>> packed) {
        if (loader == null && packed == null) {
            return; // Nobody else has them in this form
        }

        if (loader == null) {
            files = packed;
        }

        snapshot = null;
    }

    /**
     * Returns a new world in the state this one was in when it was loaded. Only for worlds that aren't stored anywhere.
     */
    public SlimeWorldImpl recreate() throws IOException {
        SlimeWorldImpl copy = new SlimeWorldImpl(name, null, getSnapshot(), properties.copy(), true, false, compressionLevel, cache);
        copy.files = files; // Still shared with the template
        return copy;
    }

    /**
     * Returns whether changes to this world end up inside a data source.
     */
    public boolean isPersistent() {
        return !readOnly && loader != null;
    }

    /**
     * Serializes the current snapshot, including the current properties.
     */
    public byte[] serialize() throws IOException {
        return serialize(getSnapshot());
    }

    private byte[] serialize(WorldSnapshot current) throws IOException {
        Map<String, Object> extra = new LinkedHashMap<>(current.getExtra());
        extra.put(PROPERTIES, properties.toMap());
        return SnapshotCodec.encode(current.withExtra(extra), compressionLevel);
    }

    /**
     * Stores a new state of the world. Must not be called on the main thread while the server is running.
     *
     * @param force whether to store the world even if it has not changed.
     */
    synchronized void store(WorldSnapshot newSnapshot, boolean force) throws IOException {
        byte[] digest = digest(newSnapshot);

        if (force || !Arrays.equals(digest, lastDigest)) {
            loader.saveWorld(name, serialize(newSnapshot), locked);
            lastDigest = digest;
        }

        describe(newSnapshot);
    }

    /**
     * Returns which chunks are worth storing, by their key, or null if there's no limit.
     */
    LongPredicate getSaveBounds() {
        if (!properties.getValue(SlimeProperties.SHOULD_LIMIT_SAVE)) {
            return null;
        }

        int minX = properties.getValue(SlimeProperties.SAVE_MIN_X), maxX = properties.getValue(SlimeProperties.SAVE_MAX_X);
        int minZ = properties.getValue(SlimeProperties.SAVE_MIN_Z), maxZ = properties.getValue(SlimeProperties.SAVE_MAX_Z);

        return key -> {
            int x = WorldSnapshot.keyX(key), z = WorldSnapshot.keyZ(key);
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        };
    }

    private byte[] digest(WorldSnapshot snapshot) throws IOException {
        MessageDigest digest;

        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex); // Every Java implementation has to support it
        }

        for (String folder : WorldSnapshot.FOLDERS) {
            for (Map.Entry<Long, byte[]> chunk : snapshot.getChunks(folder).entrySet()) {
                digest.update(ByteBuffer.allocate(12).putLong(chunk.getKey()).putInt(chunk.getValue().length).array());
                digest.update(chunk.getValue());
            }

            digest.update((byte) 0);
        }

        return digest.digest(Nbt.write(getComparable(snapshot.getExtra())));
    }

    /**
     * Returns everything but the chunks that is worth storing a world for. The time and the weather
     * change all by themselves, so they're only stored along with something else.
     */
    Map<String, Object> getComparable(Map<String, Object> extra) {
        Map<String, Object> result = new LinkedHashMap<>(extra);
        result.put(PROPERTIES, properties.toMap());

        if (Nbt.compound(extra.get(STATE)) != null) {
            Map<String, Object> state = new LinkedHashMap<>(Nbt.compound(extra.get(STATE)));
            state.remove("time");
            state.remove("storm");
            state.remove("thundering");
            result.put(STATE, state);
        }

        return result;
    }

    @Override
    public SlimeWorld clone(String worldName) {
        try {
            return clone(worldName, null);
        } catch (WorldAlreadyExistsException | IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    public SlimeWorld clone(String worldName, SlimeLoader loader) throws WorldAlreadyExistsException, IOException {
        return clone(worldName, loader, true);
    }

    @Override
    public SlimeWorld clone(String worldName, SlimeLoader loader, boolean lock) throws WorldAlreadyExistsException, IOException {
        if (name.equals(worldName)) {
            throw new IllegalArgumentException(Messages.get("reason.same-name"));
        }

        if (loader != null && loader.worldExists(worldName)) {
            throw new WorldAlreadyExistsException(worldName);
        }

        // Snapshots are never modified, so clones can share the chunks. The unique id must not be shared, though.
        WorldSnapshot snapshot = getSnapshot();
        Map<String, Object> extra = new LinkedHashMap<>(snapshot.getExtra());
        extra.remove(UUID_KEY);
        SlimeWorldImpl clone = new SlimeWorldImpl(worldName, loader, snapshot.withExtra(extra), properties.copy(),
                loader == null, loader != null && lock, compressionLevel, cache);

        if (loader != null) {
            loader.saveWorld(worldName, clone.serialize(), lock);
        }

        return clone;
    }
}
