package com.grinderwolf.swm.plugin.server;

import com.grinderwolf.swm.api.world.SlimeWorld;
import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import org.bukkit.Location;
import org.bukkit.World;

import java.lang.reflect.Method;

/**
 * Sets the spawn point of worlds, including the direction players face in versions that support it.
 */
public final class SpawnPoints {

    private static final Method SET_WITH_YAW;

    static {
        Method method = null;

        try {
            method = World.class.getMethod("setSpawnLocation", int.class, int.class, int.class, float.class);
        } catch (NoSuchMethodException ignored) { // Before 1.16
        }

        SET_WITH_YAW = method;
    }

    private SpawnPoints() {
    }

    /**
     * Changes the spawn point of a world to the one inside its properties.
     */
    public static void apply(World world, SlimePropertyMap properties) {
        int x = properties.getValue(SlimeProperties.SPAWN_X);
        int y = properties.getValue(SlimeProperties.SPAWN_Y);
        int z = properties.getValue(SlimeProperties.SPAWN_Z);

        if (SET_WITH_YAW != null) {
            try {
                SET_WITH_YAW.invoke(world, x, y, z, properties.getValue(SlimeProperties.SPAWN_YAW));
                return;
            } catch (ReflectiveOperationException ignored) { // Better than not having a spawn point at all
            }
        }

        world.setSpawnLocation(x, y, z);
    }

    /**
     * Returns where to teleport players who go to a world.
     *
     * @param slimeWorld the slime world, or null if it's a traditional one.
     */
    public static Location get(World world, SlimeWorld slimeWorld) {
        Location location = world.getSpawnLocation().add(0.5, 0, 0.5);

        if (slimeWorld != null) {
            location.setYaw(slimeWorld.getPropertyMap().getValue(SlimeProperties.SPAWN_YAW));
        }

        return location;
    }
}
