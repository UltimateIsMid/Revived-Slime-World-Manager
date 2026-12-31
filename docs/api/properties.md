# World properties

A `SlimePropertyMap` contains the settings of a world. Everything that isn't set has a default value.

```java
SlimePropertyMap properties = new SlimePropertyMap();
properties.setValue(SlimeProperties.DIFFICULTY, "normal");
properties.setValue(SlimeProperties.SPAWN_Y, 64);
properties.setValue(SlimeProperties.SPAWN_YAW, 90F);
properties.setValue(SlimeProperties.GAME_RULES, Collections.singletonMap("doDaylightCycle", "false"));
```

| Property | Type | Default |
| --- | --- | --- |
| `SPAWN_X`, `SPAWN_Y`, `SPAWN_Z` | `Integer` | `0`, `255`, `0` |
| `SPAWN_YAW` | `Float` | `0` |
| `DIFFICULTY` | `String` | `"peaceful"` |
| `ALLOW_MONSTERS`, `ALLOW_ANIMALS` | `Boolean` | `true` |
| `PVP` | `Boolean` | `true` |
| `DRAGON_BATTLE` | `Boolean` | `false` |
| `ENVIRONMENT` | `String` | `"normal"` |
| `WORLD_TYPE` | `String` | `"default"` |
| `DEFAULT_BIOME` | `String` | `"minecraft:plains"` |
| `GAME_RULES` | `Map<String, String>` | empty |
| `SHOULD_LIMIT_SAVE` | `Boolean` | `false` |
| `SAVE_MIN_X`, `SAVE_MIN_Z`, `SAVE_MAX_X`, `SAVE_MAX_Z` | `Integer` | `0` |

They mean the same as in [worlds.yml](../config/configure-world.md). The save limits are chunk coordinates, include both
corners, and only count if `SHOULD_LIMIT_SAVE` is `true`. `setValue` throws an `IllegalArgumentException` if a value isn't
allowed.

Properties are stored with the world. The ones you pass when loading a world replace the stored ones.

`SlimeWorld#getPropertyMap()` returns the properties of a loaded world. The save limits can be changed there at any time.
The others are only applied when the world is generated, so use the methods of the Bukkit `World` in the meantime.
