package com.grinderwolf.swm.plugin.commands;

import com.grinderwolf.swm.api.exceptions.SlimeException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import com.grinderwolf.swm.api.world.SlimeWorld;
import com.grinderwolf.swm.api.world.properties.SlimeProperties;
import com.grinderwolf.swm.api.world.properties.SlimePropertyMap;
import com.grinderwolf.swm.plugin.SWMPlugin;
import com.grinderwolf.swm.plugin.config.WorldData;
import com.grinderwolf.swm.plugin.world.SlimeWorldImpl;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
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
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * The /swm command.
 */
public final class SwmCommand implements TabExecutor {

    private static final String PREFIX = ChatColor.BLUE.toString() + ChatColor.BOLD + "SWM " + ChatColor.GRAY + ">> ";
    private static final int PAGE_SIZE = 8;
    private static final long CONFIRMATION_TIME = 15_000L;

    /** Tells the user what they did wrong. */
    private static final class CommandException extends RuntimeException {

        private CommandException(String message) {
            super(message, null, false, false);
        }
    }

    private interface Action {

        void run(CommandSender sender, String[] args) throws Exception;
    }

    private static final class Subcommand {

        private final String usage;
        private final String description;
        private final String permission;
        private final int minArgs;
        private final Action action;
        /** What to suggest for each argument. */
        private final List<Supplier<Collection<String>>> completions;

        private Subcommand(String usage, String description, String permission, int minArgs, Action action,
                           List<Supplier<Collection<String>>> completions) {
            this.usage = usage;
            this.description = description;
            this.permission = permission;
            this.minArgs = minArgs;
            this.action = action;
            this.completions = completions;
        }

        private boolean isAllowed(CommandSender sender) {
            return permission == null || sender.hasPermission(permission);
        }
    }

    private final SWMPlugin plugin;
    private final Map<String, Subcommand> subcommands = new LinkedHashMap<>();
    /** Worlds that currently have something done to them. */
    private final Set<String> busyWorlds = ConcurrentHashMap.newKeySet();
    /** The last world each sender wanted to delete, and when. */
    private final Map<String, Object[]> confirmations = new LinkedHashMap<>();

    public SwmCommand(SWMPlugin plugin) {
        this.plugin = plugin;
        Supplier<Collection<String>> configured = () -> plugin.getWorldsConfig().getWorlds();
        Supplier<Collection<String>> loaded = SwmCommand::getBukkitWorldNames;
        Supplier<Collection<String>> sources = () -> plugin.getLoaders().getNames();
        Supplier<Collection<String>> none = Collections::emptyList;

        register("help", "", "Shows this page.", null, 0, this::help);
        register("version", "", "Shows the plugin version.", null, 0, this::version);
        register("reload", "", "Reloads config.yml and worlds.yml.", "swm.reload", 0, this::reload);
        register("goto", "<world> [player]", "Teleports you or someone else to a world.", "swm.goto", 1, this::goTo, loaded, SwmCommand::getPlayerNames);
        register("list", "[slime] [page]", "Lists all loaded worlds.", "swm.worldlist", 0, this::list, () -> Collections.singletonList("slime"));
        register("dslist", "<data-source> [page]", "Lists all worlds inside a data source.", "swm.dslist", 1, this::listSource, sources);
        register("create", "<world> <data-source> [environment]", "Creates an empty world.", "swm.createworld", 2, this::create, none, sources,
                () -> Arrays.asList("normal", "nether", "the_end"));
        register("import", "<path-to-world> <data-source> [new-world-name]", "Converts a traditional world.", "swm.importworld", 2, this::importWorld, none, sources);
        register("load", "<world>", "Loads a world.", "swm.loadworld", 1, this::load, configured);
        register("load-template", "<template-world> <world>", "Loads a temporary copy of a world.", "swm.loadworld.template", 2, this::loadTemplate, configured);
        register("clone", "<template-world> <world> [new-data-source]", "Clones a world and stores the clone.", "swm.cloneworld", 2, this::cloneWorld, configured, none, sources);
        register("unload", "<world>", "Stores and unloads a world.", "swm.unloadworld", 1, this::unload, loaded);
        register("save", "<world>", "Stores a loaded world.", "swm.saveworld", 1, this::save, loaded);
        register("migrate", "<world> <new-data-source>", "Moves a world to another data source.", "swm.migrate", 2, this::migrate, configured, sources);
        register("setspawn", "<world> [x] [y] [z]", "Changes the spawn point of a world.", "swm.setspawn", 1, this::setSpawn, loaded);
        register("delete", "<world> [data-source]", "Deletes a world forever.", "swm.deleteworld", 1, this::delete, configured, sources);
    }

