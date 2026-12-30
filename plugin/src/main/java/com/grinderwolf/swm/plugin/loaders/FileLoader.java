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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores every world in a single file. Locks are held on separate files, so they survive replacing the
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
        String[] files = worldDir.list((dir, name) -> name.endsWith(EXTENSION));

        if (files == null) {
            throw new NotDirectoryException(worldDir.getPath());
        }

        List<String> worlds = new ArrayList<>();

        for (String file : files) {
            worlds.add(file.substring(0, file.length() - EXTENSION.length()));
        }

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
        Files.delete(existingFile(worldName));
        release(worldName);
    }

    private boolean lock(String worldName) throws IOException {
        if (locks.containsKey(worldName)) {
            return false;
        }

        FileChannel channel = FileChannel.open(new File(lockDir, worldName).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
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
