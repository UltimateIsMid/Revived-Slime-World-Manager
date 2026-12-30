package com.grinderwolf.swm.plugin.format;

import com.github.luben.zstd.Zstd;
import com.grinderwolf.swm.api.exceptions.NewerFormatException;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the .slime files written by SWM and ASWM (Slime Region Format v1 to v9), and turns them into the
 * chunk NBT the matching Minecraft version would have written. See LEGACY_SLIME_FORMAT.txt for the layout.
 */
final class LegacySlimeReader {

    private static final byte LAST_VERSION = 9;

    private LegacySlimeReader() {
    }

    static boolean isLegacy(byte[] data) {
        return data.length > 2 && data[0] == (byte) 0xB1 && data[1] == 0x0B;
    }

    static WorldSnapshot read(byte[] data) throws IOException, NewerFormatException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        in.readShort();
        byte version = in.readByte();

        if (version > LAST_VERSION) {
            // v10 and newer are AdvancedSlimePaper formats
            throw new NewerFormatException(version);
        }

        int worldVersion = 0;

        if (version >= 6) {
            worldVersion = in.readByte();
        } else if (version >= 4) {
            worldVersion = in.readBoolean() ? 4 : 1;
        }

        int minX = in.readShort();
        int minZ = in.readShort();
        int width = in.readUnsignedShort();
        int depth = in.readUnsignedShort();

        if (width == 0 || depth == 0) {
            throw new IOException("Invalid world size");
        }

        byte[] bitmask = new byte[(int) (((long) width * depth + 7) / 8)];
        in.readFully(bitmask);
        BitSet chunkBits = BitSet.valueOf(bitmask);

        byte[] chunkData = readCompressed(in);
        NbtList tiles = readList(readCompressed(in), "tiles");
        NbtList entities = version >= 3 && in.readBoolean() ? readList(readCompressed(in), "entities") : null;
        Map<String, Object> extra = version >= 2 ? readCompound(readCompressed(in)) : null;

        if (worldVersion == 0) {
            worldVersion = guessWorldVersion(tiles);
        }

        Map<Long, List<Object>> tilesByChunk = new LinkedHashMap<>();
        Map<Long, List<Object>> entitiesByChunk = new LinkedHashMap<>();

        if (tiles != null) {
            for (Object tile : tiles) {
                Map<String, Object> compound = Nbt.compound(tile);
                long key = WorldSnapshot.key(((Number) compound.get("x")).intValue() >> 4, ((Number) compound.get("z")).intValue() >> 4);
                tilesByChunk.computeIfAbsent(key, k -> new ArrayList<>()).add(tile);
            }
        }

        if (entities != null) {
            for (Object entity : entities) {
                NbtList position = Nbt.list(Nbt.compound(entity), "Pos");
                int x = (int) Math.floor((Double) position.get(0));
                int z = (int) Math.floor((Double) position.get(2));
                entitiesByChunk.computeIfAbsent(WorldSnapshot.key(x >> 4, z >> 4), k -> new ArrayList<>()).add(entity);
            }
        }

