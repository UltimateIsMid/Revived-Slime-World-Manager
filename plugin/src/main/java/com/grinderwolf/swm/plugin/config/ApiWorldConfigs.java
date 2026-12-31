package com.grinderwolf.swm.plugin.config;

import com.grinderwolf.swm.api.world.WorldConfig;
import com.grinderwolf.swm.api.world.WorldConfigs;
import com.grinderwolf.swm.plugin.world.SlimeWorldImpl;
import org.bukkit.Bukkit;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Lets other plugins use worlds.yml. Always uses the current contents, even after they have been reloaded.
 */
public final class ApiWorldConfigs implements WorldConfigs {

    private final Supplier<WorldsConfig> config;

    public ApiWorldConfigs(Supplier<WorldsConfig> config) {
        this.config = config;
    }

    private WorldsConfig getConfig() {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("worlds.yml can only be used on the main thread!");
        }

        return config.get();
    }

    @Override
    public Set<String> getNames() {
        return new LinkedHashSet<>(getConfig().getWorlds());
    }

    @Override
    public WorldConfig get(String worldName) {
        WorldData data = getConfig().get(worldName);

        if (data == null) {
            return null;
        }

        WorldConfig result = new WorldConfig(data.getDataSource(), data.toPropertyMap());
        result.setReadOnly(data.isReadOnly());
        result.setLoadOnStartup(data.isLoadOnStartup());
        return result;
    }

    @Override
    public void set(String worldName, WorldConfig worldConfig) throws IOException {
        Objects.requireNonNull(worldConfig, "World config cannot be null");
        SlimeWorldImpl.checkName(worldName);
        WorldData data = new WorldData(worldConfig.getDataSource(), worldConfig.getProperties());
        data.setReadOnly(worldConfig.isReadOnly());
        data.setLoadOnStartup(worldConfig.isLoadOnStartup());
        data.toPropertyMap(); // Values that aren't valid must not end up inside the file
        getConfig().set(worldName, data);
    }

    @Override
    public void remove(String worldName) throws IOException {
        getConfig().remove(worldName);
    }
}
