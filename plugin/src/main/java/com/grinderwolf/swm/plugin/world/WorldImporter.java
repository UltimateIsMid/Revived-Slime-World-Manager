package com.grinderwolf.swm.plugin.world;

import com.grinderwolf.swm.api.exceptions.InvalidWorldException;
import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import com.grinderwolf.swm.plugin.config.Messages;
import com.grinderwolf.swm.plugin.format.Nbt;
import com.grinderwolf.swm.plugin.format.WorldSnapshot;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Converts traditional worlds of any version.
 */
public final class WorldImporter {

    private static final String[][] DIMENSIONS = {
            {"", "normal"}, {"dimensions/minecraft/overworld", "normal"},
            {"DIM-1", "nether"}, {"dimensions/minecraft/the_nether", "nether"},
            {"DIM1", "the_end"}, {"dimensions/minecraft/the_end", "the_end"}
    };

    private static final String[] DIFFICULTIES = {"peaceful", "easy", "normal", "hard"};

    private WorldImporter() {
    }

    public static WorldSnapshot read(File worldDir, boolean pruneEmptyChunks) throws InvalidWorldException, IOException {
        for (String[] dimension : DIMENSIONS) {
            File folder = dimension[0].isEmpty() ? worldDir : new File(worldDir, dimension[0]);
            String[] regions = new File(folder, WorldSnapshot.REGION).list((dir, name) -> name.endsWith(".mca"));

            if (regions == null || regions.length == 0) {
                continue;
            }

            SlimePropertyMap properties = new SlimePropertyMap();
            properties.setValue(SlimeProperties.ENVIRONMENT, dimension[1]);
            Map<String, Object> extra = new LinkedHashMap<>();
            File levelFile = new File(worldDir, "level.dat");

            if (levelFile.isFile()) {
                readLevel(levelFile, properties, extra);
            }

            readGameRules(new File[]{folder, worldDir}, extra);

            extra.put(SlimeWorldImpl.PROPERTIES, properties.toMap());
            WorldSnapshot snapshot = new WorldFolder.Capture(folder).parse(-1, extra, pruneEmptyChunks);

            if (snapshot.getChunks(WorldSnapshot.REGION).isEmpty()) {
                throw invalid(worldDir, "reason.no-chunks");
            }

            return snapshot;
        }

        throw invalid(worldDir, "reason.no-regions");
    }

    private static InvalidWorldException invalid(File worldDir, String reason) {
        return new InvalidWorldException(worldDir, Messages.get(reason)) {
            @Override
            public String getMessage() {
                return Messages.get("reason.invalid-world", "folder", worldDir.getPath(), "reason", Messages.get(reason));
            }
        };
    }

    /**
     * Returns the size of the region files that would be imported, in bytes.
     */
    public static long getSize(File worldDir) {
        for (String[] dimension : DIMENSIONS) {
            File folder = dimension[0].isEmpty() ? worldDir : new File(worldDir, dimension[0]);
            File[] regions = new File(folder, WorldSnapshot.REGION).listFiles((dir, name) -> name.endsWith(".mca"));

            if (regions != null && regions.length > 0) {
                long size = 0;

                for (File region : regions) {
                    size += region.length();
                }

                return size;
            }
        }

        return 0;
    }

    private static Map<String, Object> readFile(File file) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (InputStream in = new GZIPInputStream(Files.newInputStream(file.toPath()))) {
            byte[] buffer = new byte[8192];
            int read;

            while ((read = in.read(buffer)) != -1) {
                bytes.write(buffer, 0, read);
            }
        }

        return Nbt.read(bytes.toByteArray());
    }

    /**
     * Reads the game rules of 26.1 and newer, which are inside their own file.
     */
    @SuppressWarnings("unchecked")
    private static void readGameRules(File[] folders, Map<String, Object> extra) throws IOException {
        for (File folder : folders) {
            File file = new File(folder, "data/minecraft/game_rules.dat");

            if (file.isFile()) {
                Map<String, Object> rules = Nbt.compound(readFile(file).get("data"));

                if (rules != null) {
                    Map<String, Object> state = (Map<String, Object>) extra.computeIfAbsent(SlimeWorldImpl.STATE, key -> new LinkedHashMap<String, Object>());
                    state.put("gameRules", convertGameRules(rules));
                    return;
                }
            }
        }
    }

    /**
     * Turns game rules into text. Since 1.21.11, they are stored as numbers, and their names have a namespace.
     */
    private static Map<String, Object> convertGameRules(Map<String, Object> gameRules) {
        Map<String, Object> rules = new LinkedHashMap<>();

        for (Map.Entry<String, Object> rule : gameRules.entrySet()) {
            String name = rule.getKey().startsWith("minecraft:") ? rule.getKey().substring("minecraft:".length()) : rule.getKey();
            Object value = rule.getValue();

            if (value instanceof Byte) {
                rules.put(name, String.valueOf((Byte) value != 0));
            } else if (value instanceof String || value instanceof Integer) {
                rules.put(name, value.toString());
            }
        }

        return rules;
    }

    private static void readLevel(File file, SlimePropertyMap properties, Map<String, Object> extra) throws IOException {
        Map<String, Object> data = Nbt.compound(readFile(file).get("Data"));

        if (data == null) {
            return;
        }

        Map<String, Object> spawn = Nbt.compound(data.get("spawn")); // 1.21.9+

        if (spawn != null && spawn.get("pos") instanceof int[]) {
            int[] position = (int[]) spawn.get("pos");
            setSpawn(properties, position[0], position[1], position[2]);
            setYaw(properties, spawn.get("yaw"));
        } else if (data.get("SpawnX") instanceof Integer) {
            setSpawn(properties, (Integer) data.get("SpawnX"), (Integer) data.get("SpawnY"), (Integer) data.get("SpawnZ"));
            setYaw(properties, data.get("SpawnAngle"));
        }

        if (data.get("Difficulty") instanceof Byte) {
            int number = (Byte) data.get("Difficulty");

            if (number >= 0 && number < DIFFICULTIES.length) {
                properties.setValue(SlimeProperties.DIFFICULTY, DIFFICULTIES[number]);
            }
        }

        Map<String, Object> difficulty = Nbt.compound(data.get("difficulty_settings")); // 26.1+

        if (difficulty != null && Arrays.asList(DIFFICULTIES).contains(difficulty.get("difficulty"))) {
            properties.setValue(SlimeProperties.DIFFICULTY, (String) difficulty.get("difficulty"));
        }

        Map<String, Object> gameRules = Nbt.compound(data.get(data.containsKey("game_rules") ? "game_rules" : "GameRules")); // 1.21.11+
        Map<String, Object> state = new LinkedHashMap<>();

        if (gameRules != null) {
            state.put("gameRules", convertGameRules(gameRules));
        }

        if (data.get("DayTime") instanceof Long) {
            state.put("time", data.get("DayTime"));
        }

        extra.put(SlimeWorldImpl.STATE, state);
    }

    private static void setYaw(SlimePropertyMap properties, Object yaw) {
        if (yaw instanceof Float) {
            properties.setValue(SlimeProperties.SPAWN_YAW, (Float) yaw);
        }
    }

    private static void setSpawn(SlimePropertyMap properties, int x, int y, int z) {
        properties.setValue(SlimeProperties.SPAWN_X, x);
        properties.setValue(SlimeProperties.SPAWN_Y, y);
        properties.setValue(SlimeProperties.SPAWN_Z, z);
    }
}
