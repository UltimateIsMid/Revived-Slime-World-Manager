package com.grinderwolf.swm.plugin.memory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.NonReadableChannelException;
import java.nio.channels.NonWritableChannelException;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;

/**
 * An open {@link MemoryFile}.
 */
final class MemoryChannel extends FileChannel {

    private final MemoryFileSystem fileSystem;
    private final MemoryFile file;
    private final boolean readable, writable, append;
    private long position;

    MemoryChannel(MemoryFileSystem fileSystem, MemoryFile file, boolean readable, boolean writable, boolean append) {
        this.fileSystem = fileSystem;
        this.file = file;
        this.readable = readable;
        this.writable = writable;
        this.append = append;
    }

    private void check(boolean write) throws IOException {
        if (!isOpen()) {
            throw new ClosedChannelException();
        }

        if (write && !writable) {
            throw new NonWritableChannelException();
        }

        if (!write && !readable) {
            throw new NonReadableChannelException();
        }
    }

    @Override
    public synchronized int read(ByteBuffer target) throws IOException {
        check(false);
        int count = file.read(position, target);
        position += Math.max(0, count);
        return count;
    }

    @Override
    public synchronized long read(ByteBuffer[] targets, int offset, int length) throws IOException {
        long total = 0;

        for (int i = offset; i < offset + length; i++) {
            int count = read(targets[i]);

            if (count < 0) {
                return total == 0 ? -1 : total;
            }

            total += count;

            if (targets[i].hasRemaining()) {
                break;
            }
        }

        return total;
    }

    @Override
    public int read(ByteBuffer target, long position) throws IOException {
        check(false);
        return file.read(position, target);
    }

    @Override
    public synchronized int write(ByteBuffer source) throws IOException {
        check(true);
        int count = source.remaining();
        position = file.write(append ? -1 : position, source);
        return count;
    }

    @Override
    public synchronized long write(ByteBuffer[] sources, int offset, int length) throws IOException {
        long total = 0;

        for (int i = offset; i < offset + length; i++) {
            total += write(sources[i]);
        }

        return total;
    }

    @Override
    public int write(ByteBuffer source, long position) throws IOException {
        check(true);
        int count = source.remaining();
        file.write(append ? -1 : position, source);
        return count;
    }

    @Override
    public synchronized long position() throws IOException {
        if (!isOpen()) {
            throw new ClosedChannelException();
        }

        return position;
    }

    @Override
    public synchronized FileChannel position(long newPosition) throws IOException {
        if (!isOpen()) {
            throw new ClosedChannelException();
        }

        position = newPosition;
        return this;
    }

    @Override
    public long size() throws IOException {
        if (!isOpen()) {
            throw new ClosedChannelException();
        }

        return file.size();
    }

    @Override
    public synchronized FileChannel truncate(long size) throws IOException {
        check(true);
        file.truncate(size);
        position = Math.min(position, size);
        return this;
    }

    @Override
    public void force(boolean metaData) {
    }

    @Override
    public long transferTo(long position, long count, WritableByteChannel target) throws IOException {
        check(false);
        long available = Math.min(count, file.size() - position);

        if (available <= 0) {
            return 0;
        }

        ByteBuffer buffer = ByteBuffer.allocate((int) available);
        file.read(position, buffer);
        buffer.flip();
        return target.write(buffer);
    }

    @Override
    public long transferFrom(ReadableByteChannel source, long position, long count) throws IOException {
        check(true);
        ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(count, 1 << 20));

        if (source.read(buffer) <= 0) {
            return 0;
        }

        buffer.flip();
        int written = buffer.remaining();
        file.write(position, buffer);
        return written;
    }

    @Override
    public MappedByteBuffer map(MapMode mode, long position, long size) {
        throw fileSystem.unsupported("mapping or locking files");
    }

    @Override
    public FileLock lock(long position, long size, boolean shared) {
        throw fileSystem.unsupported("mapping or locking files");
    }

    @Override
    public FileLock tryLock(long position, long size, boolean shared) {
        throw fileSystem.unsupported("mapping or locking files");
    }

    @Override
    protected void implCloseChannel() {
    }
}
