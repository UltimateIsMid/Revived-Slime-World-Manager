package com.grinderwolf.swm.plugin.format;

import com.grinderwolf.swm.api.exceptions.CorruptedWorldException;
import com.grinderwolf.swm.api.exceptions.NewerFormatException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;

import java.lang.ref.SoftReference;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lets everything that reads the same stored world share a single copy of it, which is what happens when a template
 * is loaded over and over again. The stored data is still fetched each time, so changes made by other servers are
 * noticed. The garbage collector is free to throw the copies away when memory gets low.
 */
public final class SnapshotCache {

    private static final class Entry {

        private byte[] digest;
        private SoftReference<WorldSnapshot> snapshot = new SoftReference<>(null);
    }

    private final Map<List<Object>, Entry> entries = new ConcurrentHashMap<>();

    public WorldSnapshot decode(SlimeLoader loader, String worldName, byte[] data) throws CorruptedWorldException, NewerFormatException {
        byte[] digest;

        try {
            digest = MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex); // Every Java implementation has to support it
        }

        List<Object> key = Arrays.asList(loader, worldName);
        Entry entry = entries.computeIfAbsent(key, k -> new Entry());
        WorldSnapshot snapshot;

        synchronized (entry) { // If a world is requested many times at once, all but the first one wait for it
            snapshot = entry.snapshot.get();

            if (snapshot == null || !Arrays.equals(entry.digest, digest)) {
                snapshot = SnapshotCodec.decode(worldName, data);
                entry.digest = digest;
                entry.snapshot = new SoftReference<>(snapshot);
            }
        }

        entries.values().removeIf(other -> other != entry && other.snapshot.get() == null && other.digest != null);
        return snapshot;
    }
}
