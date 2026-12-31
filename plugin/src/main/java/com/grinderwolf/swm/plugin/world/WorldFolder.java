package com.grinderwolf.swm.plugin.world;

import com.grinderwolf.swm.plugin.config.Messages;
import com.grinderwolf.swm.plugin.format.ChunkInspector;
import com.grinderwolf.swm.plugin.format.RegionFolder;
import com.grinderwolf.swm.plugin.format.RegionIndex;
import com.grinderwolf.swm.plugin.format.WorldSnapshot;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Properties;
import java.util.List;
import java.util.SortedMap;
import java.util.UUID;
import java.util.function.LongPredicate;

/**
 * The temporary folder a world lives in while it's loaded. A marker file tells it apart
 * from folders that belong to someone else, which are never touched.
 */
public final class WorldFolder {

    static final String STORED = "stored", READ_ONLY = "readOnly";

    private static final String MARKER = "rswm.properties";
    /** An empty file inside every folder that only exists because the names of worlds inside of it contain slashes. */
    private static final String PARENT_MARKER = "rswm.folder";

    /** Guards the folders between the world container and the worlds, which can be shared by several worlds. */
    private static final Object PARENTS = new Object();

    private final File container;
    private final File root;
    private final File dimension;

    /**
     * @param container the folder that contains all worlds.
     */
    public WorldFolder(File container, File root, File dimension) {
        this.container = container;
        this.root = root;
        this.dimension = dimension;
    }

    public File getRoot() {
        return root;
    }

    public File getDimension() {
        return dimension;
    }

    static ConflictException conflict(File folder) {
        return new ConflictException("reason.folder-exists", folder.getName());
    }

    /** Something is in the way of the temporary folder, and the user has to do something about it. */
    public static final class ConflictException extends IOException {

        private ConflictException(String message, String folder) {
            super(Messages.get(message, "folder", folder));
        }
    }

    /**
     * Returns whether a folder was only created for the worlds inside of it.
     */
    static boolean isParent(File folder) {
        return new File(folder, PARENT_MARKER).isFile();
    }

    /**
     * Creates the folder of the world, and the ones it's in.
     */
    private void createRoot() throws IOException {
        List<File> parents = new ArrayList<>();

        for (File parent = root.getParentFile(); parent != null && !parent.equals(container); parent = parent.getParentFile()) {
            parents.add(0, parent);
        }

        synchronized (PARENTS) {
            for (File parent : parents) {
                if (isParent(parent)) {
                    continue;
                }

                if (isManaged(parent)) {
                    throw new ConflictException("reason.inside-world", parent.getName());
                }

                String[] content = parent.list();

                if (content != null && content.length > 0) {
                    throw conflict(parent);
                }

                Files.createDirectories(parent.toPath());
                Files.createFile(new File(parent, PARENT_MARKER).toPath());
            }

            Files.createDirectories(root.toPath());
        }
    }

    /**
     * Deletes the folders a world was in, unless there's something else inside.
     */
    static void deleteParents(File container, File root) throws IOException {
        synchronized (PARENTS) {
            for (File parent = root.getParentFile(); parent != null && !parent.equals(container); parent = parent.getParentFile()) {
                String[] content = parent.list();

                if (content == null || content.length != 1 || !content[0].equals(PARENT_MARKER)) {
                    return;
                }

                Files.delete(new File(parent, PARENT_MARKER).toPath());
                Files.delete(parent.toPath());
            }
        }
    }

    static boolean isManaged(File root) {
        return new File(root, MARKER).isFile();
    }

    static Properties readMarker(File root) throws IOException {
        Properties properties = new Properties();

        try (InputStream in = new FileInputStream(new File(root, MARKER))) {
            properties.load(in);
        }

        return properties;
    }

