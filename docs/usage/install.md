# Installing the plugin

You need a Spigot or Paper server from 1.8 to 26.3 (or a fork of them that keeps the Bukkit API), and the Java version
that server needs. Folia is not supported.

1. Download the newest jar from the [releases](https://github.com/UltimateIsMid/Revived-Slime-World-Manager/releases).
2. If you used SWM or ASWM before, back up your worlds. Then remove the old plugin jar, and the
   `-javaagent:slimeworldmanager-classmodifier.jar` part from your start command.
3. Put the new jar into the `plugins` folder.
4. Start the server. `/swm version` shows whether it worked.

There is only one jar. It doesn't depend on the Minecraft version, and nothing has to be added to the server itself.

## Updating

Replace the jar and restart the server. Don't use `/reload` or a plugin manager to do so.

Since version 3.2, loaded worlds are kept in memory. This changes [what happens after a crash](../config/how-it-works.md#after-a-crash).

Next: [create your first world](using.md)