    @SafeVarargs
    private final void register(String name, String arguments, String description, String permission, int minArgs, Action action,
                                Supplier<Collection<String>>... completions) {
        String usage = "/swm " + name + (arguments.isEmpty() ? "" : " " + arguments);
        subcommands.put(name, new Subcommand(usage, description, permission, minArgs, action, Arrays.asList(completions)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Subcommand subcommand = subcommands.get(args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT));

        if (subcommand == null) {
            error(sender, "Unknown command. Use /swm help to see all of them.");
            return true;
        }

        if (!subcommand.isAllowed(sender)) {
            error(sender, "You do not have permission to do this.");
            return true;
        }

        String[] arguments = args.length == 0 ? args : Arrays.copyOfRange(args, 1, args.length);

        if (arguments.length < subcommand.minArgs) {
            error(sender, "Usage: " + subcommand.usage);
            return true;
        }

        try {
            subcommand.action.run(sender, arguments);
        } catch (CommandException ex) {
            error(sender, ex.getMessage());
        } catch (Exception ex) {
            fail(sender, "Something went wrong", ex);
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
            for (String suggestion : subcommand.completions.get(args.length - 2).get()) {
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

    private static void info(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + ChatColor.GRAY + message);
    }

    private static void success(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + ChatColor.GREEN + message);
    }

    private static void error(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + ChatColor.RED + message);
    }

    private void fail(CommandSender sender, String message, Throwable ex) {
        error(sender, message + ": " + SWMPlugin.describe(ex));

        Throwable cause = ex;

        while (cause.getCause() != null && !(cause instanceof SlimeException)) {
            cause = cause.getCause();
        }

        if (!(cause instanceof SlimeException) && !(cause instanceof IllegalArgumentException)) {
            plugin.getLogger().log(Level.SEVERE, message, ex);
        }
    }

    private SlimeLoader getLoader(String source) {
        SlimeLoader loader = plugin.getLoader(source);

        if (loader == null) {
            throw new CommandException("Unknown data source " + source + ". Available ones: " + String.join(", ", plugin.getLoaders().getNames()));
        }

        return loader;
    }

    private WorldData getConfig(String worldName) {
        WorldData data = plugin.getWorldsConfig().get(worldName);

        if (data == null) {
            throw new CommandException("World " + worldName + " is not inside worlds.yml.");
        }

        return data;
    }

    private static void requireNotLoaded(String worldName) {
        if (Bukkit.getWorld(worldName) != null) {
            throw new CommandException("There already is a loaded world called " + worldName + ".");
        }
    }

    /**
     * Shows the outcome of something that's done in the background on the main thread,
     * and makes sure only one thing at a time is done to a world.
     */
    private <T> void track(CommandSender sender, String worldName, String failure, Supplier<CompletableFuture<T>> action, Consumer<T> onSuccess) {
        String key = worldName.toLowerCase(Locale.ROOT);

        if (!busyWorlds.add(key)) {
            throw new CommandException("Something else is being done to world " + worldName + " right now, please wait.");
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
                throw ex == null ? new IllegalArgumentException("Another plugin prevented it.")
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
        return world.orElseThrow(() -> new IllegalArgumentException("Another plugin prevented it."));
    }

    /**
     * Moves all players out of a world that is about to be unloaded.
     */
    private static void evacuate(World world) {
        World main = Bukkit.getWorlds().get(0);

        if (main.equals(world)) {
            throw new CommandException("The main world can't be unloaded.");
        }

        for (Player player : new ArrayList<>(world.getPlayers())) {
            player.teleport(main.getSpawnLocation().add(0.5, 0, 0.5));
        }

        if (!world.getPlayers().isEmpty()) {
            throw new CommandException("There are players inside world " + world.getName() + " that couldn't be teleported out of it.");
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
            throw new CommandException("There " + (pages == 1 ? "is only 1 page." : "are only " + pages + " pages."));
        }

        info(sender, title + " (" + lines.size() + ") " + ChatColor.YELLOW + "[" + page + "/" + pages + "]");

        for (String line : lines.subList((page - 1) * PAGE_SIZE, Math.min(lines.size(), page * PAGE_SIZE))) {
            sender.sendMessage(ChatColor.GRAY + " - " + line);
        }
    }

    // Commands

    private void help(CommandSender sender, String[] args) {
        info(sender, "Commands:");

        for (Subcommand subcommand : subcommands.values()) {
            if (subcommand.isAllowed(sender)) {
                sender.sendMessage(ChatColor.GRAY + " - " + ChatColor.AQUA + subcommand.usage + ChatColor.GRAY + " - " + subcommand.description);
            }
        }
    }

    private void version(CommandSender sender, String[] args) {
        info(sender, "Revived Slime World Manager v" + plugin.getDescription().getVersion() + ", running on " + Bukkit.getBukkitVersion() + ".");
    }

    private void reload(CommandSender sender, String[] args) {
        try {
            plugin.reloadConfigs();
            success(sender, "Reloaded config.yml and worlds.yml. Changes to loaded worlds are applied the next time they're loaded.");
        } catch (IOException | InvalidConfigurationException ex) {
            error(sender, "Failed to reload, so the previous configuration is still used: " + ex.getMessage());
        }
    }

    private void goTo(CommandSender sender, String[] args) {
        World world = Bukkit.getWorld(args[0]);

        if (world == null) {
            throw new CommandException("World " + args[0] + " is not loaded.");
        }

        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : sender instanceof Player ? (Player) sender : null;

        if (target == null) {
            throw new CommandException(args.length > 1 ? args[1] + " is not online." : "Which player should be teleported? /swm goto <world> <player>");
        }

        if (target.teleport(world.getSpawnLocation().add(0.5, 0, 0.5))) {
            success(sender, "Teleported " + target.getName() + " to " + world.getName() + ".");
        } else {
            error(sender, "Could not teleport " + target.getName() + ".");
        }
    }

    private void list(CommandSender sender, String[] args) {
        boolean onlySlime = args.length > 0 && args[0].equalsIgnoreCase("slime");
        List<String> lines = new ArrayList<>();

        for (World world : Bukkit.getWorlds()) {
            SlimeWorldImpl slimeWorld = plugin.getWorldManager().getActiveWorld(world.getName());

            if (slimeWorld != null) {
                String source = plugin.getLoaderName(slimeWorld.getLoader());
                lines.add(ChatColor.GREEN + world.getName() + ChatColor.GRAY + " (slime, " + (source == null ? "temporary" : source)
                        + (slimeWorld.isReadOnly() && source != null ? ", read-only" : "") + ")");
            } else if (!onlySlime) {
                lines.add(ChatColor.YELLOW + world.getName());
            }
        }

        sendPage(sender, onlySlime ? "Loaded slime worlds" : "Loaded worlds", lines, args, onlySlime ? 1 : 0);
    }

    private void listSource(CommandSender sender, String[] args) {
        SlimeLoader loader = getLoader(args[0]);
        List<String> names = new ArrayList<>();

        async((s, a) -> names.addAll(loader.listWorlds())).whenComplete((result, ex) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (ex != null) {
                fail(sender, "Failed to list the worlds inside " + args[0], ex);
                return;
            }

            Collections.sort(names);
            List<String> lines = new ArrayList<>();

            for (String name : names) {
                lines.add((Bukkit.getWorld(name) == null ? ChatColor.YELLOW : ChatColor.GREEN) + name);
            }

            try {
                sendPage(sender, "Worlds inside " + args[0], lines, args, 1);
            } catch (CommandException commandException) {
                error(sender, commandException.getMessage());
            }
        }));
    }

