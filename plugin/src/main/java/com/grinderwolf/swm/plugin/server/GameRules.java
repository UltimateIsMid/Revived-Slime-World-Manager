package com.grinderwolf.swm.plugin.server;

import org.bukkit.World;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Reads and changes game rules as text. The API that did just that was replaced in 1.13 and later removed by Spigot, and
 * its replacement has changed from a class to an interface since, so it can only be used through reflection.
 */
public final class GameRules {

    /** Rules that were given an entirely new name in 1.21.11. All others only went from camelCase to snake_case. */
    private static final Map<String, String> RENAMED = new HashMap<>();

    static {
        RENAMED.put("announceAdvancements", "show_advancement_messages");
        RENAMED.put("doDaylightCycle", "advance_time");
        RENAMED.put("doWeatherCycle", "advance_weather");
        RENAMED.put("doEntityDrops", "entity_drops");
        RENAMED.put("doImmediateRespawn", "immediate_respawn");
        RENAMED.put("doInsomnia", "spawn_phantoms");
        RENAMED.put("doLimitedCrafting", "limited_crafting");
        RENAMED.put("doMobLoot", "mob_drops");
        RENAMED.put("doMobSpawning", "spawn_mobs");
        RENAMED.put("doPatrolSpawning", "spawn_patrols");
        RENAMED.put("doTileDrops", "block_drops");
        RENAMED.put("doTraderSpawning", "spawn_wandering_traders");
        RENAMED.put("doVinesSpread", "spread_vines");
        RENAMED.put("doWardenSpawning", "spawn_wardens");
        RENAMED.put("naturalRegeneration", "natural_health_regeneration");
        RENAMED.put("spawnRadius", "respawn_radius");
        RENAMED.put("maxCommandChainLength", "max_command_sequence_length");
        RENAMED.put("maxCommandForkCount", "max_command_forks");
        RENAMED.put("commandModificationBlockLimit", "max_block_modifications");
        RENAMED.put("snowAccumulationHeight", "max_snow_accumulation_height");
        RENAMED.put("commandBlocksEnabled", "command_blocks_work");
        RENAMED.put("enableCommandBlocks", "command_blocks_work");
        RENAMED.put("spawnerBlocksEnabled", "spawner_blocks_work");
        RENAMED.put("minecartMaxSpeed", "max_minecart_speed");
    }

    /** Rules that mean the opposite of what they used to. */
    private static final Map<String, String> INVERTED = new HashMap<>();

    static {
        INVERTED.put("disableRaids", "raids");
        INVERTED.put("disableElytraMovementCheck", "elytra_movement_check");
        INVERTED.put("disablePlayerMovementCheck", "player_movement_check");
    }

    private static final Method GET_BY_NAME, GET_TYPE, GET_VALUE, SET_VALUE;

    static {
        Method getByName = null, getType = null, getValue = null, setValue = null;

        try {
            Class<?> gameRule = Class.forName("org.bukkit.GameRule");
            getByName = gameRule.getMethod("getByName", String.class);
            getType = gameRule.getMethod("getType");
            getValue = World.class.getMethod("getGameRuleValue", gameRule);
            setValue = World.class.getMethod("setGameRule", gameRule, Object.class);
        } catch (ReflectiveOperationException ignored) { // 1.12 and older
        }

        GET_BY_NAME = getByName;
        GET_TYPE = getType;
        GET_VALUE = getValue;
        SET_VALUE = setValue;
    }

    private GameRules() {
    }

    public static Map<String, String> getAll(World world) {
        Map<String, String> values = new LinkedHashMap<>();

        for (String name : world.getGameRules()) {
            String value = get(world, name);

            if (value != null) {
                values.put(name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name, value);
            }
        }

        return values;
    }

    @SuppressWarnings("deprecation")
    public static String get(World world, String name) {
        try {
            if (SET_VALUE == null) {
                return world.getGameRuleValue(name);
            }

            Object rule = GET_BY_NAME.invoke(null, name);
            Object value = rule == null ? null : GET_VALUE.invoke(world, rule);
            return value == null ? null : value.toString();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null; // Can be part of a disabled experiment
        }
    }

    /**
     * Finds a game rule by its name, which can be from another version or have the wrong case.
     *
     * @return the name used by this server, or null if there is no such rule.
     */
    public static String find(World world, String name) {
        if (exists(world, name)) {
            return name;
        }

        for (String rule : getAll(world).keySet()) {
            if (rule.equalsIgnoreCase(name)) {
                return rule;
            }
        }

        String renamed = rename(name);
        return exists(world, renamed) ? renamed : null;
    }

    /**
     * Checks a value for a game rule returned by {@link #find(World, String)}.
     *
     * @return the value the way the server writes it, or null if it's not a valid one.
     */
    public static String parseValue(World world, String rule, String value) {
        String current = get(world, rule);

        if ("true".equals(current) || "false".equals(current)) {
            String lower = value.toLowerCase(Locale.ROOT);
            return lower.equals("true") || lower.equals("false") ? lower : null;
        }

        try {
            return String.valueOf(Integer.parseInt(value));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static boolean exists(World world, String name) {
        // Up to 1.12, rules that don't exist have an empty value
        return SET_VALUE == null ? world.isGameRule(name) : get(world, name) != null;
    }

    private static String rename(String name) {
        String renamed = RENAMED.get(name);
        return renamed == null ? name.replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT) : renamed;
    }

    /**
     * Changes game rules, which can be from another version. The ones that don't exist are ignored.
     */
    public static void setAll(World world, Map<?, ?> values) {
        for (Map.Entry<?, ?> entry : values.entrySet()) {
            String name = String.valueOf(entry.getKey());
            String value = String.valueOf(entry.getValue());

            if (get(world, name) != null) {
                set(world, name, value);
            } else if (INVERTED.containsKey(name)) {
                set(world, INVERTED.get(name), String.valueOf(!Boolean.parseBoolean(value)));
            } else if (name.equals("doFireTick")) {
                if (!Boolean.parseBoolean(value)) {
                    set(world, "fire_spread_radius_around_player", "0");
                }
            } else {
                set(world, rename(name), value);
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static void set(World world, String name, String value) {
        String current = get(world, name);

        if (current == null || current.equals(value)) {
            return;
        }

        try {
            if (SET_VALUE == null) {
                world.setGameRuleValue(name, value);
                return;
            }

            Object rule = GET_BY_NAME.invoke(null, name);
            Object parsed = GET_TYPE.invoke(rule) == Integer.class ? (Object) Integer.valueOf(value) : Boolean.valueOf(value);
            SET_VALUE.invoke(world, rule, parsed);
        } catch (ReflectiveOperationException | RuntimeException ignored) { // The value is not valid in this version
        }
    }
}
