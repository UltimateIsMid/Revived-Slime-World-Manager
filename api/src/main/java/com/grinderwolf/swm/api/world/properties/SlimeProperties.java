package com.grinderwolf.swm.api.world.properties;

import com.grinderwolf.swm.api.world.properties.type.SlimePropertyBoolean;
import com.grinderwolf.swm.api.world.properties.type.SlimePropertyFloat;
import com.grinderwolf.swm.api.world.properties.type.SlimePropertyInt;
import com.grinderwolf.swm.api.world.properties.type.SlimePropertyString;
import com.grinderwolf.swm.api.world.properties.type.SlimePropertyStringMap;

import java.util.Map;

/**
 * Class with all existing slime world properties.
 */
public class SlimeProperties {

    /**
     * The X coordinate of the world spawn
     */
    public static final SlimeProperty<Integer> SPAWN_X = new SlimePropertyInt("spawnX", 0);

    /**
     * The Y coordinate of the world spawn
     */
    public static final SlimeProperty<Integer> SPAWN_Y = new SlimePropertyInt("spawnY", 255);

    /**
     * The Z coordinate of the world spawn
     */
    public static final SlimeProperty<Integer> SPAWN_Z = new SlimePropertyInt("spawnZ", 0);

    /**
     * The direction players face at the world spawn, in degrees
     */
    public static final SlimeProperty<Float> SPAWN_YAW = new SlimePropertyFloat("spawnYaw", 0F, (value) -> !value.isNaN() && !value.isInfinite());

    /**
     * The difficulty set for the world
     */
    public static final SlimeProperty<String> DIFFICULTY = new SlimePropertyString("difficulty", "peaceful", (value) ->
        value.equalsIgnoreCase("peaceful") || value.equalsIgnoreCase("easy")
            || value.equalsIgnoreCase("normal") || value.equalsIgnoreCase("hard")
    );

    /**
     * Whether monsters are allowed to spawn at night or in the dark
     */
    public static final SlimeProperty<Boolean> ALLOW_MONSTERS = new SlimePropertyBoolean("allowMonsters", true);

    /**
     * Whether peaceful animals are allowed to spawn
     */
    public static final SlimeProperty<Boolean> ALLOW_ANIMALS = new SlimePropertyBoolean("allowAnimals", true);

    /**
     * Whether the dragon battle should be enabled in end worlds. Has no effect in 1.8, where there is none
     */
    public static final SlimeProperty<Boolean> DRAGON_BATTLE = new SlimePropertyBoolean("dragonBattle", false);

    /**
     * Whether PVP combat is allowed
     */
    public static final SlimeProperty<Boolean> PVP = new SlimePropertyBoolean("pvp", true);

    /**
     * The environment of the world
     */
    public static final SlimeProperty<String> ENVIRONMENT = new SlimePropertyString("environment", "normal", (value) ->
        value.equalsIgnoreCase("normal") || value.equalsIgnoreCase("nether") || value.equalsIgnoreCase("the_end")
    );

    /**
     * The type of world
     */
    public static final SlimeProperty<String> WORLD_TYPE = new SlimePropertyString("worldtype", "default", (value) ->
        value.equalsIgnoreCase("default") || value.equalsIgnoreCase("flat") || value.equalsIgnoreCase("large_biomes")
            || value.equalsIgnoreCase("amplified") || value.equalsIgnoreCase("customized")
            || value.equalsIgnoreCase("debug_all_block_states") || value.equalsIgnoreCase("default_1_1")
    );

    /**
     * The default biome generated in empty chunks
     */
    public static final SlimeProperty<String> DEFAULT_BIOME = new SlimePropertyString("defaultBiome", "minecraft:plains");

    /**
     * Game rules which are set every time the world is loaded. All others keep the value they had when the world was stored
     */
    public static final SlimeProperty<Map<String, String>> GAME_RULES = new SlimePropertyStringMap("gameRules");

    /**
     * Whether only the chunks between {@link #SAVE_MIN_X}, {@link #SAVE_MIN_Z}, {@link #SAVE_MAX_X} and {@link #SAVE_MAX_Z}
     * are stored. These are chunk coordinates (a chunk is 16 blocks wide), and all of them are included. Everything
     * outside is lost once the world is stored and unloaded
     */
    public static final SlimeProperty<Boolean> SHOULD_LIMIT_SAVE = new SlimePropertyBoolean("hasSaveBounds", false);

    public static final SlimeProperty<Integer> SAVE_MIN_X = new SlimePropertyInt("saveMinX", 0);
    public static final SlimeProperty<Integer> SAVE_MIN_Z = new SlimePropertyInt("saveMinZ", 0);

    public static final SlimeProperty<Integer> SAVE_MAX_X = new SlimePropertyInt("saveMaxX", 0);
    public static final SlimeProperty<Integer> SAVE_MAX_Z = new SlimePropertyInt("saveMaxZ", 0);
}
