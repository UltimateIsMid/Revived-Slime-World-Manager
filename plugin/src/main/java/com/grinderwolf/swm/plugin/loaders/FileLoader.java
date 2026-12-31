package com.grinderwolf.swm.plugin.loaders;

import com.grinderwolf.swm.api.exceptions.UnknownWorldException;
import com.grinderwolf.swm.api.exceptions.WorldInUseException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.FileVisitResult;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores every world in a single file. Worlds with slashes inside their name end up in sub-folders. Locks are held on separate files, so they survive replacing the
 * world file, and are released by the operating system if the server crashes.
 */
public final class FileLoader implements SlimeLoader, Closeable {

    private static final String EXTENSION = ".slime";

    private final Map<String, FileChannel> locks = new HashMap<>();
    private final File worldDir;
    private final File lockDir;

    public FileLoader(File worldDir) throws IOException {
        this.worldDir = worldDir;
        this.lockDir = new File(worldDir, ".locks");
        Files.createDirectories(lockDir.toPath());
    }

    private Path file(String worldName) {
        return new File(worldDir, worldName + EXTENSION).toPath();
    }

    /**
     * Locks don't need sub-folders. World names can't contain percent signs, so there are no conflicts.
     */
    private File lockFile(String worldName) {
        return new File(lockDir, worldName.replace('/', '%'));
    }

    private Path existingFile(String worldName) throws UnknownWorldException {
        if (!worldExists(worldName)) {
            throw new UnknownWorldException(worldName);
        }

        return file(worldName);
    }

    @Override
    public synchronized byte[] loadWorld(String worldName, boolean readOnly) throws UnknownWorldException, WorldInUseException, IOException {
        Path file = existingFile(worldName);

        if (!readOnly && !lock(worldName)) {
            throw new WorldInUseException(worldName);
        }

        try {
            return Files.readAllBytes(file);
        } catch (IOException ex) {
            if (!readOnly) {
                release(worldName);
            }

            throw ex;
        }
    }

    @Override
    public boolean worldExists(String worldName) {
        return Files.isRegularFile(file(worldName));
    }

    @Override
    public List<String> listWorlds() throws IOException {
        if (!worldDir.isDirectory()) {
            throw new NotDirectoryException(worldDir.getPath());
        }

        Path root = worldDir.toPath().toRealPath(); // The folder itself can be a link
        List<String> worlds = new ArrayList<>();

        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                boolean hidden = !directory.equals(root) && directory.getFileName().toString().startsWith(".");
                return hidden ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                String name = root.relativize(file).toString().replace(File.separatorChar, '/');

                if (name.endsWith(EXTENSION)) {
                    worlds.add(name.substring(0, name.length() - EXTENSION.length()));
                }

                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException ex) {
                return FileVisitResult.CONTINUE; // Deleted in the meantime, or not accessible
            }
        });

        return worlds;
    }

    @Override
    public synchronized void saveWorld(String worldName, byte[] serializedWorld, boolean lock) throws IOException {
        if (lock && !locks.containsKey(worldName) && !lock(worldName)) {
            throw new IOException("World " + worldName + " is locked by another server");
        }

        // Never leave a half written world behind if the server crashes
        Path file = file(worldName);
        Path temporary = new File(worldDir, worldName + EXTENSION + ".tmp").toPath();
        Files.createDirectories(file.getParent());
        Files.write(temporary, serializedWorld);

        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Override
    public synchronized void unlockWorld(String worldName) throws UnknownWorldException, IOException {
        release(worldName);
        existingFile(worldName);
    }

    @Override
    public synchronized boolean isWorldLocked(String worldName) throws UnknownWorldException, IOException {
        existingFile(worldName);

        if (locks.containsKey(worldName) || !lock(worldName)) {
            return true;
        }

        release(worldName);
        return false;
    }

    @Override
    public synchronized void deleteWorld(String worldName) throws UnknownWorldException, IOException {
        Path file = existingFile(worldName);
        Files.delete(file);
        release(worldName);

        for (Path parent = file.getParent(); parent.startsWith(worldDir.toPath()) && !parent.equals(worldDir.toPath()); parent = parent.getParent()) {
            try {
                Files.delete(parent);
            } catch (IOException ex) { // Not empty
                break;
            }
        }
    }

    private boolean lock(String worldName) throws IOException {
        if (locks.containsKey(worldName)) {
            return false;
        }

        FileChannel channel = FileChannel.open(lockFile(worldName).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock;

        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException ex) {
            lock = null;
        } catch (IOException ex) {
            channel.close();
            throw ex;
        }

        if (lock == null) {
            channel.close();
            return false;
        }

        locks.put(worldName, channel);
        return true;
    }

    private void release(String worldName) throws IOException {
        FileChannel channel = locks.remove(worldName);

        if (channel != null) {
            channel.close();
        }
    }

    @Override
    public synchronized void close() throws IOException {
        for (String worldName : new ArrayList<>(locks.keySet())) {
            release(worldName);
        }
    }
}
