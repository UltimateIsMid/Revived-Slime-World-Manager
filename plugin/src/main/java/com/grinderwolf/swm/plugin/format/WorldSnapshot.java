package com.grinderwolf.swm.plugin.format;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Everything that is stored of a world. Chunks are kept as the plain NBT the server itself wrote, so that the
 * server's own data fixers can upgrade them when the world is loaded in a newer version. Treated as immutable once built.
 */
public final class WorldSnapshot {

    /** Names of the folders in which the server keeps region files. The last two don't exist in older versions. */
    public static final String REGION = "region", ENTITIES = "entities", POI = "poi";
    public static final String[] FOLDERS = {REGION, ENTITIES, POI};

    private final int dataVersion;
    private final Map<String, Object> extra;
    private final Map<String, SortedMap<Long, byte[]>> folders = new LinkedHashMap<>();

    public WorldSnapshot(int dataVersion, Map<String, Object> extra) {
        this.dataVersion = dataVersion;
        this.extra = extra;

        for (String folder : FOLDERS) {
            folders.put(folder, new TreeMap<>());
        }
    }

    public int getDataVersion() {
        return dataVersion;
    }

    public Map<String, Object> getExtra() {
        return extra;
    }

    public SortedMap<Long, byte[]> getChunks(String folder) {
        return folders.get(folder);
    }

    /**
     * Returns a snapshot with the same chunks, but different extra data.
     */
    public WorldSnapshot withExtra(Map<String, Object> newExtra) {
        WorldSnapshot copy = new WorldSnapshot(dataVersion, newExtra);
        copy.folders.putAll(folders);
        return copy;
    }

    public static long key(int x, int z) {
        return (x & 0xFFFFFFFFL) | ((long) z << 32);
    }

    public static int keyX(long key) {
        return (int) key;
    }

    public static int keyZ(long key) {
        return (int) (key >> 32);
    }
}