    private void create(CommandSender sender, String[] args) {
        String worldName = args[0];
        SlimeWorldImpl.checkName(worldName);
        requireNotLoaded(worldName);

        if (plugin.getWorldsConfig().get(worldName) != null) {
            throw new CommandException("There already is a world called " + worldName + " inside worlds.yml.");
        }

        SlimeLoader loader = getLoader(args[1]);
        WorldData data = new WorldData();
        data.setDataSource(args[1]);
        data.setSpawn(0.5, 64, 0.5);

        if (args.length > 2) {
            data.setEnvironment(args[2].toLowerCase(Locale.ROOT));
        }

        SlimePropertyMap properties = data.toPropertyMap();
        info(sender, "Creating world " + worldName + "...");

        track(sender, worldName, "Failed to create world " + worldName,
                () -> plugin.asyncCreateEmptyWorld(loader, worldName, false, properties).thenCompose(world -> generateNew(require(world))), world -> {
                    // Something to stand on
                    world.getBlockAt(0, 63, 0).setType(Material.BEDROCK);

                    try {
                        plugin.getWorldsConfig().set(worldName, data);
                        success(sender, "World " + worldName + " created. Use /swm goto " + worldName + " to get there.");
                    } catch (IOException ex) {
                        fail(sender, "The world has been created, but could not be added to worlds.yml", ex);
                    }
                });
    }

