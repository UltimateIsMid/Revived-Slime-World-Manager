package com.grinderwolf.swm.plugin.memory;

import com.grinderwolf.swm.plugin.format.WorldSnapshot;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * For servers that open region files through a {@link Path}. The storages of a world remember the folder they use, and
 * open files once they need them. So before that happens, the folder is replaced with one of a {@link MemoryFileSystem}.
 */
public final class PathStorage implements MemoryStorage {

    private static final int MAX_DEPTH = 5;
    /** How to get from the world to its storages, by the class of the world. */
    private static final Map<Class<?>, List<Field[]>> ROUTES = new ConcurrentHashMap<>();

    private final MemoryFileSystem fileSystem = new MemoryFileSystem();
    private final Path dimension;
    private final File dimensionFolder;
    private final List<Object> regionStorages = new ArrayList<>();
    /** The compression of each open region file, while it's turned off. */
    private final Map<Object, Object> compressions = new IdentityHashMap<>();

    private static final class Target {

        private final Object storage;
        private final Field field;
        private final Path folder;
        private final boolean region;

        private Target(Object storage, Field field, Path folder, boolean region) {
            this.storage = storage;
            this.field = field;
            this.folder = folder;
            this.region = region;
        }
    }

    /**
     * Must be called before the server reads any chunks of the world.
     *
     * @param files the region files, by the name of the folder and then the name of the file.
     */
    public PathStorage(Object handle, File root, File dimensionFolder, Map<String, Map<String, byte[]>> files)
            throws UnsupportedServerException, IOException {
        Path rootPath = root.getAbsoluteFile().toPath().normalize();
        Path dimensionPath = dimensionFolder.getAbsoluteFile().toPath().normalize();
        dimension = toMemory(rootPath, dimensionPath);
        this.dimensionFolder = dimensionFolder;

        try {
            List<Target> targets = findTargets(handle, rootPath);
            Set<Path> regions = new HashSet<>();

            for (Target target : targets) {
                if (target.region) {
                    regions.add(target.folder);
                    requireUnused(target.storage);
                    regionStorages.add(target.storage);
                }
            }

            for (String folder : WorldSnapshot.FOLDERS) {
                boolean needed = folder.equals(WorldSnapshot.REGION) || files.get(folder) != null && !files.get(folder).isEmpty();

                if (needed && !regions.contains(dimensionPath.resolve(folder))) {
                    throw new UnsupportedServerException("Could not find out where the server keeps the folder " + folder);
                }
            }

            for (Map.Entry<String, Map<String, byte[]>> folder : files.entrySet()) {
                for (Map.Entry<String, byte[]> file : folder.getValue().entrySet()) {
                    fileSystem.add(dimension.resolve(folder.getKey()).resolve(file.getKey()), file.getValue());
                }
            }

            for (Target target : targets) {
                copyExisting(rootPath, target.folder);
            }

            for (Target target : targets) {
                target.field.set(target.storage, toMemory(rootPath, target.folder));
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            throw new UnsupportedServerException(ex);
        }
    }

    private Path toMemory(Path root, Path path) {
        Path result = fileSystem.getRoot();

        for (Path name : root.relativize(path)) {
            result = result.resolve(name.toString());
        }

        return result;
    }

    /**
     * Takes over what the server has already written while creating the world.
     */
    private void copyExisting(Path root, Path folder) throws IOException {
        Files.createDirectories(toMemory(root, folder));

        if (Files.isDirectory(folder)) {
            List<Path> existing;

            try (Stream<Path> paths = Files.walk(folder)) {
                existing = paths.filter(Files::isRegularFile).collect(Collectors.toList());
            }

            for (Path file : existing) {
                fileSystem.add(toMemory(root, file), Files.readAllBytes(file));
            }
        }
    }

    /**
     * Files that are already open would still be written to, and folders could be remembered as empty.
     */
    private static void requireUnused(Object storage) throws IllegalAccessException, UnsupportedServerException {
        for (Class<?> type = storage.getClass(); type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }

                if (Map.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);

                    if (!((Map<?, ?>) field.get(storage)).isEmpty()) {
                        throw new UnsupportedServerException("The server has already opened region files");
                    }
                } else if (Collection.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    ((Collection<?>) field.get(storage)).clear();
                }
            }
        }
    }

    private static List<Target> findTargets(Object handle, Path root) throws IllegalAccessException {
        List<Field[]> routes = ROUTES.get(handle.getClass());

        if (routes == null) {
            routes = findRoutes(handle, root);

            if (!routes.isEmpty()) {
                ROUTES.put(handle.getClass(), routes);
            }
        }

        Map<Object, Target> targets = new IdentityHashMap<>();

        for (Field[] route : routes) {
            Object current = handle;

            for (Field field : route) {
                current = current == null ? null : field.get(current);
            }

            if (current != null && !targets.containsKey(current)) {
                Target target = createTarget(current, root);

                if (target != null) {
                    targets.put(current, target);
                }
            }
        }

        return new ArrayList<>(targets.values());
    }

    private static List<Field[]> findRoutes(Object handle, Path root) throws IllegalAccessException {
        List<Field[]> routes = new ArrayList<>();
        Map<Object, Field[]> seen = new IdentityHashMap<>();
        Deque<Object> queue = new ArrayDeque<>();
        seen.put(handle, new Field[0]);
        queue.add(handle);

        while (!queue.isEmpty()) {
            Object current = queue.remove();
            Field[] route = seen.get(current);

            if (createTarget(current, root) != null) {
                routes.add(route);
                continue;
            }

            if (route.length == MAX_DEPTH) {
                continue;
            }

            for (Class<?> type = current.getClass(); type != null && isServerClass(type); type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                        continue;
                    }

                    field.setAccessible(true);
                    Object value = field.get(current);

                    if (value != null && !seen.containsKey(value) && isServerClass(value.getClass()) && !leadsElsewhere(value.getClass())) {
                        Field[] next = Arrays.copyOf(route, route.length + 1);
                        next[route.length] = field;
                        seen.put(value, next);
                        queue.add(value);
                    }
                }
            }
        }

        return routes;
    }

    private static boolean isServerClass(Class<?> type) {
        String name = type.getName();
        return (name.startsWith("net.minecraft.") || name.startsWith("ca.spottedleaf.moonrise.") || name.startsWith("io.papermc.paper.chunk."))
                && !type.isEnum();
    }

    /**
     * Returns whether a class belongs to the whole server, and would only lead to other worlds.
     */
    private static boolean leadsElsewhere(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getSimpleName().equals("MinecraftServer")) {
                return true;
            }
        }

        return type.getName().startsWith("net.minecraft.core.");
    }

    private static Target createTarget(Object storage, Path root) throws IllegalAccessException {
        for (Class<?> type = storage.getClass(); type != null; type = type.getSuperclass()) {
            String name = type.getSimpleName();
            boolean region = name.equals("RegionFileStorage") || name.equals("RegionFileCache");

            if (!region && !name.equals("SavedDataStorage") && !name.equals("DimensionDataStorage") && !name.equals("WorldPersistentData")) {
                continue;
            }

            for (Field field : type.getDeclaredFields()) {
                if (field.getType() == Path.class && !Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    Path folder = (Path) field.get(storage);

                    // Everything outside of it is shared with other worlds
                    if (folder != null && folder.getFileSystem() == root.getFileSystem()) {
                        folder = folder.toAbsolutePath().normalize();

                        if (folder.startsWith(root)) {
                            return new Target(storage, field, folder, region);
                        }
                    }
                }
            }
        }

        return null;
    }

    @Override
    public void verify() throws IOException {
        if (fileSystem.getFailure() != null) {
            throw new IOException("The server can't keep this world in memory", fileSystem.getFailure());
        }

        for (String folder : WorldSnapshot.FOLDERS) {
            String[] files = new File(dimensionFolder, folder).list();

            if (files != null && files.length > 0) {
                throw new IOException("The server has written chunks to " + new File(dimensionFolder, folder) + " instead of keeping them in memory");
            }
        }
    }

    @Override
    public void setCompressed(boolean compressed) {
        try {
            if (compressed) {
                for (Map.Entry<Object, Object> entry : compressions.entrySet()) {
                    Field field = findCompression(entry.getKey().getClass());

                    if (field != null) {
                        field.set(entry.getKey(), entry.getValue());
                    }
                }

                compressions.clear();
                return;
            }

            for (Object storage : regionStorages) {
                synchronized (storage) { // Region files are opened by other threads
                    for (Object file : getOpenFiles(storage)) {
                        Field field = findCompression(file.getClass());
                        Object none = field == null ? null : findUncompressed(field.getType());

                        if (none != null && field.get(file) != none) {
                            compressions.put(file, field.get(file));
                            field.set(file, none);
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { // Only makes it slower
        }
    }

    private static List<Object> getOpenFiles(Object storage) throws IllegalAccessException {
        List<Object> files = new ArrayList<>();

        for (Class<?> type = storage.getClass(); type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && Map.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);

                    for (Object value : ((Map<?, ?>) field.get(storage)).values()) {
                        Object file = value instanceof Optional ? ((Optional<?>) value).orElse(null) : value;

                        if (file != null && file.getClass().getSimpleName().equals("RegionFile")) {
                            files.add(file);
                        }
                    }
                }
            }
        }

        return files;
    }

    /**
     * Finds the field with the compression, which is the only one whose class can look itself up by a number.
     */
    private static Field findCompression(Class<?> regionFile) {
        for (Field field : regionFile.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && findLookup(field.getType()) != null) {
                field.setAccessible(true);
                return field;
            }
        }

        return null;
    }

    private static Method findLookup(Class<?> type) {
        if (!isServerClass(type)) {
            return null;
        }

        for (Method method : type.getDeclaredMethods()) {
            if (Modifier.isStatic(method.getModifiers()) && method.getReturnType() == type
                    && Arrays.equals(method.getParameterTypes(), new Class<?>[]{int.class})) {
                method.setAccessible(true);
                return method;
            }
        }

        return null;
    }

    private static Object findUncompressed(Class<?> type) throws ReflectiveOperationException {
        return findLookup(type).invoke(null, 3);
    }

    @Override
    public long getVersion() {
        return fileSystem.getVersion();
    }

    @Override
    public Map<String, Map<String, byte[]>> getFiles() {
        Map<String, Map<String, byte[]>> result = new LinkedHashMap<>();

        for (String folder : WorldSnapshot.FOLDERS) {
            Map<String, byte[]> files = fileSystem.getFiles(dimension.resolve(folder));
            files.values().removeIf(content -> content.length == 0);
            result.put(folder, files.isEmpty() ? Collections.emptyMap() : files);
        }

        return result;
    }

    @Override
    public SortedMap<Long, byte[]> getChunks() {
        return null;
    }
}
