package com.grinderwolf.swm.plugin.world;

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
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Properties;
import java.util.SortedMap;
import java.util.UUID;

/**
 * The temporary folder a world lives in while it's loaded. A marker file tells it apart
 * from folders that belong to someone else, which are never touched.
 */
public final class WorldFolder {

    static final String STORED = "stored", READ_ONLY = "readOnly";

    private static final String MARKER = "rswm.properties";

    private final File root;
    private final File dimension;

    public WorldFolder(File root, File dimension) {
        this.root = root;
        this.dimension = dimension;
    }

    public File getRoot() {
        return root;
    }

    public File getDimension() {
        return dimension;
    }

    static String describeConflict(File folder) {
        return "There already is a folder called " + folder.getName() + " that belongs to a traditional world. Rename it, move it somewhere else, or use another name";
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
            new WorldFolder(root, root).writeMarker(marker);
        }
    }

    /**
     * Creates the folder and fills it with the chunks of a world.
     */
    void create(Map<String, Map<String, byte[]>> files, Properties marker, UUID worldId) throws IOException {
        if (root.exists()) {
            if (!isManaged(root)) {
                throw new IOException(describeConflict(root));
            }

            Properties previous = readMarker(root);

            if (!Boolean.parseBoolean(previous.getProperty(READ_ONLY)) && !Boolean.parseBoolean(previous.getProperty(STORED))) {
                throw new IOException("The folder " + root.getPath() + " contains changes which have not been stored. Move it somewhere else and try again");
            }

            delete(root);
        }

        Files.createDirectories(root.toPath());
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
            Map<String, SortedMap<Long, byte[]>> parsed = new HashMap<>();
            int newest = 0;

            for (String folder : WorldSnapshot.FOLDERS) {
                // Points of interest are rebuilt by the server, so they're not worth failing for
                SortedMap<Long, byte[]> chunks = RegionFolder.parse(folders.get(folder), folder.equals(WorldSnapshot.POI));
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
