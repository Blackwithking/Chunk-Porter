# Chunk Porter command reference

Every `/chunkporter ...` line is handled by your client first, and works on
any server, including vanilla servers with no mods installed. The one
exception is the operator form `export radius ...` / `export rect ...` (no
flags), which the client forwards to a server that runs the mod; see
"Server-side export" below.

## The command is handled locally

Forge 1.20.1 splits chat input before anything else sees it: lines starting
with `/` go to `ClientPacketListener#sendCommand`, everything else to
`#sendChat`. Chunk Porter registers a `chunkporter` node in Forge's
**client** command dispatcher (`RegisterClientCommandsEvent`). When your
line matches, Forge's `ClientCommandHandler#runCommand` executes it
locally and `sendCommand` returns before the outgoing
`ServerboundChatCommandPacket` is ever constructed — so for everything
except the operator form below, the server's `logs/latest.log` contains no
trace of the command. Lines that are not `/chunkporter ...` are untouched
and behave exactly like vanilla.

## Subcommands

| Subcommand | Purpose | Implementation |
|---|---|---|
| `export` | Export recorded chunks to a `.cport` file | T10 (stub in T9) |
| `cache` | Inspect or clear the recording cache | T5 |
| `info` | Show the header of a `.cport` file | T11 (stub in T9) |
| `import` | Import a `.cport` file into a world | T13/T14 (stub in T9) |
| `preflight` | List unsynced containers in a range | T6/T10 (stub in T9) |

T9 delivers the framework itself: parsing, validation, usage errors and
routing. Each subcommand currently answers with an honest
"not available yet" line naming the todo that implements it.

## Which commands need an open world

`export`, `preflight` and `import` work with the world you are standing in, so
they must be run inside a loaded world. Run from the title screen (or while a
world is still loading) they answer with

```
[Chunk Porter] you must be inside a world to run this command
```

and change nothing. `--into-current` additionally refuses when the open world
is hosted on a server, because it rewrites a local save.

`info` only reads a `.cport` file and `cache info` / `cache clear` only touch
the recording cache on disk, so both stay usable outside a world.

### `export`

```
/chunkporter export --radius <r> | --rect <x1> <z1> <x2> <z2> [--name <name>] [--strict]
```

| Flag | Values | Meaning |
|---|---|---|
| `--radius <r>` | 1 integer | Square range of radius `r` chunks around the current position |
| `--rect <x1> <z1> <x2> <z2>` | 4 integers | Block-coordinate rectangle (corner order irrelevant) |
| `--name <name>` | 1 token | Output file name (no spaces) |
| `--strict` | none | Refuse the export while unsynced containers exist |

Exactly one of `--radius` / `--rect` selects the range.

```
/chunkporter export --radius 4
/chunkporter export --rect 0 0 15 15 --name my_base --strict
```

### `cache`

```
/chunkporter cache info
/chunkporter cache clear
```

No flags. `info` reports the persistent recording cache: bucket count, chunk
count, total size on disk, and one line per bucket with its source, dimension,
chunk count and size (at most 8 bucket lines, then a count of the rest).
`clear` empties the cache — every bucket directory and the manifest — and
reports what was removed; `info` then reports an empty cache. Chunks recorded
after a clear start filling it again. With `-Dchunkporter.capture.debug=true`
the persistent cache is disabled and both commands say so.

### `info`

```
/chunkporter info <file>
```

No flags. `<file>` is a `.cport` file in `.minecraft/chunkporter/exports/`.

```
/chunkporter info cport-overworld.cport
```

### `import`

```
/chunkporter import <file> [--into-current] [--at <x> <z> | --to-origin] [--name <name>]
```

| Flag | Values | Meaning |
|---|---|---|
| `--into-current` | none | Import into the currently open singleplayer save instead of creating a new one |
| `--at <x> <z>` | 2 integers | New world: place the range center there. `--into-current`: place the imported range's min corner there |
| `--to-origin` | none | New world: translate the range center to the origin. `--into-current`: place the imported range's min corner at block `(0, 0)` |
| `--name <name>` | 1 token | New-world name override (no spaces); ignored by `--into-current`, which keeps the open world's name |

**`--at` and `--to-origin` are mutually exclusive.** Giving both is a
parse error (`error.flag_conflict`), reported before anything runs.

