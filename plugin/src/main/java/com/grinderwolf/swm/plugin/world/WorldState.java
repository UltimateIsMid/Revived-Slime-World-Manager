package com.grinderwolf.swm.plugin.world;

import com.grinderwolf.swm.plugin.server.GameRules;
import org.bukkit.World;
import org.bukkit.WorldBorder;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stores the parts of a world the server keeps outside of its chunks: game rules, time, weather and the world border.
 */
final class WorldState {

    private WorldState() {
    }

    static Map<String, Object> capture(World world) {
        Map<String, Object> state = new LinkedHashMap<>();
        attempt(() -> state.put("gameRules", new LinkedHashMap<String, Object>(GameRules.getAll(world))));
        attempt(() -> state.put("time", world.getFullTime()));
        attempt(() -> state.put("storm", (byte) (world.hasStorm() ? 1 : 0)));
        attempt(() -> state.put("thundering", (byte) (world.isThundering() ? 1 : 0)));
        attempt(() -> {
            WorldBorder border = world.getWorldBorder();
            state.put("borderSize", border.getSize());
            state.put("borderX", border.getCenter().getX());
            state.put("borderZ", border.getCenter().getZ());
        });

        return state;
    }

    static void apply(World world, Object stored) {
        if (!(stored instanceof Map)) {
            return;
        }

        Map<?, ?> state = (Map<?, ?>) stored;
        Object gameRules = state.get("gameRules");

        if (gameRules instanceof Map) {
            attempt(() -> GameRules.setAll(world, (Map<?, ?>) gameRules));
        }

        attempt(() -> {
            if (state.get("time") instanceof Long) {
                world.setFullTime((Long) state.get("time"));
            }
        });
        attempt(() -> world.setStorm(Byte.valueOf((byte) 1).equals(state.get("storm"))));
        attempt(() -> world.setThundering(Byte.valueOf((byte) 1).equals(state.get("thundering"))));
        attempt(() -> {
            if (state.get("borderSize") instanceof Double) {
                WorldBorder border = world.getWorldBorder();
                border.setCenter((Double) state.get("borderX"), (Double) state.get("borderZ"));
                border.setSize((Double) state.get("borderSize"));
            }
        });
    }

    /**
     * None of this is worth failing to load or save a world for, if a server version doesn't support it.
     */
    private static void attempt(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | LinkageError ignored) {
        }
    }
}
