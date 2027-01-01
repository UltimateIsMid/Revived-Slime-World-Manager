package com.grinderwolf.swm.plugin.format;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * Reads and writes folders of region (.mca) files, the one storage format shared by every version since 1.2.
 */
public final class RegionFolder {

    private static final Pattern REGION_NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final int SECTOR = 4096;
    static final int HEADER = 2 * SECTOR;
    private static final int EXTERNAL = 128;

    private RegionFolder() {
    }

    /**
     * Reads all the files inside a folder without parsing them, which is quick enough to be done on the main thread.
     */
    public static Map<String, byte[]> capture(File folder) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        File[] children = folder.listFiles();

        if (children != null) {
            for (File file : children) {
                if (file.length() > 0 && (REGION_NAME.matcher(file.getName()).matches() || file.getName().endsWith(".mcc"))) {
                    files.put(file.getName(), Files.readAllBytes(file.toPath()));
                }
            }
        }

        return files;
    }

    /**
     * Extracts the uncompressed chunks out of captured files.
     *
     * @param lenient whether chunks that cannot be read should be skipped.
     */
    public static SortedMap<Long, byte[]> parse(Map<String, byte[]> files, boolean lenient) throws IOException {
        SortedMap<Long, byte[]> chunks = new TreeMap<>();

        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            Matcher matcher = REGION_NAME.matcher(entry.getKey());

            if (!matcher.matches()) {
                continue;
            }

            int regionX = Integer.parseInt(matcher.group(1));
            int regionZ = Integer.parseInt(matcher.group(2));
            byte[] region = entry.getValue();
            ByteBuffer buffer = ByteBuffer.wrap(region);

            if (region.length < HEADER) {
                continue; // Only partially created, so it does not contain any chunks
            }

            for (int i = 0; i < 1024; i++) {
                int location = buffer.getInt(i * 4);

                if (location == 0) {
                    continue;
                }

                int x = (regionX << 5) + (i & 31);
                int z = (regionZ << 5) + (i >> 5);

                try {
                    chunks.put(WorldSnapshot.key(x, z), readChunk(files, buffer, (location >>> 8) * SECTOR, x, z));
                } catch (IOException | RuntimeException ex) {
                    if (!lenient) {
                        throw new IOException("Failed to read chunk " + x + ", " + z + " of " + entry.getKey(), ex);
                    }
                }
            }
        }

        return chunks;
    }

    private static byte[] readChunk(Map<String, byte[]> files, ByteBuffer region, int offset, int x, int z) throws IOException {
        int length = region.getInt(offset) - 1;
        int type = region.get(offset + 4) & 0xFF;
        byte[] data;

        if ((type & EXTERNAL) != 0) {
            data = files.get("c." + x + "." + z + ".mcc");
            type &= ~EXTERNAL;

            if (data == null) {
                throw new IOException("Missing external chunk file");
            }
        } else {
            if (length < 0 || offset + 5 + length > region.capacity()) {
                throw new IOException("Invalid chunk length " + length);
            }

            data = new byte[length];
            System.arraycopy(region.array(), offset + 5, data, 0, length);
        }

        switch (getActualType(type, data)) {
            case 1:
                return readFully(new GZIPInputStream(new ByteArrayInputStream(data)), data.length);
            case 2:
                return readFully(new InflaterInputStream(new ByteArrayInputStream(data)), data.length);
            case 3:
                return data;
            case 4:
                return Lz4Block.decompress(data);
            default:
                throw new IOException("Unknown chunk compression type " + type);
        }
    }

    /**
     * Servers look up the compression more than once while they write a chunk. {@link com.grinderwolf.swm.plugin.memory.PathStorage}
     * can change it in between, so a chunk may say zlib and not be compressed, or the other way around. Uncompressed
     * chunks always start with the id of a compound, which zlib data never does.
     */
    private static int getActualType(int type, byte[] data) {
        boolean compound = data.length > 0 && data[0] == 10;

        if (type == 2 && compound) {
            return 3;
        }

        // 8 is the only compression method there is, and the two bytes of the header are a multiple of 31
        boolean zlib = data.length > 1 && (data[0] & 0x0F) == 8 && ((data[0] & 0xFF) << 8 | data[1] & 0xFF) % 31 == 0;
        return type == 3 && !compound && zlib ? 2 : type;
    }

    private static byte[] readFully(InputStream in, int compressedLength) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, compressedLength * 4));
        byte[] buffer = new byte[8192];
        int read;

        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }

        return out.toByteArray();
    }

    /**
     * Writes chunks to region files. The folder must not contain any.
     *
     * @param externalChunks whether the server supports chunks bigger than 1 MiB (1.15+).
     */
    public static void write(File folder, SortedMap<Long, byte[]> chunks, boolean externalChunks) throws IOException {
        write(folder, pack(chunks, externalChunks));
    }

    /**
     * Writes files created by {@link #pack(SortedMap, boolean)}.
     */
    public static void write(File folder, Map<String, byte[]> files) throws IOException {
        Files.createDirectories(folder.toPath());

        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            Files.write(new File(folder, file.getKey()).toPath(), file.getValue(), StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW);
        }
    }

    /**
     * Creates region files in memory. The opposite of {@link #parse(Map, boolean)}.
     *
     * @param externalChunks whether the server supports chunks bigger than 1 MiB (1.15+).
     * @return the content of each file by its name.
     */
    public static Map<String, byte[]> pack(SortedMap<Long, byte[]> chunks, boolean externalChunks) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        Map<Long, Map<Integer, Long>> regions = new HashMap<>();

        for (long key : chunks.keySet()) {
            int x = WorldSnapshot.keyX(key);
            int z = WorldSnapshot.keyZ(key);
            regions.computeIfAbsent(WorldSnapshot.key(x >> 5, z >> 5), k -> new TreeMap<>()).put((x & 31) + (z & 31) * 32, key);
        }

        Deflater deflater = new Deflater(Deflater.BEST_SPEED);

        try {
            for (Map.Entry<Long, Map<Integer, Long>> region : regions.entrySet()) {
                packRegion(files, region.getKey(), region.getValue(), chunks, externalChunks, deflater);
            }
        } finally {
            deflater.end();
        }

        return files;
    }

    private static void packRegion(Map<String, byte[]> files, long region, Map<Integer, Long> indices, SortedMap<Long, byte[]> chunks,
                                   boolean externalChunks, Deflater deflater) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(HEADER + indices.size() * SECTOR);
        out.write(new byte[HEADER], 0, HEADER);
        ByteBuffer header = ByteBuffer.allocate(HEADER);
        // Slightly in the past, so chunks the server writes right after this always have a different one
        int timestamp = (int) (System.currentTimeMillis() / 1000L) - 60;
        int sector = 2;

        for (Map.Entry<Integer, Long> index : indices.entrySet()) {
            long key = index.getValue();
            ByteArrayOutputStream compressed = new ByteArrayOutputStream(8192);
            deflater.reset();

            try (DeflaterOutputStream deflated = new DeflaterOutputStream(compressed, deflater, 8192)) {
                deflated.write(chunks.get(key));
            }

            byte[] data = compressed.toByteArray();
            int type = 2;
            int sectors = (data.length + 5 + SECTOR - 1) / SECTOR;

            if (sectors > 255) {
                String name = "c." + WorldSnapshot.keyX(key) + "." + WorldSnapshot.keyZ(key) + ".mcc";

                if (!externalChunks) {
                    throw new IOException("Chunk " + name + " is bigger than 1 MiB, which this server version does not support");
                }

                files.put(name, data);
                data = new byte[0];
                type |= EXTERNAL;
                sectors = 1;
            }

            ByteBuffer body = ByteBuffer.allocate(sectors * SECTOR);
            body.putInt(data.length + 1).put((byte) type).put(data);
            out.write(body.array(), 0, body.capacity());

            header.putInt(index.getKey() * 4, sector << 8 | sectors);
            header.putInt(SECTOR + index.getKey() * 4, timestamp);
            sector += sectors;
        }

        byte[] file = out.toByteArray();
        System.arraycopy(header.array(), 0, file, 0, HEADER);
        files.put("r." + WorldSnapshot.keyX(region) + "." + WorldSnapshot.keyZ(region) + ".mca", file);
    }

    static boolean isRegion(String fileName) {
        return REGION_NAME.matcher(fileName).matches();
    }
}
