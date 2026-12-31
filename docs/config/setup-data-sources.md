# Setting up data sources

Data sources are the places where worlds are stored. They're configured in
`plugins/SlimeWorldManager/sources.yml`. **Restart the server** after changing it.

| Name | What it is |
| --- | --- |
| `file` | A folder on your server. Always available. |
| `mysql` | A MySQL or MariaDB database. |
| `mongodb` | A MongoDB database. |
| `redis` | A Redis server. |

The names are what you use for `<source>` in commands and for `source` in `worlds.yml`. Other plugins can
[add more](../api/use-data-source.md).

## file

`path` is the folder, `slime_worlds` by default. It can also be the path of a folder outside of the server. Every world is
a file ending with `.slime`. Worlds with slashes in their names are inside sub-folders.

To use a `.slime` file from somewhere else, copy it into the folder and run `/swm add <world> file`.

## mysql, mongodb and redis

Set `enabled` to `true` and fill in the address and login. Tables and collections are created for you. For `mysql`, the
database itself has to exist. If you need special options, `sqlUrl` and `uri` replace the single values.

Large worlds may need a higher `max_allowed_packet` in MySQL.

## Using one source on several servers

Several servers can use the same source. While a server uses a world, it's locked, so no other server can load it
and overwrite its changes. Read-only worlds aren't locked, and can be loaded everywhere at once.

If a server crashes, its locks inside a database run out after five minutes.

## Moving a world

`/swm migrate <world> <new source>` moves a world, and changes its `source` inside `worlds.yml`. Unload it first.