    void writeMarker(Properties properties) throws IOException {
        Path temporary = new File(root, MARKER + ".tmp").toPath();

        try (OutputStream out = Files.newOutputStream(temporary)) {
            properties.store(out, "Temporary folder of a slime world. It's deleted once the world is unloaded, so don't store anything here!");
        }

        Files.move(temporary, new File(root, MARKER).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Marks a folder as not containing anything that would be lost by deleting it.
     */
    static void markStored(File root) throws IOException {
        if (isManaged(root)) {
            Properties marker = readMarker(root);
            marker.setProperty(STORED, "true");
            new WorldFolder(root.getParentFile(), root, root).writeMarker(marker);
        }
    }

    /**
     * Creates the folder and fills it with the chunks of a world.
     */
    void create(Map<String, Map<String, byte[]>> files, Properties marker, UUID worldId) throws IOException {
        if (root.exists()) {
            if (isParent(root)) {
                throw new ConflictException("reason.worlds-inside", root.getName());
            }

            if (!isManaged(root)) {
                throw conflict(root);
            }

            Properties previous = readMarker(root);

            if (!Boolean.parseBoolean(previous.getProperty(READ_ONLY)) && !Boolean.parseBoolean(previous.getProperty(STORED))) {
                throw new ConflictException("reason.folder-not-stored", root.getPath());
            }

            delete(root);
        }

        createRoot();
        writeMarker(marker);

        for (Map.Entry<String, Map<String, byte[]>> folder : files.entrySet()) {
            if (!folder.getValue().isEmpty()) {
                RegionFolder.write(new File(dimension, folder.getKey()), folder.getValue());
            }
        }

        if (worldId != null) {
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(new File(root, "uid.dat").toPath()))) {
                out.writeLong(worldId.getMostSignificantBits());
                out.writeLong(worldId.getLeastSignificantBits());
            }
        }
    }

    /**
     * Reads the region files of the world without parsing them yet.
     */
    Capture capture() throws IOException {
        return new Capture(dimension);
    }

    /**
     * Reads which chunks the region files contain and when they were written.
     */
    RegionIndex index() throws IOException {
        return RegionIndex.read(dimension);
    }

    static void delete(File folder) throws IOException {
        if (!folder.exists()) {
            return;
        }

        Files.walkFileTree(folder.toPath(), new SimpleFileVisitor<Path>() {
            private Path marker;

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (file.getFileName().toString().equals(MARKER)) {
                    marker = file; // Goes last, so the folder is still recognised if this fails halfway
                } else {
                    Files.delete(file);
                }

                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException ex) throws IOException {
                if (ex != null) {
                    throw ex;
                }

                if (marker != null && marker.getParent().equals(directory)) {
                    Files.delete(marker);
                }

                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * An in-memory copy of the region files of a world.
     */
    public static final class Capture {

        private final Map<String, Map<String, byte[]>> folders;

        Capture(Map<String, Map<String, byte[]>> folders) {
            this.folders = folders;
        }

        public Capture(File dimension) throws IOException {
            folders = new HashMap<>();

            for (String folder : WorldSnapshot.FOLDERS) {
                folders.put(folder, RegionFolder.capture(new File(dimension, folder)));
            }
        }

        RegionIndex index() {
            return RegionIndex.of(folders);
        }

        /**
         * Parses the chunks and removes the ones that aren't worth storing.
         *
         * @param dataVersion the version of the world, or -1 to use the most recent one of its chunks.
         */
        public WorldSnapshot parse(int dataVersion, Map<String, Object> extra, boolean pruneEmptyChunks) throws IOException {
            return parse(dataVersion, extra, pruneEmptyChunks, null);
        }

        /**
         * @param bounds decides which chunks to keep, by their key, or null to keep all of them.
         */
        WorldSnapshot parse(int dataVersion, Map<String, Object> extra, boolean pruneEmptyChunks, LongPredicate bounds) throws IOException {
            Map<String, SortedMap<Long, byte[]>> parsed = new HashMap<>();
            int newest = 0;

            for (String folder : WorldSnapshot.FOLDERS) {
                // Points of interest are rebuilt by the server, so they're not worth failing for
                SortedMap<Long, byte[]> chunks = RegionFolder.parse(folders.get(folder), folder.equals(WorldSnapshot.POI));

                if (bounds != null) {
                    chunks.keySet().removeIf(key -> !bounds.test(key));
                }

                Iterator<byte[]> iterator = chunks.values().iterator();

                while (iterator.hasNext()) {
                    byte[] chunk = iterator.next();

                    if (dataVersion < 0) {
                        newest = Math.max(newest, ChunkInspector.getDataVersion(chunk));
                    }

                    if (pruneEmptyChunks && ChunkInspector.isEmpty(folder, chunk)) {
                        iterator.remove();
                    }
                }

                parsed.put(folder, chunks);
            }

            WorldSnapshot snapshot = new WorldSnapshot(dataVersion < 0 ? newest : dataVersion, extra);

            for (String folder : WorldSnapshot.FOLDERS) {
                snapshot.getChunks(folder).putAll(parsed.get(folder));
            }

            return snapshot;
        }
    }
}
