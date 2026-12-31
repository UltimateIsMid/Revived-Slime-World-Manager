package com.grinderwolf.swm.plugin.server;

import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import org.bukkit.block.Biome;
import org.bukkit.generator.ChunkGenerator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Creates the generator matching the API of the running server.
 */
public final class VoidGenerators {

    private static final boolean MODERN = hasModernApi();

    private VoidGenerators() {
    }

    private static boolean hasModernApi() {
        try {
            Class.forName("org.bukkit.generator.BiomeProvider");
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    /**
     * Returns the names of all biomes.
     */
    public static List<String> getBiomes() {
        List<String> names = new ArrayList<>();

        if (MODERN) {
            names.addAll(ModernBiomes.getNames());
        } else {
            for (Biome biome : Biome.values()) {
                names.add("minecraft:" + biome.name().toLowerCase(Locale.ROOT));
            }
        }

        names.remove("minecraft:custom"); // Stands for biomes the API doesn't know
        return names;
    }

    /**
     * Returns the full name of a biome, or null if this server doesn't have it.
     */
    public static String findBiome(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        String full = lower.indexOf(':') < 0 ? "minecraft:" + lower : lower;
        return getBiomes().contains(full) ? full : null;
    }

    public static ChunkGenerator create(SlimePropertyMap properties) {
        int x = properties.getValue(SlimeProperties.SPAWN_X);
        int y = properties.getValue(SlimeProperties.SPAWN_Y);
        int z = properties.getValue(SlimeProperties.SPAWN_Z);
        String biome = properties.getValue(SlimeProperties.DEFAULT_BIOME);

        return MODERN ? new ModernVoidGenerator(x, y, z, biome) : new LegacyVoidGenerator(x, y, z, biome);
    }
}
