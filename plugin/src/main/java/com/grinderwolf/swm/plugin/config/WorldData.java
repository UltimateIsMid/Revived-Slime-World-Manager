package com.grinderwolf.swm.plugin.config;

import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimeProperty;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import org.bukkit.Difficulty;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The configuration of a single world inside worlds.yml.
 */
public final class WorldData {

    /** The settings that can be changed one by one, spelled like inside the file. */
    public static final List<String> SETTINGS = Collections.unmodifiableList(Arrays.asList("difficulty", "allowMonsters", "allowAnimals", "pvp",
            "dragonBattle", "environment", "worldType", "defaultBiome", "saveBounds", "loadOnStartup", "readOnly"));

    private static final String NO_BOUNDS = "none";
    private static final List<String> BOOLEANS = Arrays.asList("true", "false");

    private String dataSource = "file";
    private String spawn = "0.5, 255, 0.5";
    private String difficulty = "peaceful";
    private boolean allowMonsters = true;
    private boolean allowAnimals = true;
    private boolean dragonBattle = false;
    private boolean pvp = true;
    private String environment = "normal";
    private String worldType = "default";
    private String defaultBiome = "minecraft:plains";
    private String saveBounds = NO_BOUNDS;
    private boolean loadOnStartup = true;
    private boolean readOnly = false;
    private final Map<String, String> gameRules = new LinkedHashMap<>();

    public WorldData() {
    }

    /**
     * Creates the configuration of a world that already has properties.
     */
    public WorldData(String dataSource, SlimePropertyMap properties) {
        this.dataSource = dataSource;
        spawn = properties.getValue(SlimeProperties.SPAWN_X) + ", " + properties.getValue(SlimeProperties.SPAWN_Y) + ", "
                + properties.getValue(SlimeProperties.SPAWN_Z);
        float yaw = properties.getValue(SlimeProperties.SPAWN_YAW);

        if (yaw != 0) {
            spawn += ", " + yaw;
        }

        difficulty = properties.getValue(SlimeProperties.DIFFICULTY);
        allowMonsters = properties.getValue(SlimeProperties.ALLOW_MONSTERS);
        allowAnimals = properties.getValue(SlimeProperties.ALLOW_ANIMALS);
        dragonBattle = properties.getValue(SlimeProperties.DRAGON_BATTLE);
        pvp = properties.getValue(SlimeProperties.PVP);
        environment = properties.getValue(SlimeProperties.ENVIRONMENT);
        worldType = properties.getValue(SlimeProperties.WORLD_TYPE);
        defaultBiome = properties.getValue(SlimeProperties.DEFAULT_BIOME);

        if (properties.getValue(SlimeProperties.SHOULD_LIMIT_SAVE)) {
            saveBounds = properties.getValue(SlimeProperties.SAVE_MIN_X) + ", " + properties.getValue(SlimeProperties.SAVE_MIN_Z) + ", "
                    + properties.getValue(SlimeProperties.SAVE_MAX_X) + ", " + properties.getValue(SlimeProperties.SAVE_MAX_Z);
        }

        gameRules.putAll(properties.getValue(SlimeProperties.GAME_RULES));
    }

    WorldData(ConfigurationSection section) {
        dataSource = section.getString("source", dataSource);
        spawn = section.getString("spawn", spawn);
        difficulty = section.getString("difficulty", difficulty);
        allowMonsters = section.getBoolean("allowMonsters", allowMonsters);
        allowAnimals = section.getBoolean("allowAnimals", allowAnimals);
        dragonBattle = section.getBoolean("dragonBattle", dragonBattle);
        pvp = section.getBoolean("pvp", pvp);
        environment = section.getString("environment", environment);
        worldType = section.getString("worldType", worldType);
        defaultBiome = section.getString("defaultBiome", defaultBiome);
        saveBounds = section.getString("saveBounds", saveBounds);
        loadOnStartup = section.getBoolean("loadOnStartup", loadOnStartup);
        readOnly = section.getBoolean("readOnly", readOnly);
        ConfigurationSection rules = section.getConfigurationSection("gameRules");

        if (rules != null) {
            for (String rule : rules.getKeys(false)) {
                gameRules.put(rule, String.valueOf(rules.get(rule)));
            }
        }
    }

