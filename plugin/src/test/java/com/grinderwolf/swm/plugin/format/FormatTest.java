package com.grinderwolf.swm.plugin.format;

import com.grinderwolf.swm.api.exceptions.CorruptedWorldException;
import com.grinderwolf.swm.api.exceptions.NewerFormatException;
import com.grinderwolf.swm.plugin.loaders.FileLoader;
import net.jpountz.lz4.LZ4BlockOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class FormatTest {

    private static Map<String, Object> compound(Object... entries) {
        Map<String, Object> compound = new LinkedHashMap<>();

        for (int i = 0; i < entries.length; i += 2) {
            compound.put((String) entries[i], entries[i + 1]);
        }

        return compound;
    }

    private static NbtList list(Object... elements) {
        return new NbtList(Nbt.COMPOUND, Arrays.asList(elements));
    }

    private static byte[] random(int seed, int length) {
        byte[] bytes = new byte[length];
        new Random(seed).nextBytes(bytes);
        return bytes;
    }

    private static WorldSnapshot snapshot() throws IOException {
        WorldSnapshot snapshot = new WorldSnapshot(1343, compound("properties", compound("spawnX", 3)));
        snapshot.getChunks(WorldSnapshot.REGION).put(WorldSnapshot.key(-33, 70), Nbt.write(compound("DataVersion", 1343)));
        snapshot.getChunks(WorldSnapshot.ENTITIES).put(WorldSnapshot.key(5, -1), random(1, 5000));
        return snapshot;
    }

    @Test
    void nbtRoundTrip() throws IOException {
        Map<String, Object> all = compound("byte", (byte) 1, "short", (short) 2, "int", 3, "long", 4L, "float", 5F, "double", 6D,
                "bytes", new byte[]{7}, "string", "h\u00e9\u0000", "ints", new int[]{8}, "longs", new long[]{9},
                "list", list(compound("a", 1)), "empty", new NbtList(Nbt.END), "compound", compound("b", 2));
        byte[] written = Nbt.write(all);

        assertArrayEquals(written, Nbt.write(Nbt.read(written)));
        assertEquals("h\u00e9\u0000", Nbt.read(written).get("string"));
    }

    @Test
    void keysKeepTheirSign() {
        for (int[] position : new int[][]{{0, 0}, {-1, 5}, {5, -1}, {-1875000, 1875000}}) {
            long key = WorldSnapshot.key(position[0], position[1]);
            assertEquals(position[0], WorldSnapshot.keyX(key));
            assertEquals(position[1], WorldSnapshot.keyZ(key));
        }
    }

    @Test
    void worldRoundTrip() throws Exception {
        WorldSnapshot original = snapshot();
        WorldSnapshot decoded = SnapshotCodec.decode("world", SnapshotCodec.encode(original, 3));

        assertEquals(1343, decoded.getDataVersion());
        assertEquals(original.getExtra(), decoded.getExtra());

        for (String folder : WorldSnapshot.FOLDERS) {
            assertEquals(original.getChunks(folder).keySet(), decoded.getChunks(folder).keySet());

            for (long key : original.getChunks(folder).keySet()) {
                assertArrayEquals(original.getChunks(folder).get(key), decoded.getChunks(folder).get(key));
            }
        }
    }

    @Test
    void damagedWorldsAreRejected() throws Exception {
        byte[] encoded = SnapshotCodec.encode(snapshot(), 3);

        for (int length = 0; length < encoded.length; length += 7) {
            byte[] truncated = Arrays.copyOf(encoded, length);
            assertThrows(CorruptedWorldException.class, () -> SnapshotCodec.decode("world", truncated));
        }

        byte[] flipped = encoded.clone();
        flipped[encoded.length / 2] ^= 1;
        assertThrows(CorruptedWorldException.class, () -> SnapshotCodec.decode("world", flipped));

        byte[] newer = encoded.clone();
        newer[4] = 100;
        assertThrows(NewerFormatException.class, () -> SnapshotCodec.decode("world", newer));
        // AdvancedSlimePaper
        assertThrows(NewerFormatException.class, () -> SnapshotCodec.decode("world", new byte[]{(byte) 0xB1, 0x0B, 12, 0, 0}));
    }

    @Test
    void regionRoundTrip(@TempDir File folder) throws IOException {
        SortedMap<Long, byte[]> chunks = new TreeMap<>();
        chunks.put(WorldSnapshot.key(0, 0), random(1, 10));
        chunks.put(WorldSnapshot.key(31, 31), random(2, 4096 * 3 - 5));
        chunks.put(WorldSnapshot.key(-1, -1), random(3, 100_000));
        chunks.put(WorldSnapshot.key(-33, 64), random(4, 2_000_000)); // Needs an external file

        assertThrows(IOException.class, () -> RegionFolder.write(new File(folder, "old"), chunks, false));
        File region = new File(folder, "region");
        RegionFolder.write(region, chunks, true);
        assertTrue(new File(region, "c.-33.64.mcc").isFile());
        SortedMap<Long, byte[]> read = RegionFolder.parse(RegionFolder.capture(region), false);
        assertEquals(chunks.keySet(), read.keySet());

        for (long key : chunks.keySet()) {
            assertArrayEquals(chunks.get(key), read.get(key));
        }
    }

    @Test
    void damagedRegionsAreRejected(@TempDir File folder) throws IOException {
        SortedMap<Long, byte[]> chunks = new TreeMap<>();
        chunks.put(WorldSnapshot.key(0, 0), random(1, 10_000));
        chunks.put(WorldSnapshot.key(1, 0), random(2, 10_000));
        RegionFolder.write(folder, chunks, true);
        Map<String, byte[]> files = RegionFolder.capture(folder);
        Arrays.fill(files.get("r.0.0.mca"), 8192 + 100, 8192 + 200, (byte) 0);

        assertThrows(IOException.class, () -> RegionFolder.parse(files, false));
        assertEquals(1, RegionFolder.parse(files, true).size());
    }

    @Test
    void lz4() throws IOException {
        byte[] data = new byte[300_000];

        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i % 1000 < 500 ? i / 700 : i * 31 >> 3);
        }

        System.arraycopy(random(1, 70_000), 0, data, 100_000, 70_000);
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();

        try (LZ4BlockOutputStream out = new LZ4BlockOutputStream(compressed)) {
            out.write(data);
        }

        assertArrayEquals(data, Lz4Block.decompress(compressed.toByteArray()));
    }

    @Test
    void emptyChunks() throws IOException {
        byte[] blocks = new byte[4096];
        assertTrue(isEmpty(compound("Level", compound("xPos", 0, "Sections", list()))));
        assertTrue(isEmpty(compound("Level", compound("xPos", 0, "Sections", list(compound("Blocks", blocks))))));
        assertFalse(isEmpty(compound("Level", compound("xPos", 0, "Sections", list(), "Entities", list(compound("id", "Pig"))))));
        byte[] stone = blocks.clone();
        stone[4095] = 1;
        assertFalse(isEmpty(compound("Level", compound("xPos", 0, "Sections", list(compound("Blocks", stone))))));

        Map<String, Object> air = compound("Name", "minecraft:air");
        Map<String, Object> dirt = compound("Name", "minecraft:dirt");
        assertTrue(isEmpty(compound("Level", compound("xPos", 0, "Sections", list(compound("Palette", list(air)), compound("SkyLight", new byte[2048]))))));
        assertFalse(isEmpty(compound("Level", compound("xPos", 0, "Sections", list(compound("Palette", list(air, dirt)))))));
        assertTrue(isEmpty(compound("xPos", 0, "sections", list(compound("block_states", compound("palette", list(air)))))));
        assertFalse(isEmpty(compound("xPos", 0, "sections", list(compound("block_states", compound("palette", list(dirt)))))));

        // Layouts of future versions must never be mistaken for empty chunks
        assertFalse(isEmpty(compound("something", 1)));
        assertFalse(isEmpty(compound("xPos", 0, "sections", list(compound("blocks_v2", 1)))));
    }

    @Test
    void indexNoticesWrittenChunks(@TempDir File folder) throws IOException {
        WorldSnapshot snapshot = snapshot();
        Map<String, Map<String, byte[]>> files = snapshot.pack(true);
        assertSame(files, snapshot.withExtra(compound()).pack(true));

        for (Map.Entry<String, Map<String, byte[]>> entry : files.entrySet()) {
            RegionFolder.write(new File(folder, entry.getKey()), entry.getValue());
        }

        RegionIndex index = RegionIndex.of(files);
        assertTrue(index.isUnchanged(RegionIndex.read(folder)));

        // Written right now, so another write within the same second would look the same
        File region = new File(folder, "region/r.-2.2.mca");
        byte[] content = Files.readAllBytes(region.toPath());
        int chunk = (-33 & 31) + (70 & 31) * 32;
        ByteBuffer.wrap(content).putInt(4096 + chunk * 4, (int) (System.currentTimeMillis() / 1000L) + 1);
        Files.write(region.toPath(), content);
        RegionIndex newer = RegionIndex.read(folder);
        assertFalse(index.isUnchanged(newer));
        assertTrue(newer.isSame(RegionIndex.read(folder)));
        assertFalse(newer.isUnchanged(RegionIndex.read(folder)));
    }

    @Test
    void templatesAreShared(@TempDir File folder) throws Exception {
        FileLoader loader = new FileLoader(folder);
        SnapshotCache cache = new SnapshotCache();
        byte[] first = SnapshotCodec.encode(snapshot(), 3);
        WorldSnapshot shared = cache.decode(loader, "world", first);
        assertSame(shared, cache.decode(loader, "world", first.clone()));
        assertNotSame(shared, cache.decode(loader, "other", first));
        assertEquals(7, cache.decode(loader, "world", SnapshotCodec.encode(new WorldSnapshot(7, compound()), 3)).getDataVersion());
        loader.close();
    }

    private static boolean isEmpty(Map<String, Object> chunk) throws IOException {
        return ChunkInspector.isEmpty(WorldSnapshot.REGION, Nbt.write(chunk));
    }
}
