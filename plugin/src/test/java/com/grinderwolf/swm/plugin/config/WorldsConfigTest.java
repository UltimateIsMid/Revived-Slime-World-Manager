package com.grinderwolf.swm.plugin.config;

import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class WorldsConfigTest {

    private static File write(File folder, String text) throws Exception {
        File file = new File(folder, "worlds.yml");
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    void existingFilesStillWork(@TempDir File folder) throws Exception {
        WorldsConfig config = new WorldsConfig(write(folder, "worlds:\n  my.lobby:\n    source: mysql\n    spawn: 0.5, 64, -0.5\n    custom: kept\n"));
        SlimePropertyMap properties = config.get("my.lobby").toPropertyMap();
        assertEquals("mysql", config.get("my.lobby").getDataSource());
        assertEquals(-1, properties.getValue(SlimeProperties.SPAWN_Z));
        assertEquals(0F, properties.getValue(SlimeProperties.SPAWN_YAW));
        assertFalse(properties.getValue(SlimeProperties.DRAGON_BATTLE));
        assertFalse(properties.getValue(SlimeProperties.SHOULD_LIMIT_SAVE));

        config.set("my.lobby", config.get("my.lobby"));
        assertTrue(new String(Files.readAllBytes(new File(folder, "worlds.yml").toPath()), StandardCharsets.UTF_8).contains("custom: kept"));
    }

    @Test
    void everythingIsKept(@TempDir File folder) throws Exception {
        File file = write(folder, "worlds: {}\n");
        WorldsConfig config = new WorldsConfig(file);
        WorldData data = new WorldData();
        data.setSpawn(1.5, 64, -3.5, -90);
        data.setSetting("saveBounds", "-8,-8, 7,7");
        data.setSetting("dragonBattle", "TRUE");
        data.setSetting("difficulty", "Hard");
        data.getGameRules().put("doDaylightCycle", "false");
        data.getGameRules().put("randomTickSpeed", "7");
        config.set("bedwars/solo/map.1", data);
        config.set("bedwars", new WorldData());

        config = new WorldsConfig(file);
        assertEquals("[bedwars/solo/map.1, bedwars]", config.getWorlds().toString());
        SlimePropertyMap properties = config.get("bedwars/solo/map.1").toPropertyMap();
        assertEquals(-90F, properties.getValue(SlimeProperties.SPAWN_YAW));
        assertEquals(-8, properties.getValue(SlimeProperties.SAVE_MIN_Z));
        assertEquals(7, properties.getValue(SlimeProperties.SAVE_MAX_X));
        assertEquals("{doDaylightCycle=false, randomTickSpeed=7}", properties.getValue(SlimeProperties.GAME_RULES).toString());

        // Properties can be turned into a configuration and back
        assertEquals(properties.toMap(), new WorldData("file", properties).toPropertyMap().toMap());

        data = config.get("bedwars/solo/map.1");
        data.getGameRules().clear();
        data.setSetting("saveBounds", "none");
        config.set("bedwars/solo/map.1", data);
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertFalse(text.contains("gameRules") || text.contains("saveBounds"), text);

        config.remove("bedwars/solo/map.1");
        assertEquals("[bedwars]", new WorldsConfig(file).getWorlds().toString());
    }

    @Test
    void renamingKeepsEverything(@TempDir File folder) throws Exception {
        File file = write(folder, "worlds:\n  a.b:\n    source: redis\n    custom:\n      deep: 5\n    gameRules:\n      x: 1\n  other:\n    source: file\n");
        new WorldsConfig(file).rename("a.b", "c/d.e");
        WorldsConfig config = new WorldsConfig(file);
        assertEquals(new HashSet<>(Arrays.asList("other", "c/d.e")), new HashSet<>(config.getWorlds()));
        assertEquals("redis", config.get("c/d.e").getDataSource());
        assertEquals("{x=1}", config.get("c/d.e").getGameRules().toString());
        assertTrue(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).contains("deep: 5"));
    }

    @Test
    void invalidValuesAreRejected() {
        String[][] values = {{"difficulty", "extreme"}, {"pvp", "yes"}, {"environment", "moon"}, {"worldType", "cube"}, {"saveBounds", "1,2,3"},
                {"saveBounds", "5,0,1,1"}, {"saveBounds", "a,b,c,d"}, {"readOnly", ""}, {"unknown", "true"}};

        for (String[] value : values) {
            assertThrows(IllegalArgumentException.class, () -> new WorldData().setSetting(value[0], value[1]), value[0] + " " + value[1]);
        }

        for (String setting : WorldData.SETTINGS) {
            if (!setting.equals("defaultBiome")) {
                for (String suggestion : WorldData.getSuggestions(setting)) {
                    new WorldData().setSetting(setting, suggestion);
                }
            }
        }
    }
}
