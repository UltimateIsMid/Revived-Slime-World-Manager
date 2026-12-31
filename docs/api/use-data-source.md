# Adding a data source

Implement `SlimeLoader` to store worlds somewhere else, and register it:

```java
swm.registerLoader("s3", new S3Loader());
```

Afterwards, `s3` can be used like the built-in ones in commands and in `worlds.yml`. Worlds with `loadOnStartup` are loaded before your
plugin is enabled though, so load worlds from your data source yourself.

| Method | What it has to do |
| --- | --- |
| `loadWorld(name, readOnly)` | Return what was stored. Unless `readOnly` is set, lock the world, or throw a `WorldInUseException` if it's locked. |
| `saveWorld(name, bytes, lock)` | Store the bytes and replace older ones. Lock the world if `lock` is set. |
| `worldExists(name)` | Return whether there's a world with that name. |
| `listWorlds()` | Return all names. |
| `isWorldLocked(name)` | Return whether someone uses the world. |
| `unlockWorld(name)` | Release the lock. |
| `deleteWorld(name)` | Delete the world and its lock. |

- Throw an `UnknownWorldException` if there's no world with that name.
- Most methods are called in the background, and by several threads at once.
- **Names can contain slashes.** If they're used as file names, make sure that works.
- Store new data completely before replacing the old one, so a crash can't leave half a world.
- Locks have to survive as long as the server runs, but not forever after a crash. The built-in databases store the time
  of the lock, renew it regularly, and ignore locks older than five minutes.
