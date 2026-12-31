package com.grinderwolf.swm.api.world;

import java.io.IOException;
import java.util.Set;

/**
 * The worlds inside worlds.yml. Must only be used on the main thread. Changes
 * are written to the file right away, but don't affect worlds which are already loaded.
 */
public interface WorldConfigs {

    /**
     * Returns the names of all worlds.
     */
    Set<String> getNames();

    /**
     * Returns the configuration of a world, or <code>null</code> if there is none.
     *
     * @throws IllegalArgumentException if the file contains a value that isn't valid.
     */
    WorldConfig get(String worldName);

    /**
     * Adds a world, or replaces its configuration. This does not create or store the world itself.
     *
     * @throws IllegalArgumentException if the name of the world isn't valid.
     */
    void set(String worldName, WorldConfig config) throws IOException;

    /**
     * Removes a world. This does not delete the world itself.
     */
    void remove(String worldName) throws IOException;
}
