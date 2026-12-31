package com.grinderwolf.swm.plugin.server;

import org.bukkit.Bukkit;
import org.bukkit.World;

import java.io.File;
import java.util.Locale;

/**
 * Knows where the server expects the files of a world to be.
 */
public enum WorldLayout {

    /** Up to 1.21.11: <code>world/region</code>, <code>world/DIM-1/region</code> and <code>world/DIM1/region</code>. */
    CLASSIC {
        @Override
        public File getRoot(String worldName) {
            return new File(Bukkit.getWorldContainer(), worldName);
        }

        @Override
        public File getDimension(String worldName, World.Environment environment) {
            switch (environment) {
                case NETHER:
                    return new File(getRoot(worldName), "DIM-1");
                case THE_END:
                    return new File(getRoot(worldName), "DIM1");
                default:
                    return getRoot(worldName);
            }
        }
    },

    /** Spigot 26.1+: every world is still a folder of its own, with <code>dimensions/minecraft/overworld/region</code> inside. */
    DIMENSIONS {
        @Override
        public File getRoot(String worldName) {
            return new File(Bukkit.getWorldContainer(), worldName);
        }

        @Override
        public File getDimension(String worldName, World.Environment environment) {
            String name = environment == World.Environment.NETHER ? "the_nether"
                    : environment == World.Environment.THE_END ? "the_end" : "overworld";
            return new File(getRoot(worldName), "dimensions/minecraft/" + name);
        }
    },

    /** Paper 26.1+: all worlds are dimensions inside the folder of the main world. */
    SHARED {
        @Override
        public File getRoot(String worldName) {
            File overworld = Bukkit.getWorlds().get(0).getWorldFolder().getAbsoluteFile();
            return new File(overworld.getParentFile(), worldName.toLowerCase(Locale.ROOT));
        }

        @Override
        public File getDimension(String worldName, World.Environment environment) {
            return getRoot(worldName);
        }
    };

    /**
     * Returns the folder that contains all worlds.
     */
    public File getContainer() {
        return getRoot("any").getParentFile();
    }

    /**
     * Returns the folder that contains everything the server stores of a world.
     */
    public abstract File getRoot(String worldName);

    /**
     * Returns the folder that contains the region folder of a world.
     */
    public abstract File getDimension(String worldName, World.Environment environment);

    /**
     * Detects the layout by looking at the main world, so it has to be loaded.
     */
    public static WorldLayout detect() {
        File main = Bukkit.getWorlds().get(0).getWorldFolder().getAbsoluteFile().toPath().normalize().toFile();
        File namespace = main.getParentFile();

        if (namespace != null && namespace.getParentFile() != null && namespace.getParentFile().getName().equals("dimensions")) {
            return SHARED;
        }

        return new File(main, "dimensions/minecraft/overworld").isDirectory() ? DIMENSIONS : CLASSIC;
    }
}