    private void importWorld(CommandSender sender, String[] args) {
        File directory = new File(args[0]);
        SlimeLoader loader = getLoader(args[1]);
        String worldName = args.length > 2 ? args[2] : directory.getName();
        SlimeWorldImpl.checkName(worldName);
        info(sender, "Importing world " + directory.getName() + "...");
        long start = System.currentTimeMillis();

        track(sender, worldName, "Failed to import world " + directory.getName(),
                () -> plugin.asyncImportWorld(directory, worldName, loader), result -> {
                    success(sender, "World " + worldName + " imported in " + (System.currentTimeMillis() - start) + "ms.");

                    if (plugin.getWorldsConfig().get(worldName) == null) {
                        info(sender, "Add it to worlds.yml and use /swm reload before loading it.");
                    }

                    if (new File(Bukkit.getWorldContainer(), worldName).exists()) {
                        info(sender, "The original folder has the same name, so rename it or move it somewhere else first.");
                    }
                });
    }

    private void load(CommandSender sender, String[] args) {
        String worldName = args[0];
        requireNotLoaded(worldName);
        WorldData data = getConfig(worldName);
        SlimeLoader loader = getLoader(data.getDataSource());
        SlimePropertyMap properties = data.toPropertyMap();
        info(sender, "Loading world " + worldName + "...");
        long start = System.currentTimeMillis();

        track(sender, worldName, "Failed to load world " + worldName,
                () -> plugin.asyncLoadWorld(loader, worldName, data.isReadOnly(), properties).thenCompose(world -> generate(require(world))),
                world -> success(sender, "World " + worldName + " loaded in " + (System.currentTimeMillis() - start) + "ms."));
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
        info(sender, "Loading a copy of world " + args[0] + "...");
        long start = System.currentTimeMillis();

        track(sender, worldName, "Failed to load a copy of world " + args[0], () -> {
            SlimeWorld[] copy = new SlimeWorld[1];
            return async((s, a) -> copy[0] = readTemplate(loader, args[0], properties).clone(worldName)).thenCompose(result -> generate(copy[0]));
        }, world -> success(sender, "World " + worldName + " loaded in " + (System.currentTimeMillis() - start) + "ms. Changes to it will not be stored."));
    }

    private void cloneWorld(CommandSender sender, String[] args) {
        String worldName = args[1];
        SlimeWorldImpl.checkName(worldName);
        requireNotLoaded(worldName);
        WorldData data = getConfig(args[0]);

        if (plugin.getWorldsConfig().get(worldName) != null) {
            throw new CommandException("There already is a world called " + worldName + " inside worlds.yml.");
        }

        SlimeLoader loader = getLoader(data.getDataSource());
        String source = args.length > 2 ? args[2] : data.getDataSource();
        SlimeLoader newLoader = getLoader(source);
        SlimePropertyMap properties = data.toPropertyMap();
        info(sender, "Cloning world " + args[0] + "...");

        track(sender, worldName, "Failed to clone world " + args[0], () -> {
            SlimeWorld[] clone = new SlimeWorld[1];
            return async((s, a) -> clone[0] = readTemplate(loader, args[0], properties).clone(worldName, newLoader)).thenCompose(result -> generateNew(clone[0]));
        }, world -> {
            try {
                data.setDataSource(source);
                plugin.getWorldsConfig().set(worldName, data);
                success(sender, "World " + args[0] + " cloned to " + worldName + ".");
            } catch (IOException ex) {
                fail(sender, "The world has been cloned, but could not be added to worlds.yml", ex);
            }
        });
    }

    private void unload(CommandSender sender, String[] args) {
        World world = Bukkit.getWorld(args[0]);

        if (world == null) {
            throw new CommandException("World " + args[0] + " is not loaded.");
        }

        evacuate(world);
        String worldName = world.getName();

        if (plugin.getWorldManager().getActiveWorld(worldName) == null) {
            if (Bukkit.unloadWorld(world, true)) {
                success(sender, "World " + worldName + " unloaded.");
            } else {
                error(sender, "The server refused to unload world " + worldName + ".");
            }

            return;
        }

        track(sender, worldName, "Failed to store world " + worldName, () -> plugin.unloadWorld(worldName, true), unloaded -> {
            if (unloaded) {
                success(sender, "World " + worldName + " unloaded.");
            } else {
                error(sender, "The server refused to unload world " + worldName + ".");
            }
        });
    }

    private void save(CommandSender sender, String[] args) {
        track(sender, args[0], "Failed to save world " + args[0], () -> plugin.saveWorld(args[0]),
                result -> success(sender, "World " + args[0] + " saved."));
    }

