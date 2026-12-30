package com.grinderwolf.swm.plugin.config;

import org.bukkit.configuration.ConfigurationSection;

/**
 * The contents of config.yml.
 */
public final class Settings {

    private final int autoSaveInterval;
    private final boolean pruneEmptyChunks;
    private final int compressionLevel;

    public Settings(ConfigurationSection config) {
        autoSaveInterval = Math.max(0, config.getInt("autosave-interval", 5));
        pruneEmptyChunks = config.getBoolean("prune-empty-chunks", true);
        compressionLevel = Math.max(1, Math.min(19, config.getInt("compression-level", 3)));
    }

    /** In minutes, or 0 if disabled. */
    public int getAutoSaveInterval() {
        return autoSaveInterval;
    }

    public boolean isPruneEmptyChunks() {
        return pruneEmptyChunks;
    }

    public int getCompressionLevel() {
        return compressionLevel;
    }
}
