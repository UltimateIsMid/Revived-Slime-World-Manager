package com.grinderwolf.swm.plugin.server;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Turns off the ender dragon. There is no API for that, so this looks for where the server keeps the dragon battle of a
 * world and removes it, just like in worlds that aren't end worlds. 1.8 doesn't have dragon battles.
 */
public final class DragonBattles {

    private DragonBattles() {
    }

    /**
     * Must be called before the world ticks for the first time.
     *
     * @param handle the server's own object for a world.
     */
    public static void disable(Object handle) throws ReflectiveOperationException {
        Object provider = clear(handle);

        if (provider != null) { // Up to 1.13, it belongs to the dimension of the world
            clear(provider);
        }
    }

    /**
     * Removes the dragon battle from an object.
     *
     * @return the dimension of the world, if the object has one.
     */
    private static Object clear(Object holder) throws ReflectiveOperationException {
        Object provider = null;

        for (Class<?> type = holder.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                String name = field.getType().getSimpleName();

                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }

                // Called EnderDragonBattle, EndDragonFight or EnderDragonFight, depending on the version
                if (name.contains("Dragon") && (name.endsWith("Battle") || name.endsWith("Fight"))) {
                    field.setAccessible(true);
                    field.set(holder, null);
                } else if (name.equals("WorldProvider")) {
                    field.setAccessible(true);
                    provider = field.get(holder);
                }
            }
        }

        return provider;
    }
}
