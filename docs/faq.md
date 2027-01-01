# FAQ

### Which versions are supported?

Spigot and Paper from 1.8 to 26.3, with the same jar. The README lists the
[versions that were tested](../README.md#tested-versions). Folia is not supported.

### Do I need a special server jar or a Java agent?

No. If you still have the one of SWM or ASWM in your start command, remove it.

### Can the main world be a slime world?

No. The server loads the world from `level-name` before any plugin. Use a small, empty main world, and send players to
your slime world when they join. We're planning to look into this.

### Can I use it for survival worlds?

You can, but shouldn't. A slime world is always loaded and stored as a whole.

### Does it work with Multiverse and other world plugins?

Slime worlds are normal Bukkit worlds once they're loaded, so most plugins can use them. Don't let another plugin load
or delete them, and don't add them to its list of worlds to load.

### Why does the ender dragon not appear?

`dragonBattle` is `false` by default. Use `/swm set <world> dragonBattle true` and load the world again. This setting had
no effect before version 3.1.

### Why are blocks missing after a restart?

Either the world is read-only, or they're outside of its `saveBounds`. `/swm settings <world>` shows both.

### What is lost if the server crashes?

Everything that has changed since the last automatic save, so up to five minutes by default.
[This can be changed](config/how-it-works.md#after-a-crash).

### "It's being used by another server"

The world is locked. If the server that used it crashed, wait five minutes.

### "There already is a folder"

Your server has a normal world folder with the same name. The plugin never replaces it. Move it away, or use another
name.

### Can I go back to an older Minecraft version?

No. The server upgrades worlds to its own version, and nothing can undo that. The plugin refuses to load worlds from a
newer version, so they aren't damaged. Keep a backup.

### Can I go back to SWM, ASWM or AdvancedSlimePaper?

Not with the same files, since worlds are stored in a new format.
