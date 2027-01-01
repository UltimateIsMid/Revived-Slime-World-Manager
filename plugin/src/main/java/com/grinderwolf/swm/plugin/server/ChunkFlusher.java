package com.grinderwolf.swm.plugin.server;

import org.bukkit.World;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Makes sure all the chunks of a world are written to disk. The Bukkit API can only save a world, which leaves
 * chunks in a queue, so this is the one place that needs server internals. They're looked up by their shape
 * and not by version, and if a fork has changed them, it falls back to waiting until the files stop changing.
 */
public final class ChunkFlusher {

    private static final String PAPER_THREAD = "com.destroystokyo.paper.io.PaperFileIOThread$Holder";

    private final Logger logger;
    private boolean warned;

    // Searching all the jars for a class that isn't there takes a while, so the results are kept
    private static volatile Optional<Class<?>> paperThread;
    private static final Map<Class<?>, Optional<Method>> FLUSHING_SAVES = new ConcurrentHashMap<>();

    public ChunkFlusher(Logger logger) {
        this.logger = logger;
    }

    /**
     * Saves a loaded world, and waits until it's completely on disk. Must be called on the main thread.
     *
     * @param dimension the folder to watch, or null if the world is in memory.
     */
    public void save(World world, File dimension) throws IOException {
        boolean autoSave = world.isAutoSave();

        try {
            Object handle = world.getClass().getMethod("getHandle").invoke(world);
            Method flushingSave = FLUSHING_SAVES.computeIfAbsent(handle.getClass(), type -> Optional.ofNullable(findFlushingSave(type))).orElse(null);

            if (flushingSave != null) { // 1.14+
                world.setAutoSave(true);
                flushingSave.invoke(handle, null, true, false);
                waitForPaper(handle);
                return;
            }

            world.save();

            if (dimension == null) { // Chunks are never queued
                return;
            }

            // 1.8 to 1.13. There's also WorldServer#flushSave(), but it never returns in PaperSpigot 1.8.8
            if (waitForFileThread(handle.getClass())) {
                return;
            }
        } catch (ReflectiveOperationException ex) {
            Throwable cause = ex instanceof InvocationTargetException ? ex.getCause() : ex;
            logger.log(Level.WARNING, "Failed to flush the chunks of world " + world.getName(), cause);
            world.save();
        } finally {
            world.setAutoSave(autoSave);
        }

        if (!warned) {
            warned = true;
            logger.warning("Unknown server internals, so saving worlds will take a bit longer than usual.");
        }

        waitUntilQuiet(dimension);
    }

    /**
     * Finds <code>ServerLevel#save(ProgressListener, boolean flush, boolean savingDisabled)</code>.
     */
    private static Method findFlushingSave(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();

                if (method.getReturnType() == void.class && parameters.length == 3 && parameters[1] == boolean.class && parameters[2] == boolean.class
                        && (parameters[0].getSimpleName().equals("ProgressListener") || parameters[0].getSimpleName().equals("IProgressUpdate"))) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }

