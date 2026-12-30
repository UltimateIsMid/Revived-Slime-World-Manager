package com.grinderwolf.swm.plugin.config;

import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import org.bukkit.Difficulty;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.Locale;

/**
 * The configuration of a single world inside worlds.yml.
 */
public final class WorldData {

    private String dataSource = "file";
    private String spawn = "0.5, 255, 0.5";
    private String difficulty = "peaceful";
    private boolean allowMonsters = true;
    private boolean allowAnimals = true;
    private boolean pvp = true;
    private String environment = "normal";
    private String worldType = "default";
    private String defaultBiome = "minecraft:plains";
    private boolean loadOnStartup = true;
    private boolean readOnly = false;

    public WorldData() {
    }

    WorldData(ConfigurationSection section) {
        dataSource = section.getString("source", dataSource);
        spawn = section.getString("spawn", spawn);
        difficulty = section.getString("difficulty", difficulty);
        allowMonsters = section.getBoolean("allowMonsters", allowMonsters);
        allowAnimals = section.getBoolean("allowAnimals", allowAnimals);
        pvp = section.getBoolean("pvp", pvp);
        environment = section.getString("environment", environment);
        worldType = section.getString("worldType", worldType);
        defaultBiome = section.getString("defaultBiome", defaultBiome);
        loadOnStartup = section.getBoolean("loadOnStartup", loadOnStartup);
        readOnly = section.getBoolean("readOnly", readOnly);
    }

    void write(ConfigurationSection section) {
        section.set("source", dataSource);
        section.set("spawn", spawn);
        section.set("difficulty", difficulty);
        section.set("allowMonsters", allowMonsters);
        section.set("allowAnimals", allowAnimals);
        section.set("pvp", pvp);
        section.set("environment", environment);
        section.set("worldType", worldType);
        section.set("defaultBiome", defaultBiome);
        section.set("loadOnStartup", loadOnStartup);
        section.set("readOnly", readOnly);
    }

    /**
     * @throws IllegalArgumentException if a value is not valid.
     */
    @SuppressWarnings("deprecation")
    public SlimePropertyMap toPropertyMap() {
        String[] coordinates = spawn.split("\\s*,\\s*");
        int[] position = new int[3];

        try {
            for (int i = 0; i < 3; i++) {
                position[i] = (int) Math.floor(Double.parseDouble(coordinates[i].trim()));
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException ex) {
            throw new IllegalArgumentException("invalid spawn location '" + spawn + "'");
        }

        try {
            Difficulty.valueOf(difficulty.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("unknown difficulty '" + difficulty + "'");
        }

        String environmentName = environment;

        if (environment.matches("-?\\d+")) {
            World.Environment byId = World.Environment.getEnvironment(Integer.parseInt(environment));
            environmentName = byId == null ? environment : byId.name();
        }

        SlimePropertyMap properties = new SlimePropertyMap();
        properties.setValue(SlimeProperties.SPAWN_X, position[0]);
        properties.setValue(SlimeProperties.SPAWN_Y, position[1]);
        properties.setValue(SlimeProperties.SPAWN_Z, position[2]);
        properties.setValue(SlimeProperties.DIFFICULTY, difficulty);
        properties.setValue(SlimeProperties.ALLOW_MONSTERS, allowMonsters);
        properties.setValue(SlimeProperties.ALLOW_ANIMALS, allowAnimals);
        properties.setValue(SlimeProperties.PVP, pvp);
        properties.setValue(SlimeProperties.ENVIRONMENT, environmentName);
        properties.setValue(SlimeProperties.WORLD_TYPE, worldType);
        properties.setValue(SlimeProperties.DEFAULT_BIOME, defaultBiome);
        return properties;
    }

    public String getDataSource() {
        return dataSource;
    }

    public void setDataSource(String dataSource) {
        this.dataSource = dataSource;
    }

    public void setSpawn(double x, double y, double z) {
        spawn = x + ", " + y + ", " + z;
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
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
}
