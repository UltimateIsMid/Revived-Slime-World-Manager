package com.grinderwolf.swm.api.world;

import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;

import java.util.Objects;

/**
 * What worlds.yml contains about a world. Changes only take effect after passing
 * this object to {@link WorldConfigs#set(String, WorldConfig)}.
 */
public final class WorldConfig {

    private String dataSource;
    private boolean readOnly;
    private boolean loadOnStartup = true;
    private SlimePropertyMap properties;

    public WorldConfig(String dataSource) {
        this(dataSource, new SlimePropertyMap());
    }

    public WorldConfig(String dataSource, SlimePropertyMap properties) {
        setDataSource(dataSource);
        setProperties(properties);
    }

    /**
     * Returns the name of the data source the world is stored in.
     */
    public String getDataSource() {
        return dataSource;
    }

    public void setDataSource(String dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "Data source cannot be null");
    }

    /**
     * Returns whether changes to the world are lost once it is unloaded.
     */
    public boolean isReadOnly() {
        return readOnly;
    }

    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    /**
     * Returns whether the world is loaded when the server starts.
     */
    public boolean isLoadOnStartup() {
        return loadOnStartup;
    }

    public void setLoadOnStartup(boolean loadOnStartup) {
        this.loadOnStartup = loadOnStartup;
    }

    /**
     * Returns everything else, such as the spawn point and the difficulty.
     */
    public SlimePropertyMap getProperties() {
        return properties;
    }

    public void setProperties(SlimePropertyMap properties) {
        this.properties = Objects.requireNonNull(properties, "Properties cannot be null");
    }
}
