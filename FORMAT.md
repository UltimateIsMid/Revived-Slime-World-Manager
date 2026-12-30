# World format

Worlds are stored as one blob, which is a `.slime` file or a database entry. Numbers are big endian, and strings
are written like Java's `DataOutput.writeUTF` does.

| Type | Content |
| --- | --- |
| int | Magic number `0x5253574D` ("RSWM") |
| byte | Format version, currently `1` |
| int | Minecraft data version of the chunks, or `0` for 1.8, which had none |
| zstd frame | Everything below, with a checksum |

Inside the zstd frame:

| Type | Content |
| --- | --- |
| int + bytes | Length and content of an uncompressed NBT compound with the world's properties, UUID and state (game rules, time, weather and world border) |
| byte | Number of folders |

For every folder:

| Type | Content |
| --- | --- |
| string | Name: `region`, `entities` or `poi` |
| int | Number of chunks |

For every chunk:

| Type | Content |
| --- | --- |
| int | Chunk X |
| int | Chunk Z |
| int + bytes | Length and content of the uncompressed NBT that the server stored inside its region file |

Chunks are kept exactly as the server wrote them, so this format doesn't change when Minecraft's chunk format does.
