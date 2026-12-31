package com.grinderwolf.swm.plugin.loaders;

import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;
import com.github.fppt.jedismock.RedisServer;
import com.grinderwolf.swm.api.exceptions.UnknownWorldException;
import com.grinderwolf.swm.api.exceptions.WorldInUseException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.Closeable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every data source has to behave the same way. Each test connects twice, to act like two servers.
 */
class LoaderTest {

    private static final Logger LOGGER = Logger.getLogger("test");

    @Test
    void file(@TempDir Path folder) throws Exception {
        check(new FileLoader(folder.toFile()), new FileLoader(folder.toFile()));
        assertFalse(Files.exists(folder.resolve("world.slime.tmp")));
        assertFalse(Files.exists(folder.resolve("world")), "Empty sub-folders are deleted");
    }

    @Test
    void redis() throws Exception {
        RedisServer server = RedisServer.newRedisServer().start();

        try {
            String uri = "redis://127.0.0.1:" + server.getBindPort() + "/0";
            check(new RedisLoader(uri, LOGGER), new RedisLoader(uri, LOGGER));
        } finally {
            server.stop();
        }
    }

    @Test
    void mongo() throws Exception {
        MongoServer server = new MongoServer(new MemoryBackend());

        try {
            String uri = "mongodb://127.0.0.1:" + server.bind().getPort();
            check(new MongoLoader(uri, "swm", "worlds", LOGGER), new MongoLoader(uri, "swm", "worlds", LOGGER));
        } finally {
            server.shutdownNow();
        }
    }

    @Test
    void mysql() throws Exception {
        DBConfigurationBuilder config = DBConfigurationBuilder.newBuilder().setPort(0);
        // The default of 16 MiB is lower than what is tested
        config.addArg("--max-allowed-packet=64M");
        DB database = DB.newEmbeddedDB(config.build());
        database.start();

        try {
            database.createDB("swm");
            String url = "jdbc:mysql://127.0.0.1:" + database.getConfiguration().getPort() + "/swm?useSSL=false";
            check(new MysqlLoader(url, "root", "", LOGGER), new MysqlLoader(url, "root", "", LOGGER));
        } finally {
            database.stop();
        }
    }

    private static <T extends SlimeLoader & Closeable> void check(T first, T second) throws Exception {
        byte[] small = {1, 2, 3};
        byte[] big = new byte[17 * 1024 * 1024]; // More than fits into the MEDIUMBLOB used by ASWM
        new Random(1).nextBytes(big);

        assertFalse(first.worldExists("world"));
        assertTrue(first.listWorlds().isEmpty());
        assertThrows(UnknownWorldException.class, () -> first.loadWorld("world", true));
        assertThrows(UnknownWorldException.class, () -> first.loadWorld("world", false));
        assertThrows(UnknownWorldException.class, () -> first.deleteWorld("world"));
        assertThrows(UnknownWorldException.class, () -> first.unlockWorld("world"));
        assertThrows(UnknownWorldException.class, () -> first.isWorldLocked("world"));

        first.saveWorld("world", small, false);
        assertTrue(second.worldExists("world"));
        assertEquals("[world]", second.listWorlds().toString());
        assertFalse(second.isWorldLocked("world"));

        assertArrayEquals(small, first.loadWorld("world", false));
        assertTrue(first.isWorldLocked("world"));
        assertTrue(second.isWorldLocked("world"));
        assertThrows(WorldInUseException.class, () -> first.loadWorld("world", false));
        assertThrows(WorldInUseException.class, () -> second.loadWorld("world", false));
        assertArrayEquals(small, second.loadWorld("world", true));

        first.saveWorld("world", big, true);
        assertArrayEquals(big, second.loadWorld("world", true));
        assertTrue(second.isWorldLocked("world"));
        first.unlockWorld("world");
        assertFalse(second.isWorldLocked("world"));

        assertArrayEquals(big, second.loadWorld("world", false));
        assertThrows(WorldInUseException.class, () -> first.loadWorld("world", false));
        second.unlockWorld("world");

        first.saveWorld("new", small, true);
        assertThrows(WorldInUseException.class, () -> second.loadWorld("new", false));
        first.unlockWorld("new");
        first.deleteWorld("new");

        // Names with slashes, one of which is also the name of a world
        first.saveWorld("world/solo/map.1", small, true);
        first.saveWorld("world/solo", big, false);
        List<String> worlds = new ArrayList<>(second.listWorlds());
        Collections.sort(worlds);
        assertEquals("[world, world/solo, world/solo/map.1]", worlds.toString());
        assertThrows(WorldInUseException.class, () -> second.loadWorld("world/solo/map.1", false));
        assertArrayEquals(small, second.loadWorld("world/solo/map.1", true));
        assertArrayEquals(big, second.loadWorld("world/solo", false));
        second.unlockWorld("world/solo");
        first.unlockWorld("world/solo/map.1");
        second.deleteWorld("world/solo/map.1");
        assertTrue(first.worldExists("world/solo"));
        second.deleteWorld("world/solo");

        second.deleteWorld("world");
        assertFalse(first.worldExists("world"));
        assertTrue(first.listWorlds().isEmpty());
        first.close();
        second.close();
    }
}
