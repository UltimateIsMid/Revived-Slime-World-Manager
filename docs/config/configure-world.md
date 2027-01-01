# Configuring worlds

`plugins/SlimeWorldManager/worlds.yml` lists your worlds. `/swm create`, `/swm import`, `/swm add` and `/swm clone` add
them for you, and most settings can be changed with `/swm set`. If you edit the file yourself, run `/swm reload`
afterwards and load the world again.

```yaml
worlds:
  bedwars/solo/map1:
    source: file
    spawn: 0.5, 64, 0.5, 90
    difficulty: peaceful
    allowMonsters: false
    allowAnimals: false
    pvp: true
    dragonBattle: false
    environment: normal
    worldType: default
    defaultBiome: minecraft:plains
    saveBounds: -8, -8, 7, 7
    loadOnStartup: true
    readOnly: false
    gameRules:
      doDaylightCycle: false
      randomTickSpeed: 0
```

Only `source` is required.

| Setting | Default | What it does | `/swm set` applies it |
| --- | --- | --- | --- |
| `source` | `file` | The [data source](setup-data-sources.md) the world is in. | use `/swm migrate` |
| `spawn` | `0.5, 255, 0.5` | The spawn point: x, y, z and the direction to look in (yaw), which can be left out. | use `/swm setspawn` |
| `difficulty` | `peaceful` | `peaceful`, `easy`, `normal` or `hard`. | right away |
| `allowMonsters` | `true` | Whether monsters spawn. | right away |
| `allowAnimals` | `true` | Whether animals spawn. | right away |
| `pvp` | `true` | Whether players can hurt each other. | right away |
| `saveBounds` | none | Which chunks are stored. See below. `none` removes the limit. | right away |
| `dragonBattle` | `false` | Whether `the_end` worlds have an ender dragon, on 1.9 and newer. | next load |
| `environment` | `normal` | `normal`, `nether` or `the_end`. | next load |
| `worldType` | `default` | `default`, `flat`, `large_biomes`, `amplified` and so on. There is no terrain generation, so it hardly matters. | next load |
| `defaultBiome` | `minecraft:plains` | The biome of chunks that don't exist yet. | next load |
| `loadOnStartup` | `true` | Whether the world is loaded when the server starts. | next start |
| `readOnly` | `false` | If `true`, changes are lost when the world is unloaded. | next load |
| `gameRules` | none | Game rules that are set every time the world is loaded. | use `/swm gamerule` |

## Game rules

All game rules are stored inside the world, no matter how they're changed. The ones inside `worlds.yml` win when the world
is loaded. So if you change such a rule with `/gamerule`, that only lasts until the world is loaded again.

Names from older or newer versions are understood, for example both `doDaylightCycle` and `advance_time`.
`/swm gamerule <world> <rule> unset` removes a rule from `worlds.yml`.

## Save limits

`saveBounds: minX, minZ, maxX, maxZ` keeps only the chunks between these corners, including the corners. Everything
outside is **forgotten** when the world is stored. This keeps a map small if players or machines create chunks around it.

These are **chunk** coordinates. Divide block coordinates by 16 and round down, or look at the *Chunk* line of the F3
screen. `-8, -8, 7, 7` stands for the blocks from -128 to 127.

## config.yml

| Setting | Default | What it does |
| --- | --- | --- |
| `autosave-interval` | `5` | Minutes between two saves of worlds that have changed. `0` turns it off. |
| `prune-empty-chunks` | `true` | Leaves out chunks without any blocks and entities. Custom biomes of empty chunks are lost. |
| `compression-level` | `3` | From `1` (fastest) to `19` (smallest). |
| `in-memory-worlds` | `true` | Keeps loaded worlds in memory instead of a temporary folder. [More about it](how-it-works.md#memory-or-folders). |
