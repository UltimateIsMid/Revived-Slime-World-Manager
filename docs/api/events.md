# Events

| Event | Can be cancelled | When |
| --- | --- | --- |
| `PreGenerateWorldEvent` | yes | Before a world is added to the server. |
| `PostGenerateWorldEvent` | | After that. |
| `AsyncPreLoadWorldEvent`, `AsyncPostLoadWorldEvent` | the first one | `asyncLoadWorld` |
| `AsyncPreCreateEmptyWorldEvent`, `AsyncPostCreateEmptyWorldEvent` | the first one | `asyncCreateEmptyWorld` |
| `AsyncPreGetWorldEvent`, `AsyncPostGetWorldEvent` | the first one | `asyncGetWorld` |
| `AsyncPreImportWorldEvent`, `AsyncPostImportWorldEvent` | the first one | `asyncImportWorld` |
| `AsyncPreMigrateWorldEvent`, `AsyncPostMigrateWorldEvent` | the first one | `asyncMigrateWorld` |

The two generate events are called on the main thread, and for every slime world. The `Async` ones are called in the
background, and only by the methods in the table. So don't rely on them to notice every world: commands don't always use
these methods.

```java
@EventHandler
public void onGenerate(PostGenerateWorldEvent event) {
    World world = Bukkit.getWorld(event.getSlimeWorld().getName());
}
```

There is no event for unloading. Use Bukkit's `WorldUnloadEvent`.
