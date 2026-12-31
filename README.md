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

## How it works, and what that means for you

Older versions replaced the server's internal chunk code, and needed to be rewritten for every Minecraft version.
This one doesn't touch it. When a world is loaded, its chunks are unpacked into a temporary world folder and the
server loads that like any other world. When it is saved, the folder is packed into a single compressed file again,
and once it is unloaded the folder is deleted.

- **Supports many versions with one jar**, and custom server builds that keep the Bukkit API and the usual world format.
- **Worlds are upgraded by the server itself**, so a world stored on 1.8 can be loaded on 26.3. As with every
  Minecraft world, there is no way back to an older version. Trying to do so is refused.
- **It's made for small worlds**, such as lobbies, minigame maps and islands. A world is always loaded and stored as a
  whole, so big survival worlds need a lot of memory and can make the server lag whenever they're stored.
- **Loaded worlds use some disk space.** They are not purely held in memory like in ASWM, so worlds are written to
  the disk when they load, and the server's own chunk saving still applies.
- **Copies are cheap.** All copies of a template share its data, so opening the same arena many times doesn't read it
  from scratch each time.
- **The main world** (`level-name`) can't be a slime world, because the server loads it before any plugin.
- **Only existing chunks are stored.** Everything else is empty; there is no terrain generation.
- Player data, maps, scoreboards and the like belong to the main world and aren't part of a slime world.

## Tested versions

Creating, saving, unloading, reloading, cloning, templates, the Nether and End environments, deleting and restarting
were checked on real servers of these versions:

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
| `/swm create <world> <source> [environment]` | `swm.createworld` | Creates an empty world. |
| `/swm import <path> <source> [name]` | `swm.importworld` | Converts a traditional world. |
| `/swm load <world>` | `swm.loadworld` | Loads a world from `worlds.yml`. |
| `/swm load-template <template> <world>` | `swm.loadworld.template` | Loads a temporary copy that is never stored. |
| `/swm clone <template> <world> [source]` | `swm.cloneworld` | Clones a world and stores the clone. |
| `/swm save <world>` | `swm.saveworld` | Stores a loaded world. |
| `/swm unload <world>` | `swm.unloadworld` | Stores and unloads a world. |
| `/swm migrate <world> <source>` | `swm.migrate` | Moves a world to another data source. |
| `/swm setspawn <world> [x] [y] [z]` | `swm.setspawn` | Changes the spawn point. |
| `/swm goto <world> [player]` | `swm.goto` | Teleports you or someone else. |
| `/swm list [slime] [page]` | `swm.worldlist` | Lists the loaded worlds. |
| `/swm dslist <source> [page]` | `swm.dslist` | Lists the worlds inside a data source. |
| `/swm delete <world> [source]` | `swm.deleteworld` | Deletes a world forever. Has to be entered twice. |
| `/swm reload` | `swm.reload` | Reloads `config.yml` and `worlds.yml`. |

### Importing a world

Unload the world or stop the server that uses it, then run `/swm import <path to its folder> file <name>`. The original
folder is left alone. If the new name is the same as the name of a folder inside your server, move that folder away before
loading the slime world. The plugin never replaces folders it didn't create.

## Configuration

Everything is inside `plugins/SlimeWorldManager`.

**`sources.yml`** sets where worlds are stored: `file` (a folder, `slime_worlds` by default), `mysql` (MySQL or
MariaDB), `mongodb` and `redis`. Restart the server after changing it. Several servers can share one source. A world
is locked while a server uses it, so others can only load it if it is read-only.

**`config.yml`** contains the autosave interval, whether empty chunks are left out, and the compression level.

**`worlds.yml`** lists the worlds. The commands add them for you. Everything but `source` is optional:

```yaml
worlds:
  lobby:
    source: file
    spawn: 0.5, 64, 0.5
    difficulty: peaceful
    allowMonsters: false
    allowAnimals: false
    pvp: false
    environment: normal
    worldType: default
    defaultBiome: minecraft:plains
    loadOnStartup: true
    readOnly: true
```

Changes to a `readOnly` world are lost once it is unloaded.

### After a crash

Worlds that have changed are stored every five minutes, when they are unloaded and when the server stops. If the server crashes, the
temporary folder of each loaded world is moved to `plugins/SlimeWorldManager/recovery` on the next start. If the stored
version misses something, import that folder under a new name.

### Metrics

The plugin sends anonymous statistics, such as the number of players and the server version, to
[bStats](https://bstats.org/plugin/bukkit/Revived%20Slime%20World%20Manager/36383). To turn that off for every plugin on
your server, set `enabled: false` inside `plugins/bStats/config.yml`.

## Coming from SWM or ASWM

The plugin name, folder, permissions and `worlds.yml` stay the same, so replace the jar and start the server.
**Back up your worlds first**: worlds are converted as soon as they are saved, and the old plugins can't read the result.

- `.slime` files made by SWM and ASWM (format version 1 to 9) can be loaded. Files made by AdvancedSlimePaper (version 10
  and up) can't.
- `/swm debug` is gone.
- Plugins that only use `SlimePlugin`, `SlimeLoader`, the events and the properties should work after being checked
  against the new API. The classes that exposed chunks as NBT (`SlimeChunk`, `SlimeChunkSection` and flow-nbt) and the
  deprecated `SlimeWorld.SlimeProperties` have been removed; use `SlimeProperties` and `SlimePropertyMap` instead.

## API

The API isn't on a public Maven repository. Run `./gradlew :api:publishToMavenLocal`, add `mavenLocal()` and depend on
`com.grinderwolf:slimeworldmanager-api:3.0.2` with the `provided` / `compileOnly` scope. Add `depend: [SlimeWorldManager]`
to your `plugin.yml`.

```java
SlimePlugin swm = (SlimePlugin) Bukkit.getPluginManager().getPlugin("SlimeWorldManager");
SlimeLoader loader = swm.getLoader("file");

SlimePropertyMap properties = new SlimePropertyMap();
properties.setValue(SlimeProperties.SPAWN_Y, 64);
properties.setValue(SlimeProperties.DIFFICULTY, "normal");

// Load a template once and keep it. Every copy shares its data, and is generated without writing files on the main thread
swm.asyncLoadWorld(loader, "arena", true, properties).thenAccept(loaded ->
        loaded.ifPresent(arena -> swm.asyncGenerateWorld(arena.clone("arena-1")).thenAccept(world -> {
            // world is an Optional<World>
        })));

// Later, on the main thread. The second argument is whether to store its changes.
swm.unloadWorld("arena-1", false);
```

`Bukkit.unloadWorld` works as well. Register your own `SlimeLoader` with `registerLoader` to store worlds elsewhere.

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
