package com.grinderwolf.swm.plugin.server;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Generates nothing at all, for 1.8 to 1.16.
 */
final class LegacyVoidGenerator extends ChunkGenerator {

    private final int spawnX, spawnY, spawnZ;
    private final Biome biome;

    LegacyVoidGenerator(int spawnX, int spawnY, int spawnZ, String biomeName) {
        this.spawnX = spawnX;
        this.spawnY = spawnY;
        this.spawnZ = spawnZ;
        this.biome = findBiome(biomeName);
    }

    private static Biome findBiome(String name) {
        String constant = name.substring(name.indexOf(':') + 1).toUpperCase(Locale.ROOT);

        for (Biome biome : Biome.values()) {
            if (biome.name().equals(constant)) {
                return biome;
            }
        }

        return Biome.PLAINS;
    }

    @Override
    public ChunkData generateChunkData(World world, Random random, int x, int z, BiomeGrid biomes) {
        fill(biomes);
        return createChunkData(world);
    }

    /**
     * Used by the first builds of 1.8, which don't have the method above.
     */
    @Override
    public byte[][] generateBlockSections(World world, Random random, int x, int z, BiomeGrid biomes) {
        fill(biomes);
        return new byte[world.getMaxHeight() / 16][];
    }

    @SuppressWarnings("deprecation")
    private void fill(BiomeGrid biomes) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                biomes.setBiome(x, z, biome);
            }
        }
    }

    @Override
    public List<BlockPopulator> getDefaultPopulators(World world) {
        return Collections.emptyList();
    }

    @Override
    public boolean canSpawn(World world, int x, int z) {
        return true;
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        return new Location(world, spawnX, spawnY, spawnZ);
    }
}
