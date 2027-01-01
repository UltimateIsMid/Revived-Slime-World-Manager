package com.grinderwolf.swm.plugin.memory;

import java.io.IOException;
import java.util.Map;
import java.util.SortedMap;

/**
 * Keeps the chunks of a loaded world in memory, where the server reads and writes them instead of using files.
 */
public interface MemoryStorage {

    /** Something about the server is different from what was expected, so the world has to use files. */
    final class UnsupportedServerException extends Exception {

        UnsupportedServerException(String message) {
            super(message);
        }

        UnsupportedServerException(Throwable cause) {
            super(cause);
        }
    }

    /**
     * Makes sure that the server really uses this storage, as the world must not be stored otherwise.
     */
    void verify() throws IOException;

    /**
     * Stops compressing chunks, or goes back to how it was. Used while a world is unloaded, as its chunks
     * are read right after that. Nothing happens if the server doesn't support it.
     */
    default void setCompressed(boolean compressed) {
    }

    /**
     * Returns a number that changes every time the server writes something.
     */
    long getVersion();

    /**
     * Returns the region files, by the name of the folder and then the name of the file, or null if there are only chunks.
     */
    Map<String, Map<String, byte[]>> getFiles();

    /**
     * Returns the uncompressed chunks by their key, or null if there are region files.
     */
    SortedMap<Long, byte[]> getChunks();
}