        return null;
    }

    /**
     * Waits until everything that belongs to a world has been written, after it was unloaded by someone else.
     */
    public void finishWrites(Object handle) {
        try {
            waitForPaper(handle);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            logger.log(Level.WARNING, "Failed to wait for chunks to be written", ex);
        }
    }

    /**
     * Paper 1.14 to 1.18 has a single thread that writes the chunks and entities of all worlds. It can still be busy
     * when a world has been saved, or even unloaded.
     */
    private static void waitForPaper(Object handle) throws ReflectiveOperationException {
        Optional<Class<?>> holder = paperThread;

        if (holder == null) {
            try {
                holder = Optional.of(Class.forName(PAPER_THREAD, true, handle.getClass().getClassLoader()));
            } catch (ClassNotFoundException ex) { // Spigot, or another version
                holder = Optional.empty();
            }

            paperThread = holder;
        }

        if (!holder.isPresent()) {
            return;
        }

        Field field = holder.get().getDeclaredField("INSTANCE");
        field.setAccessible(true);
        Object thread = field.get(null);

        // The next versions still have the thread, but never start it. Waiting for it would take forever
        if (((Thread) thread).isAlive()) {
            thread.getClass().getMethod("flush").invoke(thread);
        }
    }

    private static Class<?> findServerClass(Class<?> handle, String name) {
        // World handles can be subclasses from another package
        for (Class<?> current = handle; current != null; current = current.getSuperclass()) {
            if (current.getName().startsWith("net.minecraft.")) {
                String packageName = current.getName().substring(0, current.getName().lastIndexOf('.') + 1);

                try {
                    return Class.forName(packageName + name, false, current.getClassLoader());
                } catch (ClassNotFoundException ignored) {
                }
            }
        }

        return null;
    }

    /**
     * Waits for the thread that writes chunks in 1.8 to 1.13 to be done.
     *
     * @return whether the thread was found.
     */
    private static boolean waitForFileThread(Class<?> handle) throws ReflectiveOperationException {
        Class<?> type = findServerClass(handle, "FileIOThread");

        if (type == null) {
            return false;
        }

        Object instance = null;
        Method wait = null;

        for (Method method : type.getDeclaredMethods()) {
            if (method.getParameterTypes().length > 0) {
                continue;
            }

            if (Modifier.isStatic(method.getModifiers()) && method.getReturnType() == type) {
                method.setAccessible(true);
                instance = method.invoke(null);
            } else if (method.getReturnType() == void.class && Modifier.isPublic(method.getModifiers()) && !method.getName().equals("run")) {
                wait = method;
            }
        }

        if (instance == null || wait == null) {
            return false;
        }

        wait.setAccessible(true);
        wait.invoke(instance);
        return true;
    }

    private static void waitUntilQuiet(File dimension) throws IOException {
        long deadline = System.currentTimeMillis() + 10_000L;
        int quiet = 0;
        long previous = fingerprint(dimension);

        try {
            while (quiet < 5 && System.currentTimeMillis() < deadline) {
                Thread.sleep(100L);
                long current = fingerprint(dimension);
                quiet = current == previous ? quiet + 1 : 0;
                previous = current;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(ex);
        }
    }

    private static long fingerprint(File dimension) {
        long result = 0;
        File[] folders = dimension.listFiles(File::isDirectory);

        if (folders != null) {
            for (File folder : folders) {
                File[] files = folder.listFiles();

                if (files != null) {
                    for (File file : files) {
                        result = result * 31 + file.lastModified() * 17 + file.length();
                    }
                }
            }
        }

        return result;
    }

    /**
     * Closes region files of a world that has been unloaded. Before 1.14 they're kept inside a static cache, and
     * reusing the name of the world would otherwise make the server read the files of the previous one.
     */
    public void releaseRegionFiles(Object handle, File root) {
        Class<?> cache = findServerClass(handle.getClass(), "RegionFileCache");

        if (cache == null) {
            return;
        }

        try {
            waitForFileThread(handle.getClass());

            for (Field field : cache.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) || !Map.class.isAssignableFrom(field.getType())) {
                    continue;
                }

                field.setAccessible(true);

                synchronized (cache) {
                    Iterator<? extends Map.Entry<?, ?>> iterator = ((Map<?, ?>) field.get(null)).entrySet().iterator();

                    while (iterator.hasNext()) {
                        Map.Entry<?, ?> entry = iterator.next();

                        if (entry.getKey() instanceof File
                                && ((File) entry.getKey()).getAbsoluteFile().toPath().normalize().startsWith(root.getAbsoluteFile().toPath().normalize())) {
                            iterator.remove();
                            closeFiles(entry.getValue());
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException | IOException | RuntimeException ex) {
            logger.log(Level.WARNING, "Failed to close the region files of " + root, ex);
        }
    }

    private static void closeFiles(Object regionFile) throws ReflectiveOperationException, IOException {
        for (Field field : regionFile.getClass().getDeclaredFields()) {
            if (Closeable.class.isAssignableFrom(field.getType()) && !Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                Closeable closeable = (Closeable) field.get(regionFile);

                if (closeable != null) {
                    closeable.close();
                }
            }
        }
    }
}
