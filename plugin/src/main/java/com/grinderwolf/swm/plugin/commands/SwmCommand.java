package com.grinderwolf.swm.plugin.commands;

import com.grinderwolf.swm.api.exceptions.SlimeException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import com.grinderwolf.swm.api.world.SlimeWorld;
import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimeProperty;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import com.grinderwolf.swm.plugin.SWMPlugin;
import com.grinderwolf.swm.plugin.config.Messages;
import com.grinderwolf.swm.plugin.config.WorldData;
import com.grinderwolf.swm.plugin.server.GameRules;
import com.grinderwolf.swm.plugin.server.SpawnPoints;
import com.grinderwolf.swm.plugin.server.VoidGenerators;
import com.grinderwolf.swm.plugin.world.SlimeWorldImpl;
import com.grinderwolf.swm.plugin.world.WorldImporter;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * The /swm command.
 */
public final class SwmCommand implements TabExecutor {

    private static final int PAGE_SIZE = 8;
    private static final long CONFIRMATION_TIME = 15_000L;
    /** Worlds with more than this many bytes of region files need to be confirmed before they're imported. */
    private static final long BIG_WORLD = 50L * 1024 * 1024;
    private static final String UNSET = "unset";

    /** Tells the user what they did wrong. */
    private static final class CommandException extends RuntimeException {

        /**
         * @param key which message to send.
         */
        private CommandException(String key, Object... placeholders) {
            super(Messages.get(key, placeholders), null, false, false);
        }
    }

    private interface Action {

        void run(CommandSender sender, String[] args) throws Exception;
    }

    private static final class Subcommand {

        private final String name;
        private final String permission;
        private final int minArgs;
        private final Action action;
        /** What to suggest for each argument, depending on all arguments typed so far. */
        private final List<Function<String[], Collection<String>>> completions;

        private Subcommand(String name, String permission, int minArgs, Action action,
                           List<Function<String[], Collection<String>>> completions) {
            this.name = name;
            this.permission = permission;
            this.minArgs = minArgs;
            this.action = action;
            this.completions = completions;
        }

        private String getUsage() {
            return (name + " " + Messages.get("commands." + name + ".arguments")).trim();
        }

        private boolean isAllowed(CommandSender sender) {
            return permission == null || sender.hasPermission(permission);
        }
    }

    private final SWMPlugin plugin;
    private final Map<String, Subcommand> subcommands = new LinkedHashMap<>();
    /** Worlds that currently have something done to them. */
    private final Set<String> busyWorlds = ConcurrentHashMap.newKeySet();
    /** The last command of each sender that has to be used twice, and when. */
    private final Map<String, Object[]> confirmations = new LinkedHashMap<>();

    public SwmCommand(SWMPlugin plugin) {
        this.plugin = plugin;
        Function<String[], Collection<String>> configured = args -> plugin.getWorldsConfig().getWorlds();
        Function<String[], Collection<String>> loaded = args -> getBukkitWorldNames();
        Function<String[], Collection<String>> resettable = args -> getResettableWorldNames();
        Function<String[], Collection<String>> sources = args -> plugin.getLoaders().getNames();
        Function<String[], Collection<String>> none = args -> Collections.emptyList();

        register("help", null, 0, this::help);
        register("version", null, 0, this::version);
        register("reload", "swm.reload", 0, this::reload);
        register("goto", "swm.goto", 1, this::goTo, loaded, args -> getPlayerNames());
        register("list", "swm.worldlist", 0, this::list, args -> Collections.singletonList("slime"));
        register("dslist", "swm.dslist", 1, this::listSource, sources);
        register("create", "swm.createworld", 2, this::create, none, sources,
                args -> WorldData.getSuggestions("environment"), args -> getBiomeNames());
        register("add", "swm.addworld", 2, this::add, none, sources);
        register("import", "swm.importworld", 2, this::importWorld, none, sources);
        register("load", "swm.loadworld", 1, this::load, configured);
        register("load-template", "swm.loadworld.template", 2, this::loadTemplate, configured);
        register("clone", "swm.cloneworld", 2, this::cloneWorld, configured, none, sources);
        register("unload", "swm.unloadworld", 1, this::unload, loaded);
        register("save", "swm.saveworld", 1, this::save, loaded);
        register("reset", "swm.reset", 1, this::reset, resettable);
        register("rename", "swm.rename", 2, this::rename, configured);
        register("migrate", "swm.migrate", 2, this::migrate, configured, sources);
        register("setspawn", "swm.setspawn", 1, this::setSpawn, loaded);
        register("settings", "swm.settings", 1, this::settings, configured);
        register("set", "swm.set", 3, this::set, configured,
                args -> WorldData.SETTINGS, SwmCommand::getSettingSuggestions);
        register("gamerule", "swm.gamerule", 1, this::gameRule, configured,
                args -> GameRules.getAll(Bukkit.getWorlds().get(0)).keySet(), args -> Arrays.asList("true", "false", UNSET));
        register("delete", "swm.deleteworld", 1, this::delete, configured, sources);
    }