    private void migrate(CommandSender sender, String[] args) {
        String worldName = args[0];
        WorldData data = getConfig(worldName);
        SlimeLoader loader = getLoader(data.getDataSource());
        SlimeLoader newLoader = getLoader(args[1]);

        if (loader == newLoader) {
            throw new CommandException("World " + worldName + " already is inside " + args[1] + ".");
        }

        info(sender, "Moving world " + worldName + " to " + args[1] + "...");

        track(sender, worldName, "Failed to move world " + worldName, () -> plugin.asyncMigrateWorld(worldName, loader, newLoader), result -> {
            try {
                data.setDataSource(args[1]);
                plugin.getWorldsConfig().set(worldName, data);
                success(sender, "World " + worldName + " moved to " + args[1] + ".");
            } catch (IOException ex) {
                fail(sender, "The world has been moved, but worlds.yml could not be updated", ex);
            }
        });
    }

    private void setSpawn(CommandSender sender, String[] args) throws IOException {
        World world = Bukkit.getWorld(args[0]);

        if (world == null) {
            throw new CommandException("World " + args[0] + " is not loaded.");
        }

        double x, y, z;

        if (args.length >= 4) {
            try {
                x = Double.parseDouble(args[1]);
                y = Double.parseDouble(args[2]);
                z = Double.parseDouble(args[3]);
            } catch (NumberFormatException ex) {
                throw new CommandException("These are not valid coordinates.");
            }
        } else if (args.length == 1 && sender instanceof Player && ((Player) sender).getWorld().equals(world)) {
            Location location = ((Player) sender).getLocation();
            x = location.getX();
            y = location.getY();
            z = location.getZ();
        } else {
            throw new CommandException("Stand inside the world, or use /swm setspawn <world> <x> <y> <z>.");
        }

        world.setSpawnLocation((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        SlimeWorld slimeWorld = plugin.getWorldManager().getActiveWorld(world.getName());

        if (slimeWorld != null) {
            slimeWorld.getPropertyMap().setValue(SlimeProperties.SPAWN_X, (int) Math.floor(x));
            slimeWorld.getPropertyMap().setValue(SlimeProperties.SPAWN_Y, (int) Math.floor(y));
            slimeWorld.getPropertyMap().setValue(SlimeProperties.SPAWN_Z, (int) Math.floor(z));
            WorldData data = plugin.getWorldsConfig().get(world.getName());

            if (data != null) {
                data.setSpawn(x, y, z);
                plugin.getWorldsConfig().set(world.getName(), data);
            }
        }

        success(sender, "Changed the spawn point of world " + world.getName() + ".");
    }

    private void delete(CommandSender sender, String[] args) throws IOException {
        String worldName = args[0];
        SlimeWorldImpl.checkName(worldName);
        WorldData data = plugin.getWorldsConfig().get(worldName);

        if (data == null && args.length < 2) {
            throw new CommandException("World " + worldName + " is not inside worlds.yml, so you have to specify its data source.");
        }

        String source = args.length > 1 ? args[1] : data.getDataSource();
        SlimeLoader loader = getLoader(source);
        String confirmation = worldName + "/" + source;
        Object[] previous = confirmations.remove(sender.getName());

        if (previous == null || !previous[0].equals(confirmation) || System.currentTimeMillis() - (Long) previous[1] > CONFIRMATION_TIME) {
            confirmations.put(sender.getName(), new Object[]{confirmation, System.currentTimeMillis()});
            error(sender, "This deletes world " + worldName + " from " + source + ", and it can't be undone. Use the same command again to confirm it.");
            return;
        }

        SlimeWorldImpl active = plugin.getWorldManager().getActiveWorld(worldName);
        boolean unload = active != null && active.getLoader() == loader;

        if (unload) {
            evacuate(Bukkit.getWorld(worldName));
        }

        track(sender, worldName, "Failed to delete world " + worldName, () -> {
            CompletableFuture<Boolean> unloaded = unload ? plugin.unloadWorld(worldName, false) : CompletableFuture.completedFuture(true);

            return unloaded.thenCompose(result -> {
                if (!result) {
                    throw new IllegalArgumentException("The server refused to unload it.");
                }

                return async((s, a) -> {
                    if (loader.isWorldLocked(worldName)) {
                        throw new IllegalArgumentException("It's being used by another server.");
                    }

                    loader.deleteWorld(worldName);
                });
            });
        }, result -> {
            try {
                if (data != null && data.getDataSource().equals(source)) {
                    plugin.getWorldsConfig().remove(worldName);
                }

                success(sender, "World " + worldName + " deleted.");
            } catch (IOException ex) {
                fail(sender, "The world has been deleted, but could not be removed from worlds.yml", ex);
            }
        });
    }
}
