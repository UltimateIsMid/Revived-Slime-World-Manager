package com.grinderwolf.swm.plugin.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Set;

/**
 * The contents of worlds.yml. Must only be used on the main thread.
 */
public final class WorldsConfig {

    /** Names of worlds can contain dots and slashes, but not this. */
    private static final char SEPARATOR = '\n';
    private static final String WORLDS = "worlds" + SEPARATOR;

    private final File file;
    private final YamlConfiguration config = new YamlConfiguration();

    public WorldsConfig(File file) throws IOException, InvalidConfigurationException {
        this.file = file;
        config.options().pathSeparator(SEPARATOR);
        config.load(file);
    }

    public Set<String> getWorlds() {
        ConfigurationSection worlds = config.getConfigurationSection("worlds");
        return worlds == null ? Collections.<String>emptySet() : worlds.getKeys(false);
    }

    /**
     * Returns the configuration of a world, or <code>null</code> if there is none.
     */
    public WorldData get(String worldName) {
        ConfigurationSection section = config.getConfigurationSection(WORLDS + worldName);
        return section == null ? null : new WorldData(section);
    }

    public void set(String worldName, WorldData data) throws IOException {
        String path = WORLDS + worldName;
        ConfigurationSection section = config.getConfigurationSection(path);
        data.write(section == null ? config.createSection(path) : section);
        config.save(file);
    }

    /**
     * Changes the name of a world, but keeps everything else, even if this plugin doesn't know what it means.
     */
    public void rename(String worldName, String newName) throws IOException {
        ConfigurationSection section = config.getConfigurationSection(WORLDS + worldName);
        ConfigurationSection renamed = config.createSection(WORLDS + newName);

        for (String key : section.getKeys(true)) {
            if (!section.isConfigurationSection(key)) {
                renamed.set(key, section.get(key));
            }
        }

        remove(worldName);
    }

    public void remove(String worldName) throws IOException {
        config.set(WORLDS + worldName, null);
        config.save(file);
    }
}
