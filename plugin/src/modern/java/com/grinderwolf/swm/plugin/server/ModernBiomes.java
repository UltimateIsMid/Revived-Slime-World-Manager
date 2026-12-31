package com.grinderwolf.swm.plugin.server;

import org.bukkit.Keyed;
import org.bukkit.Registry;

import java.util.ArrayList;
import java.util.List;

/**
 * Lists the biomes of 1.17.1 and newer, which can come from data packs.
 */
final class ModernBiomes {

    private ModernBiomes() {
    }

    static List<String> getNames() {
        List<String> names = new ArrayList<>();

        // Biomes went from an enum to an interface, so nothing of the type itself can be used
        for (Keyed biome : (Iterable<? extends Keyed>) Registry.BIOME) {
            names.add(biome.getKey().toString());
        }

        return names;
    }
}
