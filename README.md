<p align="center">
  <img src="docs/banner.svg" alt="Revived Slime World Manager: whole worlds in one small file" width="100%">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Minecraft-1.8_to_26.3-3fa45b" alt="Minecraft 1.8 to 26.3">
  <img src="https://img.shields.io/badge/server-Spigot_%7C_Paper-444c56" alt="Spigot and Paper">
  <img src="https://img.shields.io/badge/Java-8+-b07219" alt="Java 8 or newer">
  <a href="https://bstats.org/plugin/bukkit/Revived%20Slime%20World%20Manager/36383"><img src="https://img.shields.io/bstats/servers/36383?label=servers&color=3fa45b" alt="Servers using this plugin"></a>
  <a href="https://bstats.org/plugin/bukkit/Revived%20Slime%20World%20Manager/36383"><img src="https://img.shields.io/bstats/players/36383?label=players&color=3fa45b" alt="Players on those servers"></a>
</p>

A plugin that keeps whole worlds in one small file or a database, and creates, loads, clones and unloads them
while the server is running. One jar works on **Spigot and Paper from 1.8 to 26.3**. It is a normal plugin:
no server fork, no patched server jar and no Java agent.

**[Download the latest release](https://github.com/UltimateIsMid/Revived-Slime-World-Manager/releases/latest)**

It continues [Advanced Slime World Manager](https://github.com/Paul19988/Advanced-Slime-World-Manager) by Paul19988,
which is based on [Slime World Manager](https://github.com/Grinderwolf/Slime-World-Manager) by Grinderwolf. The upstream
project moved on to AdvancedSlimePaper, a server fork. This one is for people who want to keep their own server.

## Installation

1. Download the newest jar from the [releases](../../releases) and put it into `plugins`.
   Remove any older SWM or ASWM jar, along with its `slimeworldmanager-classmodifier` Java agent.
2. Start the server.
3. Create a world with `/swm create lobby file`, and visit it with `/swm goto lobby`.

## Wiki Overview

- **Usage**
  - [Installing the plugin](docs/usage/install.md)
  - [Using the plugin](docs/usage/using.md)
  - [Commands and permissions](docs/usage/commands-and-permissions.md)
- **Configuration**
  - [Setting up data sources](docs/config/setup-data-sources.md)
  - [Converting a world](docs/config/convert-world.md)
  - [Configuring worlds](docs/config/configure-world.md)
  - [Changing messages](docs/config/messages.md)
  - [How worlds are loaded and stored](docs/config/how-it-works.md)
- **API**
  - [Using the API](docs/api/setup-dev.md)
  - [World properties](docs/api/properties.md)
  - [Loading and creating worlds](docs/api/load-world.md)
  - [Saving, unloading and resetting worlds](docs/api/unload-world.md)
  - [Importing worlds](docs/api/import-world.md)
  - [Moving and renaming worlds](docs/api/migrate-world.md)
  - [Managing worlds.yml](docs/api/world-configs.md)
  - [Events](docs/api/events.md)
  - [Adding a data source](docs/api/use-data-source.md)
- [FAQ](docs/faq.md)

## How it works, and what that means for you

Older versions replaced the server's internal chunk code, and needed to be rewritten for every Minecraft version.
This one leaves that code alone, and only changes where it reads and writes chunks: in memory instead of on the disk.
When a world is saved, its chunks are packed into a single compressed file again.

- **Supports many versions with one jar**, and custom server builds that keep the Bukkit API and the usual world format.
- **Worlds are upgraded by the server itself**, so a world stored on 1.8 can be loaded on 26.3. As with every
  Minecraft world, there is no way back to an older version. Trying to do so is refused.
- **It's made for small worlds**, such as lobbies, minigame maps and islands. A world is always loaded and stored as a
  whole, so big survival worlds need a lot of memory and can make the server lag whenever they're stored.
- **The chunks of loaded worlds stay in memory** on 1.8 to 1.12 and from 1.18 on. Only a small folder with files such as
  `level.dat` exists while a world is loaded. Minecraft 1.13 to 1.17 and the very first Spigot 1.8 builds still use a
  temporary world folder. You can [choose that for every version](docs/config/how-it-works.md#memory-or-folders).
- **Copies are cheap.** All copies of a template share its data, so opening the same arena many times doesn't read it
  from scratch each time.
- **The main world** (`level-name`) can't be a slime world, because the server loads it before any plugin.
- **Only existing chunks are stored.** Everything else is empty; there is no terrain generation.
- Player data, maps, scoreboards and the like belong to the main world and aren't part of a slime world.

## Tested versions

Creating, saving, unloading, reloading, cloning, templates, the Nether and End environments, deleting, restarting,
sub-folders, resetting, settings, game rules, save limits, the ender dragon, importing, renaming,
custom messages and recovering from a crash were checked on real servers of these versions:

| Server | Versions |
| --- | --- |
| Spigot | 1.8, 1.8.8, 1.21.11, 26.3 |
| Paper | 1.8.8, 1.9.4, 1.10.2, 1.11.2, 1.12.2, 1.13.2, 1.14.4, 1.15.2, 1.16.5, 1.17.1, 1.18.2, 1.19.4, 1.20.1, 1.20.6, 1.21.1, 1.21.4, 1.21.8, 1.21.11, 26.1.2, 26.2, 26.3, 26.4.1 |

Versions in between should work too, but weren't tried. The checks were automated, without players online. Folia is not
supported.

## Commands

`/swm` can also be written as `/rswm` or `/aswm`. `swm.*` contains every permission, and operators have it by default.

| Command | Permission | |
| --- | --- | --- |
| `/swm help` | none | Lists the commands. |
| `/swm version` | none | Shows the plugin version. |
| `/swm create <world> <source> [environment] [biome]` | `swm.createworld` | Creates an empty world. |
| `/swm import <path> <source> [name]` | `swm.importworld` | Converts a traditional world and adds it to `worlds.yml`. |
| `/swm add <world> <source>` | `swm.addworld` | Adds a world that is already stored to `worlds.yml`. |
| `/swm load <world>` | `swm.loadworld` | Loads a world from `worlds.yml`. |
| `/swm load-template <template> <world>` | `swm.loadworld.template` | Loads a temporary copy that is never stored. |
| `/swm clone <template> <world> [source]` | `swm.cloneworld` | Clones a world and stores the clone. |
| `/swm save <world>` | `swm.saveworld` | Stores a loaded world. |
| `/swm unload <world>` | `swm.unloadworld` | Stores and unloads a world. |
| `/swm reset <world>` | `swm.reset` | Undoes all changes to a read-only or temporary world. |
| `/swm settings <world>` | `swm.settings` | Shows the settings of a world. |
| `/swm set <world> <setting> <value>` | `swm.set` | Changes a setting. |
| `/swm gamerule <world> [rule] [value]` | `swm.gamerule` | Shows or changes game rules. The value `unset` removes one from `worlds.yml`. |
| `/swm setspawn <world> [x] [y] [z] [yaw]` | `swm.setspawn` | Changes the spawn point and the direction players look in. |
| `/swm goto <world> [player]` | `swm.goto` | Teleports you or someone else. |
| `/swm rename <world> <new name>` | `swm.rename` | Renames a world that is not loaded. |
| `/swm migrate <world> <source>` | `swm.migrate` | Moves a world to another data source. |
| `/swm list [slime] [page]` | `swm.worldlist` | Lists the loaded worlds. |
| `/swm dslist <source> [page]` | `swm.dslist` | Lists the worlds inside a data source. |
| `/swm delete <world> [source]` | `swm.deleteworld` | Deletes a world forever. Has to be entered twice. |
| `/swm reload` | `swm.reload` | Reloads `config.yml`, `worlds.yml` and `messages.yml`. |

Names can contain slashes, such as `bedwars/solo/map1`, to sort worlds into sub-folders. See
[using the plugin](docs/usage/using.md) for examples and [converting a world](docs/config/convert-world.md) for imports.

## Configuration

Everything is inside `plugins/SlimeWorldManager`.

**`sources.yml`** sets where worlds are stored: `file` (a folder, `slime_worlds` by default), `mysql` (MySQL or
MariaDB), `mongodb` and `redis`. Restart the server after changing it. Several servers can share one source. A world
is locked while a server uses it, so others can only load it if it is read-only.

**`config.yml`** contains the autosave interval, whether empty chunks are left out, the compression level, and whether
worlds are kept in memory.

**`messages.yml`** contains everything the plugin says, so you can [change or translate it](docs/config/messages.md).

**`worlds.yml`** lists the worlds. The commands add them for you. Everything but `source` is optional:

```yaml
worlds:
  lobby:
    source: file
    spawn: 0.5, 64, 0.5, 90
    difficulty: peaceful
    allowMonsters: false
    allowAnimals: false
    pvp: false
    environment: normal
    worldType: default
    defaultBiome: minecraft:plains
    loadOnStartup: true
    readOnly: true
    gameRules:
      doDaylightCycle: false
```

Changes to a `readOnly` world are lost once it is unloaded, or with `/swm reset`. There are also settings for the ender
dragon and for the area that is stored. [All settings are explained here](docs/config/configure-world.md).

### After a crash

Worlds that have changed are stored every five minutes, when they are unloaded and when the server stops. If the server
crashes, you lose what has changed since then. Lower `autosave-interval` to lose less, or turn off `in-memory-worlds`:
then the temporary folder of each loaded world is moved to `plugins/SlimeWorldManager/recovery` on the next start, and can
be imported under a new name.

### Metrics

The plugin sends anonymous statistics, such as the number of players and the server version, to
[bStats](https://bstats.org/plugin/bukkit/Revived%20Slime%20World%20Manager/36383). To turn that off for every plugin on
your server, set `enabled: false` inside `plugins/bStats/config.yml`.

## Updating from 3.1 or older

Replace the jar and restart the server. Your worlds and settings keep working. Loaded worlds are now kept in memory, even if your
`config.yml` is from an older version, which changes [what happens after a crash](#after-a-crash). To keep using folders,
add `in-memory-worlds: false` to `config.yml`.

## Coming from SWM or ASWM

The plugin name, folder, permissions and `worlds.yml` stay the same, so replace the jar and start the server.
**Back up your worlds first**: worlds are converted as soon as they are saved, and the old plugins can't read the result.

- `.slime` files made by SWM and ASWM (format version 1 to 9) can be loaded. Files made by AdvancedSlimePaper (version 10
  and up) can't.
- `/swm debug` is gone.
- `dragonBattle` is `false` by default, like before, so end worlds have no ender dragon unless you turn it on.
- Plugins that only use `SlimePlugin`, `SlimeLoader`, the events and the properties should work after being checked
  against the new API. The classes that exposed chunks as NBT (`SlimeChunk`, `SlimeChunkSection` and flow-nbt) and the
  deprecated `SlimeWorld.SlimeProperties` have been removed; use `SlimeProperties` and `SlimePropertyMap` instead.

## API

The API isn't on a public Maven repository. Run `./gradlew :api:publishToMavenLocal`, add `mavenLocal()` and depend on
`com.grinderwolf:slimeworldmanager-api:3.2.0` with the `provided` / `compileOnly` scope. Add `depend: [SlimeWorldManager]`
to your `plugin.yml`.

```java
SlimePlugin swm = (SlimePlugin) Bukkit.getPluginManager().getPlugin("SlimeWorldManager");
SlimeLoader loader = swm.getLoader("file");

SlimePropertyMap properties = new SlimePropertyMap();
properties.setValue(SlimeProperties.SPAWN_Y, 64);
properties.setValue(SlimeProperties.DIFFICULTY, "normal");

// Load a template once and keep it. Every copy shares its data
swm.asyncLoadWorld(loader, "arena", true, properties).thenAccept(loaded ->
        loaded.ifPresent(arena -> swm.asyncGenerateWorld(arena.clone("arena-1")).thenAccept(world -> {
            // world is an Optional<World>
        })));

// Later, on the main thread. The second argument is whether to store its changes.
swm.unloadWorld("arena-1", false);
```

`Bukkit.unloadWorld` works as well. Register your own `SlimeLoader` with `registerLoader` to store worlds elsewhere.
The [wiki](#wiki-overview) explains the rest, such as resetting worlds and managing `worlds.yml`.

## Planned

- Reading and editing the chunks of a world through the API, without loading it.
- Using a slime world as the main world.

## Building

You need JDK 17 or newer.

```
./gradlew build
```

The plugin ends up in `plugin/build/libs`. `build` also tests it against a real MariaDB server, and
in-memory stand-ins for MongoDB and Redis.
The world format is described in [FORMAT.md](FORMAT.md), and the old one in [LEGACY_SLIME_FORMAT.txt](LEGACY_SLIME_FORMAT.txt).

## Credits and license

Grinderwolf made Slime World Manager. Paul19988, Jools, SoapTurtle, Gerolmed, b0ykoe, Owen, ComputerNerd100 and other
contributors made Advanced Slime World Manager. The original Slime Region Format was designed by the Hypixel team.

Licensed under the [GNU General Public License v3](LICENSE), like the projects it is based on.
