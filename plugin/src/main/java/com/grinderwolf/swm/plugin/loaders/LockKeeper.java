package com.grinderwolf.swm.plugin.loaders;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps refreshing the locks of worlds stored in a database. If a server crashes,
 * its locks are no longer refreshed, and other servers can use the worlds after a while.
 */
final class LockKeeper {

    /** Locks that have not been refreshed for this long are considered abandoned. */
    static final long MAX_LOCK_TIME = TimeUnit.MINUTES.toMillis(5);

    private static final long REFRESH_INTERVAL = TimeUnit.MINUTES.toMillis(1);

    interface Refresher {

        void refresh(String worldName) throws IOException;
    }

    private final Set<String> locked = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService executor;

    LockKeeper(String name, Logger logger, Refresher refresher) {
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "RSWM " + name + " locks");
            thread.setDaemon(true);
            return thread;
        });

        executor.scheduleWithFixedDelay(() -> {
            for (String worldName : locked) {
                try {
                    synchronized (this) {
                        if (locked.contains(worldName)) {
                            refresher.refresh(worldName);
                        }
                    }
                } catch (IOException | RuntimeException ex) {
                    logger.log(Level.SEVERE, "Failed to refresh the lock of world " + worldName, ex);
                }
            }
        }, REFRESH_INTERVAL, REFRESH_INTERVAL, TimeUnit.MILLISECONDS);
    }

    void add(String worldName) {
        locked.add(worldName);
    }

    /**
     * Once this method returns, the lock is guaranteed not to be refreshed again.
     */
    synchronized void remove(String worldName) {
        locked.remove(worldName);
    }

    boolean contains(String worldName) {
        return locked.contains(worldName);
    }

    void close() {
        executor.shutdownNow();
    }
}
