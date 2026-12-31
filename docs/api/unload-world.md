# Saving, unloading and resetting worlds

Call these on the main thread. Each returns a future that's done when everything is stored.

## Saving

```java
swm.saveWorld("lobby");
```

Worlds that changed are saved from time to time and when they're unloaded, so you rarely need this.

## Unloading

```java
swm.unloadWorld("arena-1", false).thenAccept(unloaded -> { /* ... */ });
```

The second argument is whether to store its changes. The result is `false` if the server refuses, which usually means that there
are players inside. `Bukkit.unloadWorld` works as well.

## Resetting

```java
swm.resetWorld("arena-1").whenComplete((world, error) -> { /* ... */ });
```

This undoes every change since the world was loaded. The stored version is read again, or the template
of a temporary copy is used. It only works for worlds that never store their changes: read-only ones, and copies made with
`clone(name)`. Otherwise it throws an `IllegalArgumentException`.

Move all players out first. If someone is inside, the future fails and nothing happens. The old `World` object
can't be used anymore; the future contains the new one.
