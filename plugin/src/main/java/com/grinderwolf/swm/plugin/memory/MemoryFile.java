package com.grinderwolf.swm.plugin.memory;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * The content of a file that only exists in memory. It starts out sharing its array with every other copy of
 * the same template, and gets its own one as soon as something is written.
 */
final class MemoryFile {

    private final Runnable onWrite;
    private byte[] data;
    private int length;
    /** Whether someone else has the array, too, so that it must not be changed. */
    private boolean shared;

    MemoryFile(byte[] data, Runnable onWrite) {
        this.data = data;
        this.length = data.length;
        this.shared = true;
        this.onWrite = onWrite;
    }

    synchronized long size() {
        return length;
    }

    /**
     * Returns the content, which must not be changed.
     */
    synchronized byte[] share() {
        if (data.length != length) {
            data = Arrays.copyOf(data, length);
        }

        shared = true;
        return data;
    }

    synchronized int read(long position, ByteBuffer target) {
        if (position >= length) {
            return target.hasRemaining() ? -1 : 0;
        }

        int count = (int) Math.min(target.remaining(), length - position);
        target.put(data, (int) position, count);
        return count;
    }

    /**
     * @param position where to write, or -1 to write at the end.
     * @return where the written data ends.
     */
    synchronized long write(long position, ByteBuffer source) {
        int start = Math.toIntExact(position < 0 ? length : position);
        int end = Math.addExact(start, source.remaining());

        if (shared || end > data.length) {
            data = Arrays.copyOf(data, end > data.length ? Math.max(end, (int) Math.min(Integer.MAX_VALUE - 8L, data.length * 3L / 2)) : data.length);
            shared = false;
        }

        source.get(data, start, end - start);
        length = Math.max(length, end);
        onWrite.run();
        return end;
    }

    synchronized void truncate(long size) {
        if (size < length) {
            data = Arrays.copyOf(data, (int) size); // What's behind it has to be zero if the file grows again
            length = (int) size;
            shared = false;
            onWrite.run();
        }
    }
}