```
/chunkporter import cport-overworld.cport
/chunkporter import cport-overworld.cport --into-current --at 100 -50
/chunkporter import cport-overworld.cport --into-current --to-origin
/chunkporter import cport-overworld.cport --name moved_base
```

#### `--into-current` is a transaction

`--into-current` rewrites the save the player is standing in, so it runs as one
all-or-nothing step:

1. The `.cport`, its dimension, biomes and section window are validated **while the
   world is still open**, so a bad file never costs the session.
2. The client saves and quits, and waits until the integrated server has fully shut
   down - no region file is touched while a chunk map is loading or saving it.
3. Every `region/` and `entities/` file the import will touch (and only those) is
   copied into `<world>/region-backup-<yyyyMMdd-HHmmss>/`, and every copy is checked
   against the original by size and SHA-256. **If any copy fails, the import is
   aborted before a single region file is modified.**
4. The chunks are written offline by the same writer the new-world import uses.
5. The world is reopened.

If step 4 fails half way, the verified backup is restored before the failure is
reported, so the save is either fully imported or exactly as it was. The backup
directory is **never deleted automatically**; it stays next to the save for manual
recovery (restoring it is `RegionBackupPlan.rollback(worldDir, backupDir)`, exposed
for a future restore command).

### `preflight`

```
/chunkporter preflight --radius <r> | --rect <x1> <z1> <x2> <z2> [--strict]
```

Same range flags as `export`, plus `--strict`. Lists containers in the
range whose contents have not been synchronized from the server yet.

```
/chunkporter preflight --radius 8
/chunkporter preflight --rect -64 -64 64 64 --strict
```

## Server-side export (operators only)

In addition to the client-local commands above, the server registers an
operator-only export that reads the save directly:

```
/chunkporter export radius <r>
/chunkporter export rect <x1> <z1> <x2> <z2>
```

Both forms require permission level 2 (OP). `radius` is centered on the
executing player's chunk and therefore needs a player source; `rect` takes
**chunk coordinates** and also works from the server console.

The server export force-loads each chunk, serializes it with vanilla's
`ChunkSerializer` (block states, biomes, block entities, scheduled ticks,
structures, heightmaps and every other persistent field), and adds the
chunk's entities from the dimension's `entities/` region — plus any still-live
entity not yet flushed — before writing the canonical `.cport` chunk. The
file lands in `<save>/chunkporter/exports/` as
`server-<dimension>-<range>-<timestamp>.cport`, and the command source gets
a summary with the chunk and entity counts.

The range is capped by `maxExportChunks` in `chunkporter-server.toml`
(default `4096`, a 64×64 chunk area). An over-cap request is rejected before
any chunk is loaded, and the error names the actual chunk count, the current
limit and the config key.

From a client that has the mod installed, the positional forms above are
forwarded to the server automatically: the client dispatcher recognizes
`export radius <r>` and `export rect <x1> <z1> <x2> <z2>` (no flags) and sends
the line to the server, so the operator command is reachable without typing it
in the server console. The flag forms (`--radius`, `--rect`, ...) remain
client-local.

After the export completes, the server streams the file to the requesting
player (8-frame ack window, SHA-256 verified) and the client reports
`server export received: <file> ... Import with /chunkporter import <file>`.
See `docs/transfer.md`. A console export, or a client without the mod, leaves
the file only on the server at `<save>/chunkporter/exports/`.

## Errors

All errors are printed locally, followed by the usage block:

- missing subcommand (`/chunkporter` alone) → usage
- unknown subcommand → the offending token is named
- unknown flag (or a flag not allowed on that subcommand) → the flag is named
- `--rect` with fewer than 4 values, `--at` with fewer than 2, a
  non-integer where an integer is required → the flag and value are named
- `--at` together with `--to-origin` → conflict error

## Limitations (v1)

- **No tab completion.** The command accepts a free-form tail; v1 provides
  no suggestions. Documented as a known gap, not an oversight.
- Usage/error text is English fallback only. Message keys are stable, so
  zh_cn/en_us localization lands with the i18n work (T19) without parser
  changes.
- Case sensitive: type `/chunkporter` in lowercase. `/Chunkporter` and
  `/chunkporterx` are not claimed and pass through to the server like any
  other unknown command.
