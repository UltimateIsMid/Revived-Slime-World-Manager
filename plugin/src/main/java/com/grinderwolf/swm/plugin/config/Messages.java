package com.grinderwolf.swm.plugin.config;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The contents of messages.yml. Everything that's missing in there is taken from the file inside the plugin.
 */
public final class Messages {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z]+)}");
    private static final Map<String, String> DEFAULTS;

    static {
        try (InputStream in = Messages.class.getResourceAsStream("/messages.yml")) {
            DEFAULTS = read(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static volatile Map<String, String> messages = DEFAULTS;

    private Messages() {
    }

    /**
     * Replaces all messages with the ones inside a file.
     */
    public static void load(File file) throws IOException, InvalidConfigurationException {
        try (Reader reader = new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
            Map<String, String> loaded = new HashMap<>(DEFAULTS);
            loaded.putAll(read(reader));
            messages = loaded;
        }
    }

    private static Map<String, String> read(Reader reader) throws IOException, InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.load(reader);
        Map<String, String> result = new HashMap<>();

        for (String key : config.getKeys(true)) {
            Object value = config.get(key);

            if (value instanceof List) { // Several lines
                result.put(key, String.join("\n", config.getStringList(key)));
            } else if (!config.isConfigurationSection(key)) {
                result.put(key, String.valueOf(value));
            }
        }

        return result;
    }

    static Map<String, String> getDefaults() {
        return DEFAULTS;
    }

    /**
     * Returns a message.
     *
     * @param placeholders the names of placeholders, each followed by its value.
     */
    public static String get(String key, Object... placeholders) {
        String message = messages.get(key);

        if (message == null) {
            return key;
        }

        // Colors come first, so that they can't be used inside of values
        Matcher matcher = PLACEHOLDER.matcher(ChatColor.translateAlternateColorCodes('&', message));
        StringBuffer result = new StringBuffer();

        while (matcher.find()) {
            String value = matcher.group();

            for (int i = 0; i + 1 < placeholders.length; i += 2) {
                if (placeholders[i].equals(matcher.group(1))) {
                    value = String.valueOf(placeholders[i + 1]);
                }
            }

            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }

        return matcher.appendTail(result).toString();
    }

    /**
     * Sends a message with the prefix, or nothing if the message is empty.
     */
    public static void send(CommandSender sender, String key, Object... placeholders) {
        sendText(sender, get(key, placeholders));
    }

    /**
     * Sends something returned by {@link #get(String, Object...)} with the prefix, or nothing if it's empty.
     */
    public static void sendText(CommandSender sender, String text) {
        if (!text.isEmpty()) {
            sendLines(sender, get("prefix") + text);
        }
    }

    /**
     * Sends a message without the prefix, or nothing if the message is empty.
     */
    public static void sendLine(CommandSender sender, String key, Object... placeholders) {
        String text = get(key, placeholders);

        if (!text.isEmpty()) {
            sendLines(sender, text);
        }
    }

    private static void sendLines(CommandSender sender, String text) {
        for (String line : text.split("\n")) {
            sender.sendMessage(line);
        }
    }
}
