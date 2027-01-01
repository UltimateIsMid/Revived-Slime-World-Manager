package com.grinderwolf.swm.plugin.format;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.TreeMap;

/**
 * The headers of all region files of a world. They contain where each chunk is and when it was written, which is
 * enough to notice that chunks have been written without reading the chunks themselves.
 */
public final class RegionIndex {

    private final byte[] digest;
    /** Whether a chunk that's written from now on is guaranteed to change the index. */
    private final boolean reliable;

    private RegionIndex(byte[] digest) {
        this.digest = digest;
        this.reliable = true;
    }

    private RegionIndex(Map<String, byte[]> headers) {
        MessageDigest digest;

        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex); // Every Java implementation has to support it
        }

        // Chunks only remember the second in which they were written
        long now = System.currentTimeMillis() / 1000L;
        boolean reliable = true;

        for (Map.Entry<String, byte[]> entry : headers.entrySet()) {
            ByteBuffer header = ByteBuffer.wrap(entry.getValue(), 0, RegionFolder.HEADER);
            digest.update(entry.getKey().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(entry.getValue(), 0, RegionFolder.HEADER);

            for (int i = 0; i < 1024; i++) {
                int timestamp = header.getInt(RegionFolder.HEADER / 2 + i * 4);

                if (header.getInt(i * 4) != 0 && (timestamp <= 0 || timestamp >= now)) {
                    reliable = false;
                }
            }
        }

        this.digest = digest.digest();
        this.reliable = reliable;
    }

    /**
     * Creates the index of files that are already in memory.
     *
     * @param folders the content of each file, by the name of the folder and then the name of the file.
     */
    public static RegionIndex of(Map<String, Map<String, byte[]>> folders) {
        Map<String, byte[]> headers = new TreeMap<>();

        for (Map.Entry<String, Map<String, byte[]>> folder : folders.entrySet()) {
            for (Map.Entry<String, byte[]> file : folder.getValue().entrySet()) {
                if (RegionFolder.isRegion(file.getKey()) && file.getValue().length >= RegionFolder.HEADER) {
                    headers.put(folder.getKey() + "/" + file.getKey(), file.getValue());
                }
            }
        }

        return new RegionIndex(headers);
    }

    /**
     * Creates the index of a world that counts how often something has been written.
     */
    public static RegionIndex of(long version) {
        return new RegionIndex(ByteBuffer.allocate(Long.BYTES).putLong(version).array());
    }

    /**
     * Reads only the headers of the files inside a dimension folder.
     */
    public static RegionIndex read(File dimension) throws IOException {
        Map<String, byte[]> headers = new TreeMap<>();

        for (String folder : WorldSnapshot.FOLDERS) {
            File[] files = new File(dimension, folder).listFiles((dir, name) -> RegionFolder.isRegion(name));

            if (files == null) {
                continue;
            }

            for (File file : files) {
                byte[] header = new byte[RegionFolder.HEADER];
                int length = 0;

                try (InputStream in = Files.newInputStream(file.toPath())) {
                    int read;

                    while (length < header.length && (read = in.read(header, length, header.length - length)) != -1) {
                        length += read;
                    }
                }

                if (length == header.length) {
                    headers.put(folder + "/" + file.getName(), header);
                }
            }
        }

        return new RegionIndex(headers);
    }

    public boolean isSame(RegionIndex other) {
        return MessageDigest.isEqual(digest, other.digest);
    }

    /**
     * Returns whether no chunk has been written between this index and a more recent one. If that's not certain,
     * the result is <code>false</code>.
     */
    public boolean isUnchanged(RegionIndex newer) {
        return reliable && isSame(newer);
    }
}
