package com.grinderwolf.swm.plugin.loaders;

import com.grinderwolf.swm.api.loaders.SlimeLoader;
import org.bukkit.configuration.ConfigurationSection;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * All the available data sources by their name.
 */
public final class Loaders {

    private final Map<String, SlimeLoader> loaders = new ConcurrentHashMap<>();
    private final Logger logger;

    private interface Factory {

        SlimeLoader create() throws Exception;
    }

    public Loaders(ConfigurationSection config, Logger logger) {
        this.logger = logger;
        connect("file", () -> new FileLoader(new File(config.getString("file.path", "slime_worlds"))));

        if (config.getBoolean("mysql.enabled")) {
            connect("mysql", () -> new MysqlLoader(getMysqlUrl(config), config.getString("mysql.username", ""),
                    config.getString("mysql.password", ""), logger));
        }

        if (config.getBoolean("mongodb.enabled")) {
            connect("mongodb", () -> new MongoLoader(getMongoUri(config), config.getString("mongodb.database", "slimeworldmanager"),
                    config.getString("mongodb.collection", "worlds"), logger));
        }

        if (config.getBoolean("redis.enabled")) {
            connect("redis", () -> new RedisLoader(config.getString("redis.uri", "redis://127.0.0.1:6379/0"), logger));
        }
    }

    private void connect(String name, Factory factory) {
        try {
            register(name, factory.create());
        } catch (Exception ex) {
            logger.log(Level.SEVERE, "Failed to set up the " + name + " data source, so worlds inside it can't be used", ex);
        }
    }

    private static String getMysqlUrl(ConfigurationSection config) {
        String url = config.getString("mysql.sqlUrl", "");

        if (url.isEmpty()) {
            url = "jdbc:mariadb://{host}:{port}/{database}?useSsl={usessl}&allowPublicKeyRetrieval=true";
        }

        // ASWM's configuration file has these placeholders in it
        return url.replace("{host}", config.getString("mysql.host", "127.0.0.1"))
                .replace("{port}", String.valueOf(config.getInt("mysql.port", 3306)))
                .replace("{database}", config.getString("mysql.database", "slimeworldmanager"))
                .replace("{usessl}", String.valueOf(config.getBoolean("mysql.usessl")));
    }

    private static String getMongoUri(ConfigurationSection config) throws UnsupportedEncodingException {
        String uri = config.getString("mongodb.uri", "");

        if (!uri.isEmpty()) {
            return uri;
        }

        String username = config.getString("mongodb.username", "");
        String password = config.getString("mongodb.password", "");
        String auth = config.getString("mongodb.auth", "");
        String credentials = username.isEmpty() || password.isEmpty() ? "" : encode(username) + ":" + encode(password) + "@";

        return "mongodb://" + credentials + config.getString("mongodb.host", "127.0.0.1") + ":" + config.getInt("mongodb.port", 27017)
                + "/" + (auth.isEmpty() || credentials.isEmpty() ? "" : "?authSource=" + encode(auth));
    }

    private static String encode(String value) throws UnsupportedEncodingException {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
    }

    public void register(String name, SlimeLoader loader) {
        if (loaders.putIfAbsent(name, loader) != null) {
            throw new IllegalArgumentException("Data source " + name + " already has a declared loader!");
        }
    }

    public SlimeLoader get(String name) {
        return loaders.get(name);
    }

    public String getName(SlimeLoader loader) {
        for (Map.Entry<String, SlimeLoader> entry : loaders.entrySet()) {
            if (entry.getValue() == loader) {
                return entry.getKey();
            }
        }

        return null;
    }

    public Set<String> getNames() {
        return Collections.unmodifiableSet(loaders.keySet());
    }

    public void close() {
        for (SlimeLoader loader : loaders.values()) {
            if (loader instanceof Closeable) {
                try {
                    ((Closeable) loader).close();
                } catch (IOException | RuntimeException ex) {
                    logger.log(Level.WARNING, "Failed to close data source " + getName(loader), ex);
                }
            }
        }

        loaders.clear();
    }
}
