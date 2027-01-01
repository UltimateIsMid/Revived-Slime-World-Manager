package com.grinderwolf.swm.plugin.format;

import com.grinderwolf.swm.plugin.server.ServerVersion;

import java.io.IOException;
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
    /** The chunks as region files, once they've been needed. The array is shared by all snapshots with the same chunks. */
    private final Map<String, Map<String, byte[]>>[] packed;

    @SuppressWarnings("unchecked")
    public WorldSnapshot(int dataVersion, Map<String, Object> extra) {
        this(dataVersion, extra, new Map[1]);
    }

    private WorldSnapshot(int dataVersion, Map<String, Object> extra, Map<String, Map<String, byte[]>>[] packed) {
        this.packed = packed;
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
        WorldSnapshot copy = new WorldSnapshot(dataVersion, newExtra, packed);
        copy.folders.putAll(folders);
        return copy;
    }

    /**
     * Returns the content of all region files, by the name of the folder and then the name of the file. The result
     * is remembered, so only the first call takes a while. The chunks must not be changed anymore afterwards.
     *
     * @param serverVersion the data version of the server that is going to read the files.
     */
    public Map<String, Map<String, byte[]>> pack(int serverVersion) throws IOException {
        synchronized (packed) {
            if (packed[0] == null) {
                Map<String, Map<String, byte[]>> files = new LinkedHashMap<>();

                for (String folder : FOLDERS) {
                    SortedMap<Long, byte[]> chunks = folders.get(folder);

                    if (folder.equals(REGION) && serverVersion >= ServerVersion.V1_13) {
                        chunks = new TreeMap<>(chunks);

                        for (Map.Entry<Long, byte[]> chunk : chunks.entrySet()) {
                            chunk.setValue(ChunkInspector.finish(chunk.getValue()));
                        }
                    }

                    files.put(folder, RegionFolder.pack(chunks, serverVersion >= ServerVersion.V1_15));
                }

                packed[0] = files;
            }

            return packed[0];
        }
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
