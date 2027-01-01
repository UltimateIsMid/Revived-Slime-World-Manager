package com.grinderwolf.swm.plugin.config;

import org.bukkit.configuration.ConfigurationSection;

/**
 * The contents of config.yml.
 */
public final class Settings {

    private final int autoSaveInterval;
    private final boolean pruneEmptyChunks;
    private final int compressionLevel;
    private final boolean inMemory;

    public Settings(ConfigurationSection config) {
        autoSaveInterval = Math.max(0, config.getInt("autosave-interval", 5));
        pruneEmptyChunks = config.getBoolean("prune-empty-chunks", true);
        compressionLevel = Math.max(1, Math.min(19, config.getInt("compression-level", 3)));
        inMemory = config.getBoolean("in-memory-worlds", true);
    }

    /** In minutes, or 0 if disabled. */
    public int getAutoSaveInterval() {
        return autoSaveInterval;
    }

    public boolean isPruneEmptyChunks() {
        return pruneEmptyChunks;
    }

    /** Whether chunks should be kept in memory instead of a temporary folder, if the server supports it. */
    public boolean isInMemory() {
        return inMemory;
    }

    public int getCompressionLevel() {
        return compressionLevel;
    }
}
