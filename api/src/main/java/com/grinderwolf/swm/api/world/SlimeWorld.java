package com.grinderwolf.swm.api.world;

import com.grinderwolf.swm.api.exceptions.WorldAlreadyExistsException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;

import java.io.IOException;

/**
 * In-memory representation of a slime world.
 */
public interface SlimeWorld {

    /**
     * Returns the name of the world.
     */
    String getName();

    /**
     * Returns the {@link SlimeLoader} used to load and store the world,
     * or <code>null</code> if this is a temporary world that is never stored.
     */
    SlimeLoader getLoader();

    /**
     * Returns the property map. Changes made before the world is generated are applied to it.
     */
    SlimePropertyMap getPropertyMap();

    /**
     * Returns whether read-only is enabled. Changes made to a read-only world are never stored.
     */
    boolean isReadOnly();

    /**
     * Returns whether this server holds the lock of the world. Worlds that
     * are not read-only must be locked before they can be generated.
     */
    boolean isLocked();

    /**
     * Returns the Minecraft data version the world was last stored with, or 0 for 1.8 worlds.
     */
    int getDataVersion();

    /**
     * Returns the amount of stored chunks, as of the last time the world was loaded or saved.
     */
    int getChunkCount();

    /**
     * Returns a temporary, read-only clone of the world with the given name. It will never be stored.
     *
     * @param worldName The name of the cloned world.
     */
    SlimeWorld clone(String worldName);

    /**
     * Returns a clone of the world with the given name. The world will be automatically
     * stored inside the provided data source and locked.
     *
     * @param worldName The name of the cloned world.
     * @param loader The {@link SlimeLoader} used to store the world, or <code>null</code> for a temporary world.
     */
    SlimeWorld clone(String worldName, SlimeLoader loader) throws WorldAlreadyExistsException, IOException;

    /**
     * Returns a clone of the world with the given name. The world will be automatically
     * stored inside the provided data source.
     *
     * @param worldName The name of the cloned world.
     * @param loader The {@link SlimeLoader} used to store the world, or <code>null</code> for a temporary world.
     * @param lock whether or not the world should be locked.
     */
    SlimeWorld clone(String worldName, SlimeLoader loader, boolean lock) throws WorldAlreadyExistsException, IOException;
}
