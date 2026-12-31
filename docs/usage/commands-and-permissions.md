# Commands and permissions

`/swm` can also be written as `/rswm` or `/aswm`. `<needed>` arguments are required, `[others]` can be left out.

| Command | Permission | |
| --- | --- | --- |
| `/swm help` | none | Lists the commands. |
| `/swm version` | none | Shows the plugin version. |
| `/swm create <world> <source> [environment] [biome]` | `swm.createworld` | Creates an empty world. |
| `/swm import <path> <source> [name]` | `swm.importworld` | Converts a traditional world and adds it to `worlds.yml`. |
| `/swm add <world> <source>` | `swm.addworld` | Adds a world that is already stored to `worlds.yml`. |
| `/swm load <world>` | `swm.loadworld` | Loads a world from `worlds.yml`. |
| `/swm load-template <template> <world>` | `swm.loadworld.template` | Loads a temporary copy that is never stored. |
| `/swm clone <template> <world> [source]` | `swm.cloneworld` | Clones a world and stores the clone. |
| `/swm save <world>` | `swm.saveworld` | Stores a loaded world. |
| `/swm unload <world>` | `swm.unloadworld` | Stores and unloads a world. |
| `/swm reset <world>` | `swm.reset` | Undoes all changes to a read-only or temporary world. |
| `/swm settings <world>` | `swm.settings` | Shows the settings of a world. |
| `/swm set <world> <setting> <value>` | `swm.set` | Changes a setting. |
| `/swm gamerule <world> [rule] [value]` | `swm.gamerule` | Shows or changes game rules. The value `unset` removes one from `worlds.yml`. |
| `/swm setspawn <world> [x] [y] [z] [yaw]` | `swm.setspawn` | Changes the spawn point and the direction players look in. |
| `/swm goto <world> [player]` | `swm.goto` | Teleports you or someone else. |
| `/swm rename <world> <new name>` | `swm.rename` | Renames a world that is not loaded. |
| `/swm migrate <world> <source>` | `swm.migrate` | Moves a world to another data source. |
| `/swm list [slime] [page]` | `swm.worldlist` | Lists the loaded worlds. |
| `/swm dslist <source> [page]` | `swm.dslist` | Lists the worlds inside a data source. |
| `/swm delete <world> [source]` | `swm.deleteworld` | Deletes a world forever. Has to be entered twice. |
| `/swm reload` | `swm.reload` | Reloads `config.yml`, `worlds.yml` and `messages.yml`. |

`swm.*` contains every permission. Operators have all of them by default.

`<source>` is the name of a [data source](../config/setup-data-sources.md), such as `file`. What `/swm set` can
change is listed in [configuring worlds](../config/configure-world.md).
