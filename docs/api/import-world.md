# Importing worlds

This converts a traditional world folder. It isn't changed, and must not be loaded.

```java
swm.asyncImportWorld(new File("castle"), "castle", loader).whenComplete((nothing, error) -> { /* ... */ });
```

The world is stored afterwards, but not loaded or added to `worlds.yml`. See [loading worlds](load-world.md) and
[worlds.yml](world-configs.md).

What can go wrong: `WorldAlreadyExistsException`, `InvalidWorldException` (not a world folder, or no chunks), `WorldLoadedException`,
and `WorldTooBigException` (not enough memory).
