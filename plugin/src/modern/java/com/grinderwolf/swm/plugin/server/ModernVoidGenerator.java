package com.grinderwolf.swm.plugin.server;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Generates nothing at all, for 1.17.1 and newer. Generators do nothing by default in these versions.
 */
public final class ModernVoidGenerator extends ChunkGenerator {

    private final int spawnX, spawnY, spawnZ;
    private final Biome biome, listed;

    public ModernVoidGenerator(int spawnX, int spawnY, int spawnZ, String biomeName) {
        this.spawnX = spawnX;
        this.spawnY = spawnY;
        this.spawnZ = spawnZ;

        NamespacedKey key = NamespacedKey.fromString(biomeName.toLowerCase(Locale.ROOT));
        Biome found = key == null ? null : Registry.BIOME.get(key);
        this.biome = found == null ? Registry.BIOME.get(NamespacedKey.minecraft("plains")) : found;
        Biome theVoid = Registry.BIOME.get(NamespacedKey.minecraft("the_void"));
        this.listed = theVoid == null ? biome : theVoid;
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo worldInfo) {
        return new BiomeProvider() {
            @Override
            public Biome getBiome(WorldInfo info, int x, int y, int z) {
                return biome;
            }

            /**
             * The server only uses this list to find out which structures could be generated. As soon as strongholds are
             * possible, it looks for places for all of them whenever a world is created, even if structures are turned off.
             * That keeps all processor cores busy for a while, so this names a biome without any structures instead.
             */
            @Override
            public List<Biome> getBiomes(WorldInfo info) {
                return Collections.singletonList(listed);
            }
        };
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