        DataInputStream chunks = new DataInputStream(new ByteArrayInputStream(chunkData));
        Map<Long, Map<String, Object>> levels = new LinkedHashMap<>();
        boolean biomes3d = false;

        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                if (chunkBits.get(z * width + x)) {
                    Map<String, Object> level = readChunk(chunks, version, worldVersion, minX + x, minZ + z);
                    levels.put(WorldSnapshot.key(minX + x, minZ + z), level);
                    biomes3d |= level.get("Biomes") instanceof int[] && ((int[]) level.get("Biomes")).length > 256;
                }
            }
        }

        int dataVersion = getDataVersion(worldVersion, biomes3d);
        WorldSnapshot snapshot = new WorldSnapshot(dataVersion, new LinkedHashMap<>());

        for (Map.Entry<Long, Map<String, Object>> entry : levels.entrySet()) {
            long key = entry.getKey();
            Map<String, Object> level = entry.getValue();
            NbtList chunkTiles = new NbtList(Nbt.COMPOUND, tilesByChunk.getOrDefault(key, new ArrayList<>()));
            List<Object> chunkEntities = entitiesByChunk.get(key);
            Map<String, Object> root = new LinkedHashMap<>();

            if (dataVersion > 0) {
                root.put("DataVersion", dataVersion);
            }

            if (worldVersion >= 8) {
                level.put("block_entities", chunkTiles);
                root.putAll(level);
            } else {
                level.put("TileEntities", chunkTiles);

                if (worldVersion < 7) {
                    level.put("Entities", new NbtList(Nbt.COMPOUND, chunkEntities == null ? new ArrayList<>() : chunkEntities));
                }

                root.put("Level", level);
            }

            snapshot.getChunks(WorldSnapshot.REGION).put(key, Nbt.write(root));
        }

        if (worldVersion >= 7) { // Entities are stored apart from the blocks since 1.17
            for (Map.Entry<Long, List<Object>> entry : entitiesByChunk.entrySet()) {
                Map<String, Object> root = new LinkedHashMap<>();
                root.put("DataVersion", dataVersion);
                root.put("Position", new int[]{WorldSnapshot.keyX(entry.getKey()), WorldSnapshot.keyZ(entry.getKey())});
                root.put("Entities", new NbtList(Nbt.COMPOUND, entry.getValue()));
                snapshot.getChunks(WorldSnapshot.ENTITIES).put(entry.getKey(), Nbt.write(root));
            }
        }

        if (extra != null) {
            snapshot.getExtra().putAll(extra);
        }

        return snapshot;
    }

    private static int getDataVersion(int worldVersion, boolean biomes3d) throws IOException {
        switch (worldVersion) {
            case 1:
                return 0; // 1.8
            case 2:
                return 169; // 1.9
            case 3:
                return 819; // 1.11
            case 4:
                return 1519; // 1.13
            case 5:
                return biomes3d ? 2225 : 1952; // 1.15 and 1.14, which share a world version
            case 6:
                return 2566; // 1.16
            case 7:
                return 2724; // 1.17
            case 8:
            case 9:
                return 2975; // 1.18.2
            default:
                throw new IOException("Unknown world version " + worldVersion);
        }
    }

    /**
     * Formats older than v4 don't tell the version, but block entity ids were namespaced in 1.11.
     */
    private static int guessWorldVersion(NbtList tiles) {
        if (tiles != null) {
            for (Object tile : tiles) {
                if (String.valueOf(Nbt.compound(tile).get("id")).contains(":")) {
                    return 3;
                }
            }
        }

        return 1;
    }

    private static Map<String, Object> readChunk(DataInputStream in, int version, int worldVersion, int x, int z) throws IOException {
        Map<String, Object> level = new LinkedHashMap<>();
        level.put("xPos", x);
        level.put("zPos", z);
        level.put("LastUpdate", 0L);
        level.put("InhabitedTime", 0L);

        if (worldVersion >= 4) {
            Map<String, Object> heightmaps = readCompound(readArray(in));
            level.put("Heightmaps", heightmaps == null ? new LinkedHashMap<>() : heightmaps);
            level.put("Status", worldVersion == 4 ? "postprocessed" : "full");
        } else {
            int[] heightMap = new int[256];

            for (int i = 0; i < heightMap.length; i++) {
                heightMap[i] = in.readInt();
            }

            level.put("HeightMap", heightMap);
            level.put("V", (byte) 1);
            level.put("TerrainPopulated", (byte) 1);
        }

        if (version == 8 && worldVersion < 4) {
            in.readInt(); // v8 mistakenly stored a length here
        }

        if (worldVersion < 4) {
            byte[] biomes = new byte[256];
            in.readFully(biomes);
            level.put("Biomes", biomes);
        } else if (worldVersion < 8) {
            int[] biomes = new int[version >= 8 ? in.readInt() : 256];

            for (int i = 0; i < biomes.length; i++) {
                biomes[i] = in.readInt();
            }

            level.put("Biomes", biomes);
        }

        NbtList sections = new NbtList(Nbt.COMPOUND);
        boolean lit = true;

        if (worldVersion >= 8) {
            int minSection = in.readInt();
            in.readInt(); // Max section
            int count = in.readInt();
            level.put("yPos", minSection);

            for (int i = 0; i < count; i++) {
                lit &= readSection(in, sections, version, worldVersion, in.readInt() + minSection);
            }
        } else {
            byte[] bitmask = new byte[2];
            in.readFully(bitmask);
            BitSet sectionBits = BitSet.valueOf(bitmask);

            for (int y = 0; y < 16; y++) {
                if (sectionBits.get(y)) {
                    lit &= readSection(in, sections, version, worldVersion, y);
                }
            }
        }

        level.put(worldVersion >= 8 ? "sections" : "Sections", sections);
        level.put(worldVersion >= 4 ? "isLightOn" : "LightPopulated", (byte) (lit ? 1 : 0));
        return level;
    }

    /**
     * @return whether the section contained light.
     */
    private static boolean readSection(DataInputStream in, NbtList sections, int version, int worldVersion, int y) throws IOException {
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("Y", (byte) y);
        byte[] blockLight = version < 5 || in.readBoolean() ? readNibbles(in) : null;

        if (worldVersion >= 8) {
            section.put("block_states", readCompound(readArray(in)));
            section.put("biomes", readCompound(readArray(in)));
        } else if (worldVersion >= 4) {
            NbtList palette = new NbtList(Nbt.COMPOUND);
            int paletteSize = in.readInt();

            for (int i = 0; i < paletteSize; i++) {
                palette.add(readCompound(readArray(in)));
            }

            long[] states = new long[in.readInt()];

            for (int i = 0; i < states.length; i++) {
                states[i] = in.readLong();
            }

            section.put("Palette", palette);
            section.put("BlockStates", states);
        } else {
            byte[] blocks = new byte[4096];
            in.readFully(blocks);
            section.put("Blocks", blocks);
            section.put("Data", readNibbles(in));
        }

        byte[] skyLight = version < 5 || in.readBoolean() ? readNibbles(in) : null;

        if (version < 4) { // HypixelBlocks3, never used outside of Hypixel
            int length = in.readShort();
            in.readFully(new byte[Math.max(0, length)]);
        }

        if (worldVersion < 4) { // These versions fail to load chunks without light
            section.put("BlockLight", blockLight == null ? new byte[2048] : blockLight);
            section.put("SkyLight", skyLight == null ? new byte[2048] : skyLight);
        } else {
            if (blockLight != null) {
                section.put("BlockLight", blockLight);
            }

            if (skyLight != null) {
                section.put("SkyLight", skyLight);
            }
        }

        sections.add(section);
        return blockLight != null || skyLight != null;
    }

    private static byte[] readNibbles(DataInputStream in) throws IOException {
        byte[] nibbles = new byte[2048];
        in.readFully(nibbles);
        return nibbles;
    }

    private static byte[] readArray(DataInputStream in) throws IOException {
        int length = in.readInt();

        if (length < 0 || length > in.available()) {
            throw new IOException("Invalid length " + length);
        }

        byte[] array = new byte[length];
        in.readFully(array);
        return array;
    }

    private static byte[] readCompressed(DataInputStream in) throws IOException {
        int compressedLength = in.readInt();
        int length = in.readInt();

        if (compressedLength < 0 || compressedLength > in.available() || length < 0) {
            throw new IOException("Invalid length");
        }

        byte[] compressed = new byte[compressedLength];
        in.readFully(compressed);

        if (length == 0) {
            return new byte[0];
        }

        byte[] data = new byte[length];
        long result = Zstd.decompress(data, compressed);

        if (Zstd.isError(result) || result != length) {
            throw new IOException("Failed to decompress world data");
        }

        return data;
    }

    private static Map<String, Object> readCompound(byte[] data) throws IOException {
        return data.length == 0 ? null : Nbt.read(data);
    }

    private static NbtList readList(byte[] data, String name) throws IOException {
        Map<String, Object> compound = readCompound(data);
        return compound == null ? null : Nbt.list(compound, name);
    }
}
