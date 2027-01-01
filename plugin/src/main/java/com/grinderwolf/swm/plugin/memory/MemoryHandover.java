package com.grinderwolf.swm.plugin.memory;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

/**
 * Passes the storages of loaded worlds on to the next instance of the plugin, if only the plugin is reloaded. The server
 * keeps using the objects of the previous one, whose classes are different ones for the next, even if they're equal. So
 * they can only talk to each other through classes of Java itself.
 */
public final class MemoryHandover {

    /** The next instance can only find something that belongs to the whole JVM. */
    private static final String KEY = "com.grinderwolf.swm.memory";

    private MemoryHandover() {
    }

    /**
     * Offers a storage to the next instance. Must be called before the plugin is disabled.
     */
    @SuppressWarnings("unchecked")
    public static void offer(Object handle, MemoryStorage storage) {
        loadClasses();
        Map<Object, Map<String, Object>> offers = (Map<Object, Map<String, Object>>) System.getProperties()
                .computeIfAbsent(KEY, key -> Collections.synchronizedMap(new IdentityHashMap<>()));

        if (storage instanceof Received) { // No need to go through this instance, too
            offers.put(handle, ((Received) storage).functions);
            return;
        }

        Map<String, Object> functions = new HashMap<>();
        functions.put("verify", (Callable<Object>) () -> {
            storage.verify();
            return null;
        });
        functions.put("version", (Supplier<Long>) storage::getVersion);
        functions.put("files", (Supplier<Map<String, Map<String, byte[]>>>) storage::getFiles);
        functions.put("chunks", (Supplier<SortedMap<Long, byte[]>>) storage::getChunks);
        functions.put("compressed", (Consumer<Boolean>) storage::setCompressed);
        offers.put(handle, functions);
    }

    /**
     * Returns the storage of a world that the previous instance has offered, or null if there's none.
     */
    public static MemoryStorage take(Object handle) {
        Object offers = System.getProperties().get(KEY);
        Object functions = offers instanceof Map ? ((Map<?, ?>) offers).remove(handle) : null;
        return functions instanceof Map ? new Received((Map<?, ?>) functions) : null;
    }

    /**
     * Forgets everything that nobody has taken.
     */
    public static void clear() {
        System.getProperties().remove(KEY);
    }

    /**
     * Servers close the jar of a disabled plugin, and can't load any more classes from it. But they go
     * on using this package, so everything in here that wasn't needed until now has to be there, too.
     */
    private static void loadClasses() {
        String folder = MemoryHandover.class.getPackage().getName().replace('.', '/') + "/";

        try (JarFile jar = new JarFile(new File(MemoryHandover.class.getProtectionDomain().getCodeSource().getLocation().toURI()))) {
            List<String> names = jar.stream().map(JarEntry::getName).filter(name -> name.startsWith(folder) && name.endsWith(".class"))
                    .collect(Collectors.toList());

            for (String name : names) {
                Class.forName(name.substring(0, name.length() - ".class".length()).replace('/', '.'), true, MemoryHandover.class.getClassLoader());
            }
        } catch (Exception | LinkageError ignored) { // Most of them have been used already
        }
    }

    private static final class Received implements MemoryStorage {

        private final Map<String, Object> functions = new HashMap<>();

        private Received(Map<?, ?> functions) {
            functions.forEach((name, function) -> this.functions.put((String) name, function));
        }

        @SuppressWarnings("unchecked")
        private <T> T get(String name) {
            return ((Supplier<T>) functions.get(name)).get();
        }

        @Override
        public void verify() throws IOException {
            try {
                ((Callable<?>) functions.get("verify")).call();
            } catch (IOException | RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new IOException(ex);
            }
        }

        @Override
        public long getVersion() {
            return this.<Long>get("version");
        }

        @Override
        public Map<String, Map<String, byte[]>> getFiles() {
            return get("files");
        }

        @Override
        public SortedMap<Long, byte[]> getChunks() {
            return get("chunks");
        }

        @Override
        @SuppressWarnings("unchecked")
        public void setCompressed(boolean compressed) {
            ((Consumer<Boolean>) functions.get("compressed")).accept(compressed);
        }
    }
}
