package com.grinderwolf.swm.plugin.memory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class MemoryFileSystemTest {

    /**
     * Does the same random things to a real file and one in memory.
     */
    @Test
    void behavesLikeARealFile(@TempDir Path folder) throws Exception {
        for (int seed = 0; seed < 20; seed++) {
            Random random = new Random(seed);
            byte[] start = new byte[random.nextInt(20000)];
            random.nextBytes(start);
            byte[] original = start.clone();
            MemoryFileSystem memory = new MemoryFileSystem();
            Path copy = memory.getPath("/region/r.0.0.mca"), real = folder.resolve("file" + seed);
            memory.add(copy, start);
            Files.write(real, start);

            try (FileChannel a = FileChannel.open(copy, StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.CREATE);
                 FileChannel b = FileChannel.open(real, StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.CREATE)) {
                for (int i = 0; i < 300; i++) {
                    byte[] data = new byte[random.nextInt(5000)];
                    random.nextBytes(data);
                    long position = random.nextInt(60000);

                    switch (random.nextInt(6)) {
                        case 0:
                            assertEquals(b.write(ByteBuffer.wrap(data), position), a.write(ByteBuffer.wrap(data), position));
                            break;
                        case 1:
                            a.position(position);
                            b.position(position);
                            break;
                        case 2:
                            assertEquals(b.write(ByteBuffer.wrap(data)), a.write(ByteBuffer.wrap(data)));
                            break;
                        case 3:
                            if (random.nextInt(4) == 0) {
                                a.truncate(position);
                                b.truncate(position);
                            }
                            break;
                        default:
                            ByteBuffer first = ByteBuffer.allocateDirect(data.length), second = ByteBuffer.allocate(data.length);
                            boolean absolute = random.nextBoolean();
                            assertEquals(absolute ? b.read(second, position) : b.read(second), absolute ? a.read(first, position) : a.read(first));
                            first.flip();
                            second.flip();
                            assertEquals(second, first);
                    }

                    assertEquals(b.size(), a.size());
                    assertEquals(b.position(), a.position());
                }
            }

            assertArrayEquals(Files.readAllBytes(real), Files.readAllBytes(copy));
            assertArrayEquals(original, start, "A template has been changed");
            byte[] captured = memory.getFiles(memory.getPath("/region")).get("r.0.0.mca");
            byte[] before = captured.clone();
            long version = memory.getVersion();

            try (FileChannel channel = FileChannel.open(copy, StandardOpenOption.WRITE)) {
                channel.write(ByteBuffer.wrap(new byte[]{1, 2, 3}), 0);
            }

            assertNotEquals(version, memory.getVersion());
            assertArrayEquals(before, captured, "Something that is being stored has been changed");
        }
    }

    @Test
    void foldersAndNames() throws Exception {
        MemoryFileSystem memory = new MemoryFileSystem();
        Path region = memory.getRoot().resolve("world").resolve("region");
        assertFalse(Files.exists(region));
        assertThrows(NoSuchFileException.class, () -> Files.write(region.resolve("a"), new byte[1]));
        Files.createDirectories(region);
        Files.createDirectories(region);
        assertTrue(Files.isDirectory(region));

        // How big chunks are written
        Path temporary = Files.createTempFile(region, "tmp", null);
        Files.write(temporary, "chunk".getBytes(StandardCharsets.UTF_8));
        Path target = region.resolve("c.0.0.mcc");
        Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        assertFalse(Files.exists(temporary));
        assertEquals("chunk", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
        Files.copy(target, region.resolve("copy"));
        assertThrows(FileAlreadyExistsException.class, () -> Files.copy(target, region.resolve("copy")));
        assertEquals(Arrays.asList("c.0.0.mcc", "copy"), Arrays.asList(memory.getFiles(region).keySet().stream().sorted().toArray()));
        assertEquals(2, Files.list(region).count());
        assertThrows(DirectoryNotEmptyException.class, () -> Files.delete(region));
        assertTrue(Files.deleteIfExists(target));
        assertFalse(Files.deleteIfExists(target));

        assertEquals("r.0.-1.mca", region.resolve("r.0.-1.mca").getFileName().toString());
        assertEquals(region, region.resolve("x").getParent());
        assertEquals("region", region.toFile().getName());
        assertFalse(region.toFile().getParentFile().exists());
        assertEquals(region, memory.getPath("/world/other/../region").normalize());
        assertEquals("../region", memory.getPath("/world/data").relativize(region).toString());
        assertNull(memory.getFailure());
    }
}
