# How worlds are loaded and stored

This plugin lets the server load and save chunks like it always does. It only changes where they come from: the server
reads and writes them in memory, instead of inside a world folder.

1. **Read** (in the background): the world is read from its data source and decompressed.
2. **Prepare** (in the background): a small folder for files such as `level.dat` is created. It never contains chunks.
3. **Generate** (on the main thread): the server creates the world, and gets its chunks from memory.
4. **Save**: the server saves its chunks into memory, on the main thread. The plugin then packs them into one compressed file
   in the background, and stores it if something has changed.
5. **Unload**: the same once more, and the small folder is deleted.

Commands and the `async` methods of the [API](../api/load-world.md) work like this. `loadOnStartup` worlds are loaded on the
main thread while the server starts.

## What to expect

- Step 3 can't leave the main thread, because no server allows that. It's the reason for a short lag when a world is loaded.
- Loading the same template repeatedly skips most of step 1, since its data stays in memory as long as it's used.
- Load the chunks of an arena in the background before players join, for example with Paper's `getChunkAtAsync`. That's
  usually what takes the longest.
- Big worlds make step 4 slow. Use [save limits](configure-world.md#save-limits), or make the world read-only.
- `/locate biome` doesn't find anything inside slime worlds on 1.17 and newer. In return, the server doesn't search for
  places for strongholds whenever a world is loaded.

## Memory or folders

| Minecraft | Chunks of loaded worlds |
| --- | --- |
| 1.8 to 1.12 | in memory (the very first Spigot 1.8 builds use a folder) |
| 1.13 to 1.17 | in a temporary folder |
| 1.18 and newer | in memory |

With `in-memory-worlds: false` inside `config.yml`, chunks are written to a temporary world folder on every version. Creating and
unloading worlds is slower then, but more can be [recovered after a crash](#after-a-crash). If a future server version
or a fork changes too much, the plugin uses folders by itself and says so in the log.

## After a crash

Worlds are stored every five minutes, unless nothing has changed. What happens to newer changes depends on where the chunks
were:

- **In memory:** they're lost. Lower `autosave-interval` inside `config.yml` to lose less.
- **In a folder:** the folder of each world that was loaded is moved to `plugins/SlimeWorldManager/recovery` on the next
  start. If the stored version misses something, [import](convert-world.md) that folder with a new name. Delete the ones
  you don't need.

If storing a world fails while the server is running, its chunks are written to such a folder in both cases.
