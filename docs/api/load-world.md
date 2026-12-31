# Loading and creating worlds

That takes two steps. *Loading* reads a world, and *generating* adds it to the server.

```java
SlimeLoader loader = swm.getLoader("file"); // null if there's no such data source, or it's turned off

swm.asyncLoadWorld(loader, "lobby", false, properties)
        .thenCompose(loaded -> swm.asyncGenerateWorld(loaded.get()))
        .whenComplete((world, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Failed to load the lobby", error);
            }
        });
```

The third argument is whether the world is read-only. If it isn't, it's locked, and nobody else can use it until it's
unloaded. Both futures contain an empty `Optional` if another plugin has cancelled the [event](events.md).

What can go wrong: `UnknownWorldException`, `WorldInUseException`, `CorruptedWorldException` and `NewerFormatException` (stored by a
newer version). They may be wrapped inside a `CompletionException`.

## Creating an empty world

```java
swm.asyncCreateEmptyWorld(loader, "games/arena", false, properties)
        .thenCompose(created -> swm.asyncGenerateWorld(created.get()));
```

## Copies of a template

Load the template once as a read-only world, and keep it. Copies share its data:

```java
SlimeWorld template = ...; // from asyncLoadWorld(loader, "arena", true, properties)

swm.asyncGenerateWorld(template.clone("arena-1"));
swm.asyncGenerateWorld(template.clone("arena-2"));
```

These copies are never stored. `template.clone("castle", loader)` creates one that is stored as a new world. This
writes to the data source, so don't call it on the main thread.

## Getting worlds

`swm.getWorld("lobby")` and `swm.getLoadedWorlds()` return the worlds that have been loaded.
