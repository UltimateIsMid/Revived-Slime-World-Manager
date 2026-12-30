package com.grinderwolf.swm.plugin.server;

import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import org.bukkit.generator.ChunkGenerator;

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

    public static ChunkGenerator create(SlimePropertyMap properties) {
        int x = properties.getValue(SlimeProperties.SPAWN_X);
        int y = properties.getValue(SlimeProperties.SPAWN_Y);
        int z = properties.getValue(SlimeProperties.SPAWN_Z);
        String biome = properties.getValue(SlimeProperties.DEFAULT_BIOME);

        return MODERN ? new ModernVoidGenerator(x, y, z, biome) : new LegacyVoidGenerator(x, y, z, biome);
    }
}
