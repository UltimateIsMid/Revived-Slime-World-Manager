package com.grinderwolf.swm.plugin.loaders;

import com.grinderwolf.swm.api.exceptions.UnknownWorldException;
import com.grinderwolf.swm.api.exceptions.WorldInUseException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.ScanParams;
import redis.clients.jedis.ScanResult;
import redis.clients.jedis.exceptions.JedisException;
import redis.clients.jedis.params.SetParams;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Stores worlds in Redis. World data is stored under the same keys as ASWM.
 */
public final class RedisLoader implements SlimeLoader, Closeable {

    private static final String DATA_PREFIX = "aswm_world_data_";
    private static final String LOCK_PREFIX = "rswm_world_lock_";

    /** Tells the locks of this server apart from the ones of others. */
    private final String owner = UUID.randomUUID().toString();
    private final JedisPool pool;
    private final LockKeeper locks;

    private interface Operation<T> {

        T run(Jedis jedis);
    }

    public RedisLoader(String uri, Logger logger) throws IOException {
        pool = new JedisPool(new JedisPoolConfig(), URI.create(uri));

        try {
            run(Jedis::ping);
        } catch (IOException ex) {
            pool.close();
            throw ex;
        }

        locks = new LockKeeper("Redis", logger, worldName -> run(jedis -> lock(jedis, worldName, false)));
    }

    private <T> T run(Operation<T> operation) throws IOException {
        try (Jedis jedis = pool.getResource()) {
            return operation.run(jedis);
        } catch (JedisException ex) {
            throw new IOException(ex);
        }
    }

    private static byte[] dataKey(String worldName) {
        return (DATA_PREFIX + worldName).getBytes(StandardCharsets.UTF_8);
    }

    private boolean lock(Jedis jedis, String worldName, boolean onlyIfFree) {
        SetParams params = SetParams.setParams().px(LockKeeper.MAX_LOCK_TIME);
        return jedis.set(LOCK_PREFIX + worldName, owner, onlyIfFree ? params.nx() : params) != null;
    }

    @Override
    public byte[] loadWorld(String worldName, boolean readOnly) throws UnknownWorldException, WorldInUseException, IOException {
        if (!worldExists(worldName)) {
            throw new UnknownWorldException(worldName);
        }

        if (!readOnly) {
            if (!run(jedis -> lock(jedis, worldName, true))) {
                throw new WorldInUseException(worldName);
            }

            locks.add(worldName);
        }

        byte[] data = run(jedis -> jedis.get(dataKey(worldName)));

        if (data == null) {
            throw new UnknownWorldException(worldName);
        }

        return data;
    }

    @Override
    public boolean worldExists(String worldName) throws IOException {
        return run(jedis -> jedis.exists(dataKey(worldName)));
    }

    @Override
    public List<String> listWorlds() throws IOException {
        return run(jedis -> {
            List<String> worlds = new ArrayList<>();
            ScanParams params = new ScanParams().match(DATA_PREFIX + "*").count(250);
            String cursor = ScanParams.SCAN_POINTER_START;

            do {
                ScanResult<String> result = jedis.scan(cursor, params);

                for (String key : result.getResult()) {
                    String worldName = key.substring(DATA_PREFIX.length());

                    if (!worlds.contains(worldName)) { // Redis can return a key more than once
                        worlds.add(worldName);
                    }
                }

                cursor = result.getCursor();
            } while (!cursor.equals(ScanParams.SCAN_POINTER_START));

            return worlds;
        });
    }

    @Override
    public void saveWorld(String worldName, byte[] serializedWorld, boolean lock) throws IOException {
        run(jedis -> {
            if (lock) {
                lock(jedis, worldName, false);
            }

            return jedis.set(dataKey(worldName), serializedWorld);
        });

        if (lock) {
            locks.add(worldName);
        }
    }

    @Override
    public void unlockWorld(String worldName) throws UnknownWorldException, IOException {
        locks.remove(worldName);
        run(jedis -> jedis.del(LOCK_PREFIX + worldName));

        if (!worldExists(worldName)) {
            throw new UnknownWorldException(worldName);
        }
    }

    @Override
    public boolean isWorldLocked(String worldName) throws UnknownWorldException, IOException {
        if (!worldExists(worldName)) {
            throw new UnknownWorldException(worldName);
        }

        return run(jedis -> jedis.exists(LOCK_PREFIX + worldName));
    }

    @Override
    public void deleteWorld(String worldName) throws UnknownWorldException, IOException {
        locks.remove(worldName);

        if (run(jedis -> {
            jedis.del(LOCK_PREFIX + worldName);
            return jedis.del(dataKey(worldName));
        }) == 0) {
            throw new UnknownWorldException(worldName);
        }
    }

    @Override
    public void close() {
        locks.close();
        pool.close();
    }
}
