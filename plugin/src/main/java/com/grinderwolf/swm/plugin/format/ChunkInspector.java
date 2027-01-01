package com.grinderwolf.swm.plugin.format;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Finds out which chunks don't contain anything worth storing, for every chunk layout since 1.8.
 */
public final class ChunkInspector {

    private static final byte[] POPULATED = "TerrainPopulated".getBytes(StandardCharsets.US_ASCII);

    private ChunkInspector() {
    }

    /**
     * Returns whether a chunk can be left out, because the void generator would create an equivalent one.
     */
    public static boolean isEmpty(String folder, byte[] chunk) throws IOException {
        Map<String, Object> root = Nbt.read(chunk);

        switch (folder) {
            case WorldSnapshot.ENTITIES:
                return isEmpty(Nbt.list(root, "Entities", "entities"));
            case WorldSnapshot.POI:
                Map<String, Object> sections = Nbt.compound(root.get("Sections"));
                return sections != null && sections.isEmpty();
            default:
                return isBlockChunkEmpty(root);
        }
    }

    private static boolean isBlockChunkEmpty(Map<String, Object> root) {
        Map<String, Object> level = Nbt.compound(root.get("Level")); // Removed in 1.18

        if (level == null) {
            level = root;
        }

        if (!isEmpty(Nbt.list(level, "TileEntities", "block_entities")) || !isEmpty(Nbt.list(level, "Entities", "entities"))) {
            return false;
        }

        NbtList sections = Nbt.list(level, "Sections", "sections");

        if (sections == null) {
            // Never drop a chunk because of a layout we don't know about
            return level.containsKey("xPos");
        }

        boolean recognised = sections.isEmpty();

        for (Object element : sections) {
            Map<String, Object> section = Nbt.compound(element);

            if (section == null) {
                return false;
            }

            Object blocks = section.get("Blocks"); // Up to 1.12
            NbtList palette = Nbt.list(section, "Palette"); // 1.13 to 1.17
            Map<String, Object> states = Nbt.compound(section.get("block_states")); // Since 1.18

            if (states != null) {
                palette = Nbt.list(states, "palette");
            }

            if (blocks instanceof byte[]) {
                recognised = true;

                for (byte block : (byte[]) blocks) {
                    if (block != 0) {
                        return false;
                    }
                }
            } else if (palette != null) {
                recognised = true;

                for (Object state : palette) {
                    if (!isAir(state)) {
                        return false;
                    }
                }
            } else if (section.containsKey("BlockLight") || section.containsKey("SkyLight")) {
                recognised = true; // Sections above and below the terrain can contain nothing but light
            }
        }

        return recognised;
    }

    private static boolean isAir(Object state) {
        Map<String, Object> compound = Nbt.compound(state);
        Object name = compound == null ? null : compound.get("Name");

        return "minecraft:air".equals(name) || "minecraft:cave_air".equals(name) || "minecraft:void_air".equals(name);
    }

    private static boolean isEmpty(NbtList list) {
        return list == null || list.isEmpty();
    }

    /**
     * Marks a chunk saved by 1.12 or older as completely generated. Those versions only do that once all the chunks around
     * it exist, which is hardly ever the case in a slime world. Newer servers would throw away all blocks of other chunks
     * and generate them again.
     *
     * @return the same array if there was nothing to change.
     */
    static byte[] finish(byte[] chunk) throws IOException {
        if (!contains(chunk, POPULATED)) { // Much faster than parsing every chunk
            return chunk;
        }

        Map<String, Object> root = Nbt.read(chunk);
        Map<String, Object> level = Nbt.compound(root.get("Level"));

        if (level == null || !(level.get("TerrainPopulated") instanceof Byte)) {
            return chunk;
        }

        if (isSet(level.get("TerrainPopulated")) && isSet(level.get("LightPopulated"))) {
            return chunk;
        }

        level.put("TerrainPopulated", (byte) 1);
        level.put("LightPopulated", (byte) 1);
        return Nbt.write(root);
    }

    private static boolean isSet(Object value) {
        return value instanceof Byte && (Byte) value != 0;
    }

    private static boolean contains(byte[] data, byte[] part) {
        for (int i = 0; i <= data.length - part.length; i++) {
            int matching = 0;

            while (matching < part.length && data[i + matching] == part[matching]) {
                matching++;
            }

            if (matching == part.length) {
                return true;
            }
        }

        return false;
    }

    /**
     * Returns the data version of a chunk, or 0 if it was saved by 1.8.
     */
    public static int getDataVersion(byte[] chunk) throws IOException {
        Object version = Nbt.read(chunk).get("DataVersion");
        return version instanceof Number ? ((Number) version).intValue() : 0;
    }
}
