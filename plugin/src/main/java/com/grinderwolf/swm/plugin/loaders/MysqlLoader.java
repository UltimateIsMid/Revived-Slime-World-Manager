package com.grinderwolf.swm.plugin.loaders;

import com.grinderwolf.swm.api.exceptions.UnknownWorldException;
import com.grinderwolf.swm.api.exceptions.WorldInUseException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.Closeable;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Stores worlds in a MySQL or MariaDB database, using the same tables as SWM and ASWM.
 */
public final class MysqlLoader implements SlimeLoader, Closeable {

    private static final int DATABASE_VERSION = 2;

    private static final String CREATE_VERSION_TABLE = "CREATE TABLE IF NOT EXISTS `database_version` (`id` INT NOT NULL AUTO_INCREMENT, "
            + "`version` INT(11), PRIMARY KEY(id))";
    private static final String CREATE_WORLDS_TABLE = "CREATE TABLE IF NOT EXISTS `worlds` (`id` INT NOT NULL AUTO_INCREMENT, "
            + "`name` VARCHAR(255) UNIQUE, `world` LONGBLOB, `locked` BIGINT NOT NULL DEFAULT 0, PRIMARY KEY(id))";
    private static final String UPDATE_LOCK_COLUMN = "ALTER TABLE `worlds` MODIFY COLUMN `locked` BIGINT NOT NULL DEFAULT 0"; // Since v1
    private static final String UPDATE_WORLD_COLUMN = "ALTER TABLE `worlds` MODIFY COLUMN `world` LONGBLOB"; // Since v2, was limited to 16 MiB

    private final HikariDataSource source;
    private final LockKeeper locks;

    public MysqlLoader(String url, String username, String password, Logger logger) throws SQLException {
        HikariConfig config = new HikariConfig();
        config.setDriverClassName(org.mariadb.jdbc.Driver.class.getName());
        config.setJdbcUrl(url.replaceFirst("^jdbc:mysql:", "jdbc:mariadb:"));
        config.setUsername(username);
        config.setPassword(password);
        config.setPoolName("RSWM MySQL");
        config.setMaximumPoolSize(5);
        config.setMinimumIdle(1);

        source = new HikariDataSource(config);

        try {
            updateTables();
        } catch (SQLException ex) {
            source.close();
            throw ex;
        }

        locks = new LockKeeper("MySQL", logger, this::refreshLock);
    }

    private void updateTables() throws SQLException {
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(CREATE_WORLDS_TABLE);
            statement.execute(CREATE_VERSION_TABLE);
            int version;

            try (ResultSet result = statement.executeQuery("SELECT `version` FROM `database_version` WHERE `id` = 1")) {
                version = result.next() ? result.getInt(1) : 0;
            }

            if (version > DATABASE_VERSION) {
                throw new SQLException("The database was created by a newer version of the plugin (v" + version + ")");
            }

            if (version < DATABASE_VERSION) {
                statement.execute(UPDATE_LOCK_COLUMN);
                statement.execute(UPDATE_WORLD_COLUMN);
                statement.execute("INSERT INTO `database_version` (`id`, `version`) VALUES (1, " + DATABASE_VERSION
                        + ") ON DUPLICATE KEY UPDATE `version` = " + DATABASE_VERSION);
            }
        }
    }

    private int update(String query, Object... parameters) throws IOException {
        try (Connection connection = source.getConnection(); PreparedStatement statement = connection.prepareStatement(query)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }

            return statement.executeUpdate();
        } catch (SQLException ex) {
            throw new IOException(ex);
        }
    }

    private void refreshLock(String worldName) throws IOException {
        update("UPDATE `worlds` SET `locked` = ? WHERE `name` = ?", System.currentTimeMillis(), worldName);
    }

    @Override
    public byte[] loadWorld(String worldName, boolean readOnly) throws UnknownWorldException, WorldInUseException, IOException {
        if (!readOnly) {
            long now = System.currentTimeMillis();

            // Checking and locking in a single query makes sure two servers can't get the same lock
            if (update("UPDATE `worlds` SET `locked` = ? WHERE `name` = ? AND `locked` < ?", now, worldName, now - LockKeeper.MAX_LOCK_TIME) == 0) {
                if (!worldExists(worldName)) {
                    throw new UnknownWorldException(worldName);
                }

                throw new WorldInUseException(worldName);
            }

            locks.add(worldName);
        }

        try (Connection connection = source.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT `world` FROM `worlds` WHERE `name` = ?")) {
            statement.setString(1, worldName);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new UnknownWorldException(worldName);
                }

                return result.getBytes(1);
            }
        } catch (SQLException ex) {
            if (!readOnly) {
                unlockWorld(worldName);
            }

            throw new IOException(ex);
        }
    }

    @Override
    public boolean worldExists(String worldName) throws IOException {
        return getLock(worldName) != null;
    }

    private Long getLock(String worldName) throws IOException {
        try (Connection connection = source.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT `locked` FROM `worlds` WHERE `name` = ?")) {
            statement.setString(1, worldName);

            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? (Long) result.getLong(1) : null;
            }
        } catch (SQLException ex) {
            throw new IOException(ex);
        }
    }

    @Override
    public List<String> listWorlds() throws IOException {
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT `name` FROM `worlds`")) {
            List<String> worlds = new ArrayList<>();

            while (result.next()) {
                worlds.add(result.getString(1));
            }

            return worlds;
        } catch (SQLException ex) {
            throw new IOException(ex);
        }
    }

    @Override
    public void saveWorld(String worldName, byte[] serializedWorld, boolean lock) throws IOException {
        long locked = lock ? System.currentTimeMillis() : 0L;
        update("INSERT INTO `worlds` (`name`, `world`, `locked`) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE `world` = VALUES(`world`)"
                + (lock ? ", `locked` = VALUES(`locked`)" : ""), worldName, serializedWorld, locked);

        if (lock) {
            locks.add(worldName);
        }
    }

    @Override
    public void unlockWorld(String worldName) throws UnknownWorldException, IOException {
        locks.remove(worldName);

        if (update("UPDATE `worlds` SET `locked` = 0 WHERE `name` = ?", worldName) == 0 && !worldExists(worldName)) {
            throw new UnknownWorldException(worldName);
        }
    }

    @Override
    public boolean isWorldLocked(String worldName) throws UnknownWorldException, IOException {
        Long lock = getLock(worldName);

        if (lock == null) {
            throw new UnknownWorldException(worldName);
        }

        return locks.contains(worldName) || System.currentTimeMillis() - lock <= LockKeeper.MAX_LOCK_TIME;
    }

    @Override
    public void deleteWorld(String worldName) throws UnknownWorldException, IOException {
        locks.remove(worldName);

        if (update("DELETE FROM `worlds` WHERE `name` = ?", worldName) == 0) {
            throw new UnknownWorldException(worldName);
        }
    }

    @Override
    public void close() {
        locks.close();
        source.close();
    }
}
