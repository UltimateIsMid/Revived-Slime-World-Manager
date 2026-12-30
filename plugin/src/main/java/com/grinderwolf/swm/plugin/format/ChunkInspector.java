package com.grinderwolf.swm.plugin.format;

import java.io.IOException;
import java.util.Map;

/**
 * Finds out which chunks don't contain anything worth storing, for every chunk layout since 1.8.
 */
public final class ChunkInspector {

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
     * Returns the data version of a chunk, or 0 if it was saved by 1.8.
     */
    public static int getDataVersion(byte[] chunk) throws IOException {
        Object version = Nbt.read(chunk).get("DataVersion");
        return version instanceof Number ? ((Number) version).intValue() : 0;
    }
}
