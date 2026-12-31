# Converting a world

Traditional worlds, which are folders with a `region` folder and a `level.dat`, need to be imported once:

1. Unload the world, or stop the server that uses it.
2. Run `/swm import <path to the folder> <source> [name]`, for example `/swm import /home/me/castle file castle`.
   The path can't contain spaces.
3. The world is added to `worlds.yml`. Load it with `/swm load castle`.

The original folder isn't changed. If the slime world has the same name as a world folder inside your server, move that
folder away before loading it. The plugin never replaces folders it didn't create.

The import takes over blocks, entities, the spawn point, the difficulty, the game rules and the time. Player data and maps
stay behind.

## Big worlds

Slime worlds are always loaded and stored as a whole. If the region files have more than 50 MB, you're warned and have
to use the command a second time. It's better to make the world smaller first, for example by
removing everything around your map with [MCA Selector](https://github.com/Querz/mcaselector).

## Nether and End

A world folder can contain several dimensions. The importer uses the first one it finds, starting with the overworld. To import the Nether of
such a world, copy its `DIM-1` folder and import the copy.

## Worlds that already are slime worlds

- `.slime` files of SWM and ASWM (version 1 to 9) are converted when they are loaded and saved. Copy the file into the folder of the
  `file` source and run `/swm add <world> file`.
- Files made by AdvancedSlimePaper (version 10 and up) can't be read. Export them to a normal world there, and import that.
