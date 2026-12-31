# Managing worlds.yml

`getWorldConfigs()` reads and changes [worlds.yml](../config/configure-world.md). Only use it on the main thread.

```java
WorldConfigs configs = swm.getWorldConfigs();

// Add a world
WorldConfig config = new WorldConfig("file", properties);
config.setLoadOnStartup(true);
config.setReadOnly(true);
configs.set("arena", config);

// Change one
WorldConfig lobby = configs.get("lobby"); // null if there is none
lobby.getProperties().setValue(SlimeProperties.PVP, false);
configs.set("lobby", lobby);

configs.remove("old-arena");
```

- `set` and `remove` write the file right away.
- `get` returns a copy. Call `set`, or nothing changes.
- This only changes the file, never a loaded or stored world.
- `get` and `set` throw an `IllegalArgumentException` if a setting isn't valid.
