package com.grinderwolf.swm.plugin.world;

import com.grinderwolf.swm.api.exceptions.InvalidWorldException;
import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import com.grinderwolf.swm.plugin.format.Nbt;
import com.grinderwolf.swm.plugin.format.WorldSnapshot;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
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

            extra.put(SlimeWorldImpl.PROPERTIES, properties.toMap());
            WorldSnapshot snapshot = new WorldFolder.Capture(folder).parse(-1, extra, pruneEmptyChunks);

            if (snapshot.getChunks(WorldSnapshot.REGION).isEmpty()) {
                throw new InvalidWorldException(worldDir, "It only contains empty chunks.");
            }

            return snapshot;
        }

        throw new InvalidWorldException(worldDir, "It does not contain any region files.");
    }

    private static void readLevel(File file, SlimePropertyMap properties, Map<String, Object> extra) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (InputStream in = new GZIPInputStream(Files.newInputStream(file.toPath()))) {
            byte[] buffer = new byte[8192];
            int read;

            while ((read = in.read(buffer)) != -1) {
                bytes.write(buffer, 0, read);
            }
        }

        Map<String, Object> data = Nbt.compound(Nbt.read(bytes.toByteArray()).get("Data"));

        if (data == null) {
            return;
        }

        Map<String, Object> spawn = Nbt.compound(data.get("spawn")); // 1.21.9+

        if (spawn != null && spawn.get("pos") instanceof int[]) {
            int[] position = (int[]) spawn.get("pos");
            setSpawn(properties, position[0], position[1], position[2]);
        } else if (data.get("SpawnX") instanceof Integer) {
            setSpawn(properties, (Integer) data.get("SpawnX"), (Integer) data.get("SpawnY"), (Integer) data.get("SpawnZ"));
        }

        Map<String, Object> gameRules = Nbt.compound(data.get("GameRules"));
        Map<String, Object> state = new LinkedHashMap<>();

        if (gameRules != null) {
            Map<String, Object> rules = new LinkedHashMap<>();

            for (Map.Entry<String, Object> rule : gameRules.entrySet()) {
                if (rule.getValue() instanceof String) {
                    rules.put(rule.getKey(), rule.getValue());
                }
            }

            state.put("gameRules", rules);
        }

        if (data.get("DayTime") instanceof Long) {
            state.put("time", data.get("DayTime"));
        }

        extra.put(SlimeWorldImpl.STATE, state);
    }

    private static void setSpawn(SlimePropertyMap properties, int x, int y, int z) {
        properties.setValue(SlimeProperties.SPAWN_X, x);
        properties.setValue(SlimeProperties.SPAWN_Y, y);
        properties.setValue(SlimeProperties.SPAWN_Z, z);
    }
}