    void write(ConfigurationSection section) {
        section.set("source", dataSource);
        section.set("spawn", spawn);
        section.set("difficulty", difficulty);
        section.set("allowMonsters", allowMonsters);
        section.set("allowAnimals", allowAnimals);
        section.set("dragonBattle", dragonBattle);
        section.set("pvp", pvp);
        section.set("environment", environment);
        section.set("worldType", worldType);
        section.set("defaultBiome", defaultBiome);
        section.set("saveBounds", saveBounds.equalsIgnoreCase(NO_BOUNDS) ? null : saveBounds);
        section.set("loadOnStartup", loadOnStartup);
        section.set("readOnly", readOnly);
        Map<String, Object> rules = new LinkedHashMap<>();

        for (Map.Entry<String, String> rule : gameRules.entrySet()) {
            String value = rule.getValue();
            rules.put(rule.getKey(), BOOLEANS.contains(value) ? (Object) Boolean.valueOf(value)
                    : value.matches("-?\\d{1,9}") ? (Object) Integer.valueOf(value) : value);
        }

        section.set("gameRules", null);

        if (!rules.isEmpty()) {
            section.createSection("gameRules", rules);
        }
    }

    /**
     * @throws IllegalArgumentException if a value is not valid.
     */
    @SuppressWarnings("deprecation")
    public SlimePropertyMap toPropertyMap() {
        double[] position = parseNumbers(spawn);

        if (position == null || position.length < 3) {
            throw new IllegalArgumentException(Messages.get("reason.invalid-spawn", "value", spawn));
        }

        try {
            Difficulty.valueOf(difficulty.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(Messages.get("reason.invalid-difficulty", "value", difficulty));
        }

        String environmentName = environment;

        if (environment.matches("-?\\d+")) {
            World.Environment byId = World.Environment.getEnvironment(Integer.parseInt(environment));
            environmentName = byId == null ? environment : byId.name();
        }

        SlimePropertyMap properties = new SlimePropertyMap();
        properties.setValue(SlimeProperties.SPAWN_X, (int) Math.floor(position[0]));
        properties.setValue(SlimeProperties.SPAWN_Y, (int) Math.floor(position[1]));
        properties.setValue(SlimeProperties.SPAWN_Z, (int) Math.floor(position[2]));
        properties.setValue(SlimeProperties.SPAWN_YAW, position.length > 3 ? (float) position[3] : 0F);
        properties.setValue(SlimeProperties.DIFFICULTY, difficulty);
        properties.setValue(SlimeProperties.ALLOW_MONSTERS, allowMonsters);
        properties.setValue(SlimeProperties.ALLOW_ANIMALS, allowAnimals);
        properties.setValue(SlimeProperties.DRAGON_BATTLE, dragonBattle);
        properties.setValue(SlimeProperties.PVP, pvp);
        set(properties, SlimeProperties.ENVIRONMENT, environmentName, "reason.invalid-environment");
        set(properties, SlimeProperties.WORLD_TYPE, worldType, "reason.invalid-world-type");
        properties.setValue(SlimeProperties.DEFAULT_BIOME, defaultBiome);
        boolean limited = !saveBounds.equalsIgnoreCase(NO_BOUNDS);
        properties.setValue(SlimeProperties.SHOULD_LIMIT_SAVE, limited);

        if (limited) {
            double[] bounds = parseNumbers(saveBounds);

            if (bounds == null || bounds.length != 4 || bounds[0] > bounds[2] || bounds[1] > bounds[3]) {
                throw new IllegalArgumentException(Messages.get("reason.invalid-bounds", "value", saveBounds));
            }

            properties.setValue(SlimeProperties.SAVE_MIN_X, (int) bounds[0]);
            properties.setValue(SlimeProperties.SAVE_MIN_Z, (int) bounds[1]);
            properties.setValue(SlimeProperties.SAVE_MAX_X, (int) bounds[2]);
            properties.setValue(SlimeProperties.SAVE_MAX_Z, (int) bounds[3]);
        }

        set(properties, SlimeProperties.GAME_RULES, gameRules, "reason.invalid-game-rules");
        return properties;
    }

    private static <T> void set(SlimePropertyMap properties, SlimeProperty<T> property, T value, String message) {
        try {
            properties.setValue(property, value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(Messages.get(message, "value", value));
        }
    }

    /**
     * Parses numbers separated by commas.
     *
     * @return the numbers, or null if one of them isn't valid.
     */
    private static double[] parseNumbers(String text) {
        try {
            double[] numbers = Arrays.stream(text.trim().split("\\s*,\\s*")).mapToDouble(Double::parseDouble).toArray();
            return Arrays.stream(numbers).allMatch(Double::isFinite) ? numbers : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * Returns the value of one of the {@link #SETTINGS}.
     */
    public String getSetting(String setting) {
        switch (setting) {
            case "difficulty":
                return difficulty;
            case "allowMonsters":
                return String.valueOf(allowMonsters);
            case "allowAnimals":
                return String.valueOf(allowAnimals);
            case "pvp":
                return String.valueOf(pvp);
            case "dragonBattle":
                return String.valueOf(dragonBattle);
            case "environment":
                return environment;
            case "worldType":
                return worldType;
            case "defaultBiome":
                return defaultBiome;
            case "saveBounds":
                return saveBounds;
            case "loadOnStartup":
                return String.valueOf(loadOnStartup);
            case "readOnly":
                return String.valueOf(readOnly);
            default:
                throw new IllegalArgumentException("unknown setting '" + setting + "'");
        }
    }

    /**
     * Changes one of the {@link #SETTINGS}. This object must not be used anymore if that fails.
     *
     * @throws IllegalArgumentException if the value is not valid.
     */
    public void setSetting(String setting, String value) {
        switch (setting) {
            case "difficulty":
                difficulty = value.toLowerCase(Locale.ROOT);
                break;
            case "allowMonsters":
                allowMonsters = parseBoolean(value);
                break;
            case "allowAnimals":
                allowAnimals = parseBoolean(value);
                break;
            case "pvp":
                pvp = parseBoolean(value);
                break;
            case "dragonBattle":
                dragonBattle = parseBoolean(value);
                break;
            case "environment":
                environment = value.toLowerCase(Locale.ROOT);
                break;
            case "worldType":
                worldType = value.toLowerCase(Locale.ROOT);
                break;
            case "defaultBiome":
                defaultBiome = value;
                break;
            case "saveBounds":
                saveBounds = value;
                break;
            case "loadOnStartup":
                loadOnStartup = parseBoolean(value);
                break;
            case "readOnly":
                readOnly = parseBoolean(value);
                break;
            default:
                throw new IllegalArgumentException("unknown setting '" + setting + "'");
        }

        toPropertyMap(); // Throws an exception if the new value isn't valid
    }

    private static boolean parseBoolean(String value) {
        if (!BOOLEANS.contains(value.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException(Messages.get("reason.invalid-boolean", "value", value));
        }

        return Boolean.parseBoolean(value);
    }

    /**
     * Returns the values to suggest for one of the {@link #SETTINGS}, except for the biome.
     */
    public static List<String> getSuggestions(String setting) {
        switch (setting) {
            case "difficulty":
                return Arrays.asList("peaceful", "easy", "normal", "hard");
            case "environment":
                return Arrays.asList("normal", "nether", "the_end");
            case "worldType":
                return Arrays.asList("default", "flat", "large_biomes", "amplified");
            case "saveBounds":
                return Arrays.asList(NO_BOUNDS, "-8,-8,7,7");
            default:
                return BOOLEANS;
        }
    }

    /** The game rules that are set every time the world is loaded. Can be modified. */
    public Map<String, String> getGameRules() {
        return gameRules;
    }

    public String getDataSource() {
        return dataSource;
    }

    public void setDataSource(String dataSource) {
        this.dataSource = dataSource;
    }

    public void setSpawn(double x, double y, double z, float yaw) {
        spawn = x + ", " + y + ", " + z + (yaw == 0 ? "" : ", " + yaw);
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    public void setDefaultBiome(String defaultBiome) {
        this.defaultBiome = defaultBiome;
    }

    public boolean isLoadOnStartup() {
        return loadOnStartup;
    }

    public void setLoadOnStartup(boolean loadOnStartup) {
        this.loadOnStartup = loadOnStartup;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }
}
