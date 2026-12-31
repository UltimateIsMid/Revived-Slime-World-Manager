package com.grinderwolf.swm.plugin.world;

import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import com.grinderwolf.swm.plugin.format.SnapshotCache;
import com.grinderwolf.swm.plugin.format.WorldSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Properties;
import java.util.function.LongPredicate;

import static org.junit.jupiter.api.Assertions.*;

class WorldFolderTest {

    private static File create(File container, String name) throws IOException {
        File root = new File(container, name);
        Properties marker = new Properties();
        marker.setProperty(WorldFolder.STORED, "true");
        new WorldFolder(container, root, root).create(Collections.emptyMap(), marker, null);
        return root;
    }

    private static void delete(File container, File root) throws IOException {
        WorldFolder.delete(root);
        WorldFolder.deleteParents(container, root);
    }

    @Test
    void names() {
        for (String name : new String[]{"world", "a/b/c", "..a", "a.b/.c", "x/1", "-"}) {
            SlimeWorldImpl.checkName(name);
        }

        for (String name : new String[]{"", "/", "a/", "/a", "a//b", "..", ".", "../a", "a/../b", "a/.", "a\\b", "C:/a", "a b", "a%b", "a\n", "a/b\n"}) {
            assertThrows(IllegalArgumentException.class, () -> SlimeWorldImpl.checkName(name), name);
        }
    }

    @Test
    void parentsAreSharedAndDeleted(@TempDir File container) throws IOException {
        File first = create(container, "bedwars/solo/one"), second = create(container, "bedwars/solo/two");
        assertTrue(WorldFolder.isManaged(first));
        assertTrue(WorldFolder.isParent(new File(container, "bedwars/solo")));

        delete(container, first);
        assertTrue(WorldFolder.isManaged(second));
        delete(container, second);
        assertArrayEquals(new String[0], container.list());
        assertTrue(container.isDirectory());
    }

    @Test
    void foldersOfOthersAreLeftAlone(@TempDir File container) throws IOException {
        File foreign = new File(container, "plugins/config.yml");
        assertTrue(foreign.getParentFile().mkdir() && foreign.createNewFile());
        assertThrows(IOException.class, () -> create(container, "plugins/world"));
        assertThrows(IOException.class, () -> create(container, "plugins"));
        assertArrayEquals(new String[]{"config.yml"}, foreign.getParentFile().list());

        // A world can't be inside another one
        File world = create(container, "lobby");
        assertThrows(IOException.class, () -> create(container, "lobby/inner"));
        delete(container, world);
        create(container, "lobby/inner");
        assertThrows(IOException.class, () -> create(container, "lobby"));
        assertTrue(WorldFolder.isManaged(new File(container, "lobby/inner")));

        // Something put there by someone else must survive
        File note = new File(container, "lobby/note.txt");
        assertTrue(note.createNewFile());
        delete(container, new File(container, "lobby/inner"));
        assertTrue(note.exists());
    }

    @Test
    void saveBounds() {
        SlimePropertyMap properties = new SlimePropertyMap();
        SlimeWorldImpl world = new SlimeWorldImpl("world", null, new WorldSnapshot(1, new LinkedHashMap<>()), properties, true, false, 3, new SnapshotCache());
        assertNull(world.getSaveBounds());

        properties.setValue(SlimeProperties.SHOULD_LIMIT_SAVE, true);
        properties.setValue(SlimeProperties.SAVE_MIN_X, -2);
        properties.setValue(SlimeProperties.SAVE_MIN_Z, -1);
        properties.setValue(SlimeProperties.SAVE_MAX_X, 1);
        properties.setValue(SlimeProperties.SAVE_MAX_Z, 3);
        LongPredicate bounds = world.getSaveBounds();

        for (int x = -4; x < 6; x++) {
            for (int z = -4; z < 6; z++) {
                assertEquals(x >= -2 && x <= 1 && z >= -1 && z <= 3, bounds.test(WorldSnapshot.key(x, z)));
            }
        }
    }
}
