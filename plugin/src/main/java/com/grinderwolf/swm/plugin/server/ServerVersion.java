package com.grinderwolf.swm.plugin.server;

import org.bukkit.Bukkit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds out the data version of the running server.
 */
public final class ServerVersion {

    /** Data versions of the last releases before the API was able to tell. */
    private static final int V1_12 = 1343, V1_11 = 922, V1_10 = 512, V1_9 = 184, V1_8 = 0;

    public static final int V1_13 = 1519, V1_15 = 2225, V1_18 = 2860;

    private ServerVersion() {
    }

    @SuppressWarnings("deprecation")
    public static int getDataVersion() {
        Object unsafe = Bukkit.getUnsafe();

        try {
            return (int) unsafe.getClass().getMethod("getDataVersion").invoke(unsafe);
        } catch (ReflectiveOperationException ex) {
            return fromBukkitVersion(Bukkit.getBukkitVersion());
        }
    }

    static int fromBukkitVersion(String version) {
        Matcher matcher = Pattern.compile("^1\\.(\\d+)").matcher(version);

        if (!matcher.find()) {
            throw new IllegalStateException("Unknown server version " + version);
        }

        switch (Integer.parseInt(matcher.group(1))) {
            case 8:
                return V1_8;
            case 9:
                return V1_9;
            case 10:
                return V1_10;
            case 11:
                return V1_11;
            case 12:
                return V1_12;
            default:
                throw new IllegalStateException("Unsupported server version " + version);
        }
    }
}
