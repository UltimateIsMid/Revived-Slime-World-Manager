# How worlds are loaded and stored

This plugin doesn't change the server. It lets the server do what it always does, with a world folder that only exists
while the world is loaded.

1. **Read** (in the background): the world is read from its data source and decompressed.
2. **Unpack** (in the background): its chunks are written into a temporary world folder.
3. **Generate** (on the main thread): the server loads that folder like any other world.
4. **Save**: the server writes its chunks into the folder, on the main thread. The plugin then packs the folder into one compressed file
   in the background, and stores it if something has changed.
5. **Unload**: the same once more, and the folder is deleted.

Commands and the `async` methods of the [API](../api/load-world.md) work like this. `loadOnStartup` worlds are loaded on the
main thread while the server starts.

## What to expect

- Step 3 can't leave the main thread, because no server allows that. It's the reason for a short lag when a world is loaded.
- Loading the same template repeatedly skips most of step 1, since its data stays in memory as long as it's used.
- Big worlds make step 4 slow. Use [save limits](configure-world.md#save-limits), or make the world read-only.

## After a crash

The temporary folder of each world that was loaded is moved to `plugins/SlimeWorldManager/recovery` on the next start.
If the stored version misses something, [import](convert-world.md) that folder with a new name. Delete the ones
you don't need.
