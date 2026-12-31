# Using the plugin

## Creating a world

```
/swm create lobby file
/swm goto lobby
```

`file` is the [data source](../config/setup-data-sources.md) the world is stored in. The new world is empty, apart from
a single block to stand on. An environment and a biome can be added:

```
/swm create arena file the_end
/swm create oasis file normal desert
```

Do you already have a world? See [converting a world](../config/convert-world.md).

## Worlds in sub-folders

Names can contain slashes. With the `file` data source, these worlds end up in sub-folders:

```
/swm create bedwars/solo/map1 file
```

A world can't be inside another one that is loaded, so `bedwars` and `bedwars/solo` can be stored, but not loaded at
the same time.

## Templates

There are two ways to use one world many times:

- `/swm load-template <template> <world>` loads a **temporary** copy. It's never stored, and gone once it's unloaded.
- `/swm clone <template> <world>` makes a **new world** that is stored on its own.

Copies are made from the stored version of the template. If the template is loaded and you just changed it, run
`/swm save` first. Temporary copies share the data of the template, so they're cheap.

## Resetting a map

Set a map to read-only, and changes to it are never stored:

```
/swm set bedwars/solo/map1 readOnly true
/swm unload bedwars/solo/map1
/swm load bedwars/solo/map1
```

From then on, `/swm reset bedwars/solo/map1` brings back the stored version after every game. Players inside are moved
to the main world. Temporary copies can be reset, too. Settings that have been changed since the world was loaded take
effect.

To edit the map, set `readOnly` back to `false` and load it again.

## Renaming a world

```
/swm unload lobby
/swm rename lobby hub
/swm load hub
```

The name also decides which sub-folder a world is in, so `/swm rename map1 bedwars/solo/map1` moves it there. Its settings
inside `worlds.yml` are kept.

## Settings and game rules

```
/swm settings lobby
/swm set lobby difficulty peaceful
/swm gamerule lobby doDaylightCycle false
```

These change the world right away and remember it inside `worlds.yml`. Some settings need the world to be loaded again;
the command tells you. All of them are described in [configuring worlds](../config/configure-world.md).

## Where players arrive

`/swm setspawn <world>` uses the place you're standing at and the direction you're looking in. From the console, use
`/swm setspawn <world> <x> <y> <z> [yaw]`.

`/swm goto` always uses the direction. For players that arrive in another way, it depends on whether the server can store
the direction of a spawn point.

See [all commands](commands-and-permissions.md).