    @SafeVarargs
    private final void register(String name, String permission, int minArgs, Action action,
                                Function<String[], Collection<String>>... completions) {
        subcommands.put(name, new Subcommand(name, permission, minArgs, action, Arrays.asList(completions)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Subcommand subcommand = subcommands.get(args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT));

        if (subcommand == null) {
            Messages.send(sender, "error.unknown-command");
            return true;
        }

        if (!subcommand.isAllowed(sender)) {
            Messages.send(sender, "error.no-permission");
            return true;
        }

        String[] arguments = args.length == 0 ? args : Arrays.copyOfRange(args, 1, args.length);

        if (arguments.length < subcommand.minArgs) {
            Messages.send(sender, "error.usage", "usage", "/swm " + subcommand.getUsage());
            return true;
        }

        try {
            subcommand.action.run(sender, arguments);
        } catch (CommandException ex) {
            Messages.sendText(sender, ex.getMessage());
        } catch (Exception ex) {
            fail(sender, Messages.get("problem.unexpected"), ex);
        }

        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> result = new ArrayList<>();
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);

        if (args.length == 1) {
            for (Map.Entry<String, Subcommand> entry : subcommands.entrySet()) {
                if (entry.getKey().startsWith(typed) && entry.getValue().isAllowed(sender)) {
                    result.add(entry.getKey());
                }
            }

            return result;
        }

        Subcommand subcommand = subcommands.get(args[0].toLowerCase(Locale.ROOT));

        if (subcommand != null && subcommand.isAllowed(sender) && args.length - 2 < subcommand.completions.size()) {
            for (String suggestion : subcommand.completions.get(args.length - 2).apply(Arrays.copyOfRange(args, 1, args.length))) {
                if (suggestion.toLowerCase(Locale.ROOT).startsWith(typed)) {
                    result.add(suggestion);
                }
            }
        }

        return result;
    }

    // Helpers

    private static List<String> getBukkitWorldNames() {
        List<String> names = new ArrayList<>();

        for (World world : Bukkit.getWorlds()) {
            names.add(world.getName());
        }

        return names;
    }

    private static List<String> getPlayerNames() {
        List<String> names = new ArrayList<>();

        for (Player player : Bukkit.getOnlinePlayers()) {
            names.add(player.getName());
        }

        return names;
    }

    private List<String> getResettableWorldNames() {
        List<String> names = new ArrayList<>();

        for (SlimeWorld world : plugin.getLoadedWorlds()) {
            if (world.isReadOnly()) {
                names.add(world.getName());
            }
        }

        return names;
    }

    private static List<String> getBiomeNames() {
        List<String> names = new ArrayList<>();

        for (String biome : VoidGenerators.getBiomes()) {
            names.add(biome.startsWith("minecraft:") ? biome.substring("minecraft:".length()) : biome);
        }

        return names;
    }

    private static Collection<String> getSettingSuggestions(String[] args) {
        String setting = findSetting(args[1]);
        return setting == null ? Collections.<String>emptyList() : setting.equals("defaultBiome") ? getBiomeNames() : WorldData.getSuggestions(setting);
    }

    private static String findSetting(String name) {
        for (String setting : WorldData.SETTINGS) {
            if (setting.equalsIgnoreCase(name)) {
                return setting;
            }
        }

        return null;
    }

    private static String requireBiome(String name) {
        String biome = VoidGenerators.findBiome(name);

        if (biome == null) {
            throw new CommandException("error.unknown-biome", "biome", name);
        }

        return biome;
    }

    private void fail(CommandSender sender, String problem, Throwable ex) {
        Messages.send(sender, "error.failed", "problem", problem, "reason", SWMPlugin.describe(ex));

        Throwable cause = ex;

        while (cause.getCause() != null && !(cause instanceof SlimeException)) {
            cause = cause.getCause();
        }

        if (!(cause instanceof SlimeException) && !(cause instanceof IllegalArgumentException)) {
            plugin.getLogger().log(Level.SEVERE, ChatColor.stripColor(problem), ex);
        }
    }

    private SlimeLoader getLoader(String source) {
        SlimeLoader loader = plugin.getLoader(source);

        if (loader == null) {
            throw new CommandException("error.unknown-source", "source", source, "sources", String.join(", ", plugin.getLoaders().getNames()));
        }

        return loader;
    }

    private WorldData getConfig(String worldName) {
        WorldData data = plugin.getWorldsConfig().get(worldName);

        if (data == null) {
            throw new CommandException("error.not-configured", "world", worldName);
        }

        return data;
    }

    /**
     * Returns whether the sender used the same command a moment ago. If not, they have to use it again.
     */
    private boolean confirm(CommandSender sender, String... command) {
        String confirmation = String.join(" ", command);
        Object[] previous = confirmations.remove(sender.getName());

        if (previous != null && previous[0].equals(confirmation) && System.currentTimeMillis() - (Long) previous[1] <= CONFIRMATION_TIME) {
            return true;
        }

        confirmations.put(sender.getName(), new Object[]{confirmation, System.currentTimeMillis()});
        return false;
    }

