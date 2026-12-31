package com.grinderwolf.swm.plugin.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class MessagesTest {

    private static void load(File folder, String text) throws Exception {
        File file = new File(folder, "messages.yml");
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        Messages.load(file);
    }

    @AfterEach
    void reset(@TempDir File folder) throws Exception {
        load(folder, "");
    }

    private static String readSources() throws Exception {
        StringBuilder text = new StringBuilder();

        try (Stream<Path> files = Files.walk(Paths.get("src/main/java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).collect(Collectors.toList())) {
                text.append(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            }
        }

        return text.toString();
    }

    /**
     * Every message is used, every used message exists, and all placeholders are filled in.
     */
    @Test
    void matchesTheCode() throws Exception {
        String code = readSources();
        Set<String> used = new HashSet<>();
        Matcher literal = Pattern.compile("\"([a-z-]+(?:\\.[a-z-]+)*)\"").matcher(code);

        while (literal.find()) {
            used.add(literal.group(1));
        }

        Set<String> unused = new TreeSet<>(Messages.getDefaults().keySet());
        unused.removeIf(key -> used.contains(key) || key.startsWith("commands."));
        assertEquals("[]", unused.toString(), "Unused messages");

        // Each call ends with a semicolon, and none of the texts inside of it contains one
        Matcher call = Pattern.compile("(?:Messages\\.(?:get|send|sendLine)|new (?:Command|Conflict)Exception)\\(([^;]*);").matcher(code);
        Set<String> problems = new TreeSet<>();
        int calls = 0;

        while (call.find()) {
            Matcher key = Pattern.compile("^(?:sender, )?(?:[^\",]*\\? )?\"([a-z.-]+)\"(?: : \"([a-z.-]+)\")?").matcher(call.group(1));

            if (!key.find() || key.group(1).equals("commands.")) {
                continue;
            }

            for (String name : new String[]{key.group(1), key.group(2)}) {
                if (name == null) {
                    continue;
                }

                calls++;
                String message = Messages.getDefaults().get(name);

                if (message == null) {
                    problems.add(name + " does not exist");
                    continue;
                }

                Matcher placeholder = Pattern.compile("\\{([a-z]+)}").matcher(message);

                while (placeholder.find()) {
                    boolean conflict = call.group().startsWith("new ConflictException") && placeholder.group(1).equals("folder");

                    if (!conflict && !call.group(1).contains("\"" + placeholder.group(1) + "\", ")) {
                        problems.add(name + " needs " + placeholder.group());
                    }
                }
            }
        }

        assertEquals("[]", problems.toString());
        assertTrue(calls > 80, "Only found " + calls);

        Matcher command = Pattern.compile("register\\(\"([a-z-]+)\"").matcher(code);
        int commands = 0;

        while (command.find()) {
            commands++;
            assertTrue(Messages.getDefaults().containsKey("commands." + command.group(1) + ".arguments"), command.group(1));
            assertTrue(Messages.getDefaults().containsKey("commands." + command.group(1) + ".description"), command.group(1));
        }

        assertEquals(22, commands);
    }

    @Test
    void changedMessages(@TempDir File folder) throws Exception {
        load(folder, "prefix: ''\nunload:\n  done: '&eWelt {world} ist zu \u00e4\u00f6 {world} {unknown}'\nsave:\n  done: ['&aone', 'two {world}']\n");
        assertEquals("\u00a7eWelt a ist zu \u00e4\u00f6 a {unknown}", Messages.get("unload.done", "world", "a"));
        assertEquals("\u00a7aone\ntwo x", Messages.get("save.done", "world", "x"));
        assertEquals("", Messages.get("prefix"));
        // Values are not changed, no matter what they look like
        assertEquals("\u00a7cThere are players inside world &c$1{world}\\ that couldn't be teleported out of it.",
                Messages.get("error.players-inside", "world", "&c$1{world}\\"));
        // Missing ones are still there, and broken files change nothing
        assertEquals("\u00a7aWorld a deleted.", Messages.get("delete.done", "world", "a"));
        assertThrows(Exception.class, () -> load(folder, "a: [b\nc: '"));
        assertEquals("", Messages.get("prefix"));
    }
}