    private static void requireNotLoaded(String worldName) {
        if (Bukkit.getWorld(worldName) != null) {
            throw new CommandException("error.already-loaded", "world", worldName);
        }
    }

    /**
     * Shows the outcome of something that's done in the background on the main thread,
     * and makes sure only one thing at a time is done to a world.
     */
    private <T> void track(CommandSender sender, String worldName, String failure, Supplier<CompletableFuture<T>> action, Consumer<T> onSuccess) {
        String key = worldName.toLowerCase(Locale.ROOT);

        if (!busyWorlds.add(key)) {
            throw new CommandException("error.busy", "world", worldName);
        }

        CompletableFuture<T> future;

        try {
            future = action.get();
        } catch (RuntimeException ex) {
            busyWorlds.remove(key);
            throw ex;
        }

        future.whenComplete((result, ex) -> {
            Runnable finish = () -> {
                busyWorlds.remove(key);

                if (ex != null) {
                    fail(sender, failure, ex);
                } else {
                    onSuccess.accept(result);
                }
            };

            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, finish);
            }
        });
    }

    private CompletableFuture<Void> async(Action action) {
        CompletableFuture<Void> future = new CompletableFuture<>();

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                action.run(null, null);
                future.complete(null);
            } catch (Throwable ex) {
                future.completeExceptionally(ex);
            }
        });

        return future;
    }

    /**
     * Generates a world, and releases it again if that does not work.
     */
    private CompletableFuture<World> generate(SlimeWorld world) {
        return plugin.asyncGenerateWorld(world).handle((result, ex) -> {
            if (ex != null || !result.isPresent()) {
                plugin.getWorldManager().release((SlimeWorldImpl) world);
                throw ex == null ? new IllegalArgumentException(Messages.get("reason.cancelled"))
                        : ex instanceof RuntimeException ? (RuntimeException) ex : new IllegalStateException(ex);
            }

            return result.get();
        });
    }

    /**
     * Generates a world that was just stored for the first time, and removes it again if that does not work.
     */
    private CompletableFuture<World> generateNew(SlimeWorld world) {
        return generate(world).whenComplete((result, ex) -> {
            if (ex != null) {
                try {
                    world.getLoader().deleteWorld(world.getName());
                } catch (IOException | SlimeException deletionEx) {
                    plugin.getLogger().log(Level.WARNING, "Failed to delete world " + world.getName(), deletionEx);
                }
            }
        });
    }

    private static SlimeWorld require(Optional<SlimeWorld> world) {
        return world.orElseThrow(() -> new IllegalArgumentException(Messages.get("reason.cancelled")));
    }

    /**
     * Moves all players out of a world that is about to be unloaded.
     */
    private static void evacuate(World world) {
        World main = Bukkit.getWorlds().get(0);

        if (main.equals(world)) {
            throw new CommandException("error.main-world");
        }

        for (Player player : new ArrayList<>(world.getPlayers())) {
            player.teleport(main.getSpawnLocation().add(0.5, 0, 0.5));
        }

        if (!world.getPlayers().isEmpty()) {
            throw new CommandException("error.players-inside", "world", world.getName());
        }
    }

    private static <T> void sendPage(CommandSender sender, String title, List<String> lines, String[] args, int pageIndex) {
        int pages = Math.max(1, (lines.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = 1;

        if (args.length > pageIndex) {
            try {
                page = Integer.parseInt(args[pageIndex]);
            } catch (NumberFormatException ex) {
                page = 0;
            }
        }

        if (page < 1 || page > pages) {
            throw new CommandException("list.no-page", "pages", pages);
        }

        Messages.send(sender, "list.header", "title", title, "count", lines.size(), "page", page, "pages", pages);

        for (String line : lines.subList((page - 1) * PAGE_SIZE, Math.min(lines.size(), page * PAGE_SIZE))) {
            if (!line.isEmpty()) {
                sender.sendMessage(line);
            }
        }
    }

    // Commands

    private void help(CommandSender sender, String[] args) {
        Messages.send(sender, "help.title");

        for (Subcommand subcommand : subcommands.values()) {
            if (subcommand.isAllowed(sender)) {
                Messages.sendLine(sender, "help.line", "usage", subcommand.getUsage(),
                        "description", Messages.get("commands." + subcommand.name + ".description"));
            }
        }
    }

    private void version(CommandSender sender, String[] args) {
        Messages.send(sender, "version", "version", plugin.getDescription().getVersion(), "server", Bukkit.getBukkitVersion());
    }

    private void reload(CommandSender sender, String[] args) {
        try {
            plugin.reloadConfigs();
            plugin.reloadMessages();
            Messages.send(sender, "reload.done");
        } catch (IOException | InvalidConfigurationException ex) {
            Messages.send(sender, "reload.failed", "reason", ex.getMessage());
        }
    }

    private void goTo(CommandSender sender, String[] args) {
        World world = Bukkit.getWorld(args[0]);

        if (world == null) {
            throw new CommandException("error.not-loaded", "world", args[0]);
        }

        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : sender instanceof Player ? (Player) sender : null;

        if (target == null) {
            throw args.length > 1 ? new CommandException("goto.not-online", "player", args[1]) : new CommandException("goto.which-player");
        }

        if (target.teleport(SpawnPoints.get(world, plugin.getWorldManager().getActiveWorld(world.getName())))) {
            Messages.send(sender, "goto.done", "player", target.getName(), "world", world.getName());
        } else {
            Messages.send(sender, "goto.failed", "player", target.getName());
        }
    }

    private void list(CommandSender sender, String[] args) {
        boolean onlySlime = args.length > 0 && args[0].equalsIgnoreCase("slime");
        List<String> lines = new ArrayList<>();

        for (World world : Bukkit.getWorlds()) {
            SlimeWorldImpl slimeWorld = plugin.getWorldManager().getActiveWorld(world.getName());

            if (slimeWorld != null) {
                String source = plugin.getLoaderName(slimeWorld.getLoader());
                String key = source == null ? "list.slime-world-temporary" : slimeWorld.isReadOnly() ? "list.slime-world-read-only" : "list.slime-world";
                lines.add(Messages.get(key, "world", world.getName(), "source", source));
            } else if (!onlySlime) {
                lines.add(Messages.get("list.world", "world", world.getName()));
            }
        }

        sendPage(sender, Messages.get(onlySlime ? "list.title-slime" : "list.title"), lines, args, onlySlime ? 1 : 0);
    }

    private void listSource(CommandSender sender, String[] args) {
        SlimeLoader loader = getLoader(args[0]);
        List<String> names = new ArrayList<>();

        async((s, a) -> names.addAll(loader.listWorlds())).whenComplete((result, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (ex != null) {
                fail(sender, Messages.get("problem.list", "source", args[0]), ex);
                return;
            }

            Collections.sort(names);
            List<String> lines = new ArrayList<>();

            for (String name : names) {
                lines.add(Messages.get(Bukkit.getWorld(name) == null ? "list.stored-world" : "list.stored-world-loaded", "world", name));
            }

            try {
                sendPage(sender, Messages.get("list.title-source", "source", args[0]), lines, args, 1);
            } catch (CommandException commandException) {
                Messages.sendText(sender, commandException.getMessage());
            }
        }));
    }

    private void create(CommandSender sender, String[] args) {
        String worldName = args[0];
        SlimeWorldImpl.checkName(worldName);
        requireNotLoaded(worldName);

        if (plugin.getWorldsConfig().get(worldName) != null) {
            throw new CommandException("error.already-configured", "world", worldName);
        }

        SlimeLoader loader = getLoader(args[1]);
        WorldData data = new WorldData();
        data.setDataSource(args[1]);
        data.setSpawn(0.5, 64, 0.5, 0);

        if (args.length > 2) {
            data.setEnvironment(args[2].toLowerCase(Locale.ROOT));
        }

        if (args.length > 3) {
            data.setDefaultBiome(requireBiome(args[3]));
        }

        SlimePropertyMap properties = data.toPropertyMap();
        Messages.send(sender, "create.start", "world", worldName);

        track(sender, worldName, Messages.get("problem.create", "world", worldName),
                () -> plugin.asyncCreateEmptyWorld(loader, worldName, false, properties).thenCompose(world -> generateNew(require(world))), world -> {
                    // Something to stand on
                    world.getBlockAt(0, 63, 0).setType(Material.BEDROCK);

                    try {
                        plugin.getWorldsConfig().set(worldName, data);
                        Messages.send(sender, "create.done", "world", worldName);
                    } catch (IOException ex) {
                        fail(sender, Messages.get("problem.create-config"), ex);
                    }
                });
    }

    private void importWorld(CommandSender sender, String[] args) {
        File directory = new File(args[0]);
        SlimeLoader loader = getLoader(args[1]);
        String worldName = args.length > 2 ? args[2] : directory.getName();
        SlimeWorldImpl.checkName(worldName);
        long size = WorldImporter.getSize(directory);

        if (size > BIG_WORLD && !confirm(sender, "import", args[0], args[1], worldName)) {
            Messages.send(sender, "import.too-big", "size", size / 1024 / 1024);
            return;
        }

        Messages.send(sender, "import.start", "folder", directory.getName());
        long start = System.currentTimeMillis();
        SlimeWorld[] imported = new SlimeWorld[1];

        track(sender, worldName, Messages.get("problem.import", "folder", directory.getName()),
                () -> plugin.asyncImportWorld(directory, worldName, loader).thenCompose(result ->
                        async((s, a) -> imported[0] = readTemplate(loader, worldName, new SlimePropertyMap()))), result -> {
                    Messages.send(sender, "import.done", "world", worldName, "time", System.currentTimeMillis() - start);
                    WorldData existing = plugin.getWorldsConfig().get(worldName);

                    if (existing == null) {
                        register(sender, worldName, new WorldData(args[1], imported[0].getPropertyMap()));
                    } else if (!existing.getDataSource().equals(args[1])) {
                        Messages.send(sender, "import.other-source", "source", existing.getDataSource());
                    }

                    if (new File(Bukkit.getWorldContainer(), worldName).exists()) {
                        Messages.send(sender, "import.same-folder");
                    }
                });
    }

    /**
     * Adds a world that is stored, but not loaded, to worlds.yml.
     */
    private void register(CommandSender sender, String worldName, WorldData data) {
        try {
            plugin.getWorldsConfig().set(worldName, data);
            Messages.send(sender, "add.done", "world", worldName);
        } catch (IOException ex) {
            fail(sender, Messages.get("problem.add-config"), ex);
        }
    }

    private void add(CommandSender sender, String[] args) {
        String worldName = args[0];
        SlimeWorldImpl.checkName(worldName);
        SlimeLoader loader = getLoader(args[1]);

        if (plugin.getWorldsConfig().get(worldName) != null) {
            throw new CommandException("error.already-configured", "world", worldName);
        }

        SlimeWorld[] world = new SlimeWorld[1];

        track(sender, worldName, Messages.get("problem.add", "world", worldName),
                () -> async((s, a) -> world[0] = readTemplate(loader, worldName, new SlimePropertyMap())), result -> {
                    Messages.send(sender, "add.found", "world", worldName, "source", args[1]);
                    register(sender, worldName, new WorldData(args[1], world[0].getPropertyMap()));
                });
    }

    private void load(CommandSender sender, String[] args) {
        String worldName = args[0];
        requireNotLoaded(worldName);
        WorldData data = getConfig(worldName);
        SlimeLoader loader = getLoader(data.getDataSource());
        SlimePropertyMap properties = data.toPropertyMap();
        Messages.send(sender, "load.start", "world", worldName);
        long start = System.currentTimeMillis();

        track(sender, worldName, Messages.get("problem.load", "world", worldName),
                () -> plugin.asyncLoadWorld(loader, worldName, data.isReadOnly(), properties).thenCompose(world -> generate(require(world))),
                world -> Messages.send(sender, "load.done", "world", worldName, "time", System.currentTimeMillis() - start));
    }

    /**
     * Reads a world without locking it, and without making it available to other plugins.
     */
    private SlimeWorld readTemplate(SlimeLoader loader, String templateName, SlimePropertyMap properties) throws SlimeException, IOException {
        return plugin.readWorld(loader, templateName, true, properties);
    }

    private void loadTemplate(CommandSender sender, String[] args) {
        String worldName = args[1];
        SlimeWorldImpl.checkName(worldName);
        requireNotLoaded(worldName);
        WorldData data = getConfig(args[0]);
        SlimeLoader loader = getLoader(data.getDataSource());
        SlimePropertyMap properties = data.toPropertyMap();
        Messages.send(sender, "load-template.start", "template", args[0]);
        long start = System.currentTimeMillis();

        track(sender, worldName, Messages.get("problem.load-template", "template", args[0]), () -> {
            SlimeWorld[] copy = new SlimeWorld[1];
            return async((s, a) -> copy[0] = readTemplate(loader, args[0], properties).clone(worldName)).thenCompose(result -> generate(copy[0]));
        }, world -> Messages.send(sender, "load-template.done", "world", worldName, "template", args[0], "time", System.currentTimeMillis() - start));
    }

    private void cloneWorld(CommandSender sender, String[] args) {
        String worldName = args[1];
        SlimeWorldImpl.checkName(worldName);
        requireNotLoaded(worldName);
        WorldData data = getConfig(args[0]);

        if (plugin.getWorldsConfig().get(worldName) != null) {
            throw new CommandException("error.already-configured", "world", worldName);
        }

        SlimeLoader loader = getLoader(data.getDataSource());
        String source = args.length > 2 ? args[2] : data.getDataSource();
        SlimeLoader newLoader = getLoader(source);
        SlimePropertyMap properties = data.toPropertyMap();
        Messages.send(sender, "clone.start", "template", args[0]);

        track(sender, worldName, Messages.get("problem.clone", "template", args[0]), () -> {
            SlimeWorld[] clone = new SlimeWorld[1];
            return async((s, a) -> clone[0] = readTemplate(loader, args[0], properties).clone(worldName, newLoader)).thenCompose(result -> generateNew(clone[0]));
        }, world -> {
            try {
                data.setDataSource(source);
                plugin.getWorldsConfig().set(worldName, data);
                Messages.send(sender, "clone.done", "template", args[0], "world", worldName);
            } catch (IOException ex) {
                fail(sender, Messages.get("problem.clone-config"), ex);
            }
        });
    }

    private void unload(CommandSender sender, String[] args) {
        World world = Bukkit.getWorld(args[0]);

        if (world == null) {
            throw new CommandException("error.not-loaded", "world", args[0]);
        }

        evacuate(world);
        String worldName = world.getName();

        if (plugin.getWorldManager().getActiveWorld(worldName) == null) {
            if (Bukkit.unloadWorld(world, true)) {
                Messages.send(sender, "unload.done", "world", worldName);
            } else {
                Messages.send(sender, "unload.refused", "world", worldName);
            }

            return;
        }

        track(sender, worldName, Messages.get("problem.unload", "world", worldName), () -> plugin.unloadWorld(worldName, true), unloaded -> {
            if (unloaded) {
                Messages.send(sender, "unload.done", "world", worldName);
            } else {
                Messages.send(sender, "unload.refused", "world", worldName);
            }
        });
    }

    private void reset(CommandSender sender, String[] args) {
        World world = Bukkit.getWorld(args[0]);
        SlimeWorldImpl slimeWorld = plugin.getWorldManager().getActiveWorld(args[0]);

        if (world == null || slimeWorld == null) {
            throw new CommandException("error.not-slime-world", "world", args[0]);
        }

        String worldName = slimeWorld.getName();

        if (slimeWorld.isPersistent()) {
            throw new CommandException("reset.not-possible", "world", worldName);
        }

        // Settings that were changed since the world was loaded take effect, too
        WorldData data = slimeWorld.getLoader() == null ? null : plugin.getWorldsConfig().get(worldName);
        boolean configured = data != null && plugin.getLoader(data.getDataSource()) == slimeWorld.getLoader();
        SlimePropertyMap properties = configured ? data.toPropertyMap() : null;
        evacuate(world);
        long start = System.currentTimeMillis();

        track(sender, worldName, Messages.get("problem.reset", "world", worldName), () -> plugin.resetWorld(worldName, properties),
                result -> Messages.send(sender, "reset.done", "world", worldName, "time", System.currentTimeMillis() - start));
    }

    private void save(CommandSender sender, String[] args) {
        track(sender, args[0], Messages.get("problem.save", "world", args[0]), () -> plugin.saveWorld(args[0]),
                result -> Messages.send(sender, "save.done", "world", args[0]));
    }

    private void migrate(CommandSender sender, String[] args) {
        String worldName = args[0];
        WorldData data = getConfig(worldName);
        SlimeLoader loader = getLoader(data.getDataSource());
        SlimeLoader newLoader = getLoader(args[1]);

        if (loader == newLoader) {
            throw new CommandException("migrate.same-source", "world", worldName, "source", args[1]);
        }

        Messages.send(sender, "migrate.start", "world", worldName, "source", args[1]);

        track(sender, worldName, Messages.get("problem.migrate", "world", worldName), () -> plugin.asyncMigrateWorld(worldName, loader, newLoader), result -> {
            try {
                data.setDataSource(args[1]);
                plugin.getWorldsConfig().set(worldName, data);
                Messages.send(sender, "migrate.done", "world", worldName, "source", args[1]);
            } catch (IOException ex) {
                fail(sender, Messages.get("problem.migrate-config"), ex);
            }
        });
    }

    private void rename(CommandSender sender, String[] args) {
        String worldName = args[0];
        String newName = args[1];
        SlimeWorldImpl.checkName(newName);
        WorldData data = getConfig(worldName);
        SlimeLoader loader = getLoader(data.getDataSource());

        if (Bukkit.getWorld(worldName) != null) {
            throw new CommandException("error.unload-first", "world", worldName);
        }

        requireNotLoaded(newName);

        if (plugin.getWorldsConfig().get(newName) != null) {
            throw new CommandException("error.already-configured", "world", newName);
        }

        Messages.send(sender, "rename.start", "world", worldName, "name", newName);

        // Nothing else must be done to a world with the new name in the meantime, either
        track(sender, newName, Messages.get("problem.rename", "world", worldName, "name", newName), () -> {
            CompletableFuture<Void> future = new CompletableFuture<>();

            track(sender, worldName, null, () -> {
                plugin.asyncRenameWorld(worldName, newName, loader).whenComplete((result, ex) -> {
                    if (ex == null) {
                        future.complete(null);
                    } else {
                        future.completeExceptionally(ex);
                    }
                });
                return future.handle((result, ex) -> null);
            }, result -> { });

            return future;
        }, result -> {
            try {
                plugin.getWorldsConfig().rename(worldName, newName);
                Messages.send(sender, "rename.done", "world", worldName, "name", newName);
            } catch (IOException ex) {
                fail(sender, Messages.get("problem.rename-config"), ex);
            }
        });
    }

    private void setSpawn(CommandSender sender, String[] args) throws IOException {
        World world = Bukkit.getWorld(args[0]);

        if (world == null) {
            throw new CommandException("error.not-loaded", "world", args[0]);
        }

        SlimeWorld slimeWorld = plugin.getWorldManager().getActiveWorld(world.getName());
        SlimePropertyMap properties = slimeWorld == null ? new SlimePropertyMap() : slimeWorld.getPropertyMap();
        double x, y, z;
        float yaw = properties.getValue(SlimeProperties.SPAWN_YAW);

        if (args.length >= 4) {
            try {
                x = Double.parseDouble(args[1]);
                y = Double.parseDouble(args[2]);
                z = Double.parseDouble(args[3]);
                yaw = args.length > 4 ? Float.parseFloat(args[4]) : yaw;
            } catch (NumberFormatException ex) {
                throw new CommandException("setspawn.invalid");
            }

            if (Double.isNaN(x + y + z + yaw) || Double.isInfinite(x + y + z + yaw)) {
                throw new CommandException("setspawn.invalid");
            }
        } else if (args.length == 1 && sender instanceof Player && ((Player) sender).getWorld().equals(world)) {
            Location location = ((Player) sender).getLocation();
            x = location.getX();
            y = location.getY();
            z = location.getZ();
            yaw = Math.round(location.getYaw());
        } else {
            throw new CommandException("setspawn.where");
        }

        properties.setValue(SlimeProperties.SPAWN_X, (int) Math.floor(x));
        properties.setValue(SlimeProperties.SPAWN_Y, (int) Math.floor(y));
        properties.setValue(SlimeProperties.SPAWN_Z, (int) Math.floor(z));
        properties.setValue(SlimeProperties.SPAWN_YAW, yaw);
        SpawnPoints.apply(world, properties);
        WorldData data = slimeWorld == null ? null : plugin.getWorldsConfig().get(world.getName());

        if (data != null) {
            data.setSpawn(x, y, z, yaw);
            plugin.getWorldsConfig().set(world.getName(), data);
        }

        Messages.send(sender, "setspawn.done", "world", world.getName());
    }

    /**
     * Returns the name of a loaded world the way it's really written, or the given one if it's not loaded.
     */
    private String getExactName(String worldName) {
        SlimeWorldImpl world = plugin.getWorldManager().getActiveWorld(worldName);
        return world == null ? worldName : world.getName();
    }

    /**
     * Returns the settings of a world inside worlds.yml, or the current ones of a loaded world that isn't in there.
     */
    private WorldData getSettings(String worldName, SlimeWorld active) {
        WorldData data = plugin.getWorldsConfig().get(worldName);
        return data == null && active != null ? new WorldData("", active.getPropertyMap()) : getConfig(worldName);
    }

    private void settings(CommandSender sender, String[] args) {
        String worldName = getExactName(args[0]);
        WorldData data = getSettings(worldName, plugin.getWorldManager().getActiveWorld(worldName));
        Messages.send(sender, "settings.title", "world", worldName);

        for (String setting : WorldData.SETTINGS) {
            Messages.sendLine(sender, "settings.setting", "setting", setting, "value", data.getSetting(setting));
        }

        for (Map.Entry<String, String> rule : data.getGameRules().entrySet()) {
            Messages.sendLine(sender, "settings.game-rule", "rule", rule.getKey(), "value", rule.getValue());
        }
    }

    private void set(CommandSender sender, String[] args) throws IOException {
        String worldName = getExactName(args[0]);
        String setting = findSetting(args[1]);

        if (setting == null) {
            throw new CommandException("set.unknown", "setting", args[1], "settings", String.join(", ", WorldData.SETTINGS));
        }

        SlimeWorldImpl active = plugin.getWorldManager().getActiveWorld(worldName);
        WorldData data = getSettings(worldName, active);
        boolean stored = plugin.getWorldsConfig().get(worldName) != null;
        // Save bounds can contain spaces
        String value = String.join(" ", Arrays.copyOfRange(args, 2, args.length));

        if (setting.equals("defaultBiome")) {
            value = requireBiome(value);
        }

        try {
            data.setSetting(setting, value);
        } catch (IllegalArgumentException ex) {
            throw new CommandException("set.invalid", "setting", setting, "reason", ex.getMessage());
        }

        if (stored) {
            plugin.getWorldsConfig().set(worldName, data);
        }

        boolean applied = active != null && applySetting(active, Bukkit.getWorld(worldName), data.toPropertyMap(), setting);

        if (!stored && (!applied || setting.equals("loadOnStartup"))) {
            throw new CommandException("set.not-possible", "world", worldName, "setting", setting);
        }

        Messages.send(sender, active == null || applied ? "set.done" : "set.done-later", "setting", setting, "world", worldName,
                "value", data.getSetting(setting));
    }

    /**
     * Applies a setting to a loaded world.
     *
     * @return whether that's possible without loading the world again.
     */
    private static boolean applySetting(SlimeWorld slimeWorld, World world, SlimePropertyMap properties, String setting) {
        SlimePropertyMap current = slimeWorld.getPropertyMap();

        switch (setting) {
            case "difficulty":
                copy(properties, current, SlimeProperties.DIFFICULTY);
                world.setDifficulty(Difficulty.valueOf(properties.getValue(SlimeProperties.DIFFICULTY).toUpperCase(Locale.ROOT)));
                return true;
            case "allowMonsters":
            case "allowAnimals":
                copy(properties, current, setting.equals("allowMonsters") ? SlimeProperties.ALLOW_MONSTERS : SlimeProperties.ALLOW_ANIMALS);
                world.setSpawnFlags(current.getValue(SlimeProperties.ALLOW_MONSTERS), current.getValue(SlimeProperties.ALLOW_ANIMALS));
                return true;
            case "pvp":
                copy(properties, current, SlimeProperties.PVP);
                world.setPVP(properties.getValue(SlimeProperties.PVP));
                return true;
            case "saveBounds":
                copy(properties, current, SlimeProperties.SAVE_MIN_X);
                copy(properties, current, SlimeProperties.SAVE_MIN_Z);
                copy(properties, current, SlimeProperties.SAVE_MAX_X);
                copy(properties, current, SlimeProperties.SAVE_MAX_Z);
                copy(properties, current, SlimeProperties.SHOULD_LIMIT_SAVE);
                return true;
            case "loadOnStartup":
                return true;
            default:
                return false;
        }
    }

    private static <T> void copy(SlimePropertyMap from, SlimePropertyMap to, SlimeProperty<T> property) {
        to.setValue(property, from.getValue(property));
    }

    private void gameRule(CommandSender sender, String[] args) throws IOException {
        String worldName = getExactName(args[0]);
        SlimeWorldImpl active = plugin.getWorldManager().getActiveWorld(worldName);
        WorldData data = getSettings(worldName, active);

        if (args.length == 1) {
            Messages.send(sender, data.getGameRules().isEmpty() ? "gamerule.none" : "gamerule.title", "world", worldName);

            for (Map.Entry<String, String> rule : data.getGameRules().entrySet()) {
                Messages.sendLine(sender, "gamerule.line", "rule", rule.getKey(), "value", rule.getValue());
            }

            return;
        }

        // All worlds have the same rules, so the main world can be used to look them up
        World world = active == null ? Bukkit.getWorlds().get(0) : Bukkit.getWorld(worldName);
        String rule = GameRules.find(world, args[1]);

        if (rule == null) {
            throw new CommandException("gamerule.unknown", "rule", args[1]);
        }

        String configured = null;

        for (Map.Entry<String, String> entry : data.getGameRules().entrySet()) {
            if (rule.equals(GameRules.find(world, entry.getKey()))) {
                configured = entry.getValue();
            }
        }

        if (args.length == 2) {
            Messages.send(sender, "gamerule.value", "rule", rule, "world", worldName, "value", active != null ? GameRules.get(world, rule)
                    : configured != null ? configured : Messages.get("gamerule.no-value"));
            return;
        }

        boolean unset = args[2].equalsIgnoreCase(UNSET);
        String value = unset ? null : GameRules.parseValue(world, rule, args[2]);

        if (!unset && value == null) {
            throw new CommandException("gamerule.invalid", "value", args[2], "rule", rule);
        }

        if (!unset && active != null) {
            GameRules.setAll(world, Collections.singletonMap(rule, value));

            if (!value.equals(GameRules.get(world, rule))) {
                throw new CommandException("gamerule.refused", "value", value, "rule", rule);
            }
        }

        // The same rule can be in there with its name from an older version
        data.getGameRules().keySet().removeIf(name -> rule.equals(GameRules.find(world, name)));

        if (!unset) {
            data.getGameRules().put(rule, value);
        }

        if (active != null) {
            active.getPropertyMap().setValue(SlimeProperties.GAME_RULES, data.getGameRules());
        }

        if (plugin.getWorldsConfig().get(worldName) != null) {
            plugin.getWorldsConfig().set(worldName, data);
        }

        Messages.send(sender, unset ? "gamerule.unset" : "gamerule.done", "rule", rule, "world", worldName, "value", value);
    }

    private void delete(CommandSender sender, String[] args) throws IOException {
        String worldName = args[0];
        SlimeWorldImpl.checkName(worldName);
        WorldData data = plugin.getWorldsConfig().get(worldName);

        if (data == null && args.length < 2) {
            throw new CommandException("delete.which-source", "world", worldName);
        }

        String source = args.length > 1 ? args[1] : data.getDataSource();
        SlimeLoader loader = getLoader(source);

        if (!confirm(sender, "delete", worldName, source)) {
            Messages.send(sender, "delete.confirm", "world", worldName, "source", source);
            return;
        }

        SlimeWorldImpl active = plugin.getWorldManager().getActiveWorld(worldName);
        boolean unload = active != null && active.getLoader() == loader;

        if (unload) {
            evacuate(Bukkit.getWorld(worldName));
        }

        track(sender, worldName, Messages.get("problem.delete", "world", worldName), () -> {
            CompletableFuture<Boolean> unloaded = unload ? plugin.unloadWorld(worldName, false) : CompletableFuture.completedFuture(true);

            return unloaded.thenCompose(result -> {
                if (!result) {
                    throw new IllegalArgumentException(Messages.get("reason.not-unloaded"));
                }

                return async((s, a) -> {
                    if (loader.isWorldLocked(worldName)) {
                        throw new IllegalArgumentException(Messages.get("reason.used-by-server"));
                    }

                    loader.deleteWorld(worldName);
                });
            });
        }, result -> {
            try {
                if (data != null && data.getDataSource().equals(source)) {
                    plugin.getWorldsConfig().remove(worldName);
                }

                Messages.send(sender, "delete.done", "world", worldName);
            } catch (IOException ex) {
                fail(sender, Messages.get("problem.delete-config"), ex);
            }
        });
    }
}
