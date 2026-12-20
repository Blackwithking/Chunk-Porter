# Chunk Porter QA harness

`forge-qa-harness/` is a **test-only** Forge 1.20.1 mod (`modid = chunkporterqa`) that
drives the production mod's commands from inside the game. It is a separate Gradle
module and a separate jar: it is never bundled into `chunkporter`, and it does
nothing at all unless a `-Dchunkporter.qa.*` system property is present.

## Why a separate mod (the SRG input workaround)

The MCP input tools (`open_chat`, `type_text`, `press_key`, `execute_command`) use
Java reflection against Mojang-mapped member names. The production game runs on the
SRG names produced by Forge's runtime remapping, so those reflective lookups miss and
the tools cannot type into the game. Earlier workers worked around it with an
in-mod command caller; this module is the documented, reusable version of that.

The harness calls the **same code path a player uses**:

* client: `net.minecraftforge.client.ClientCommandHandler.runCommand("chunkporter …")` —
  the exact dispatcher `ClientPacketListener#sendCommand` consults for a typed
  `/chunkporter` line (so the local command is consumed client-side and never reaches
  the server);
* normal server commands: `ClientPacketListener#sendCommand("…")` from the client;
* dedicated server: `MinecraftServer#getCommands().performPrefixedCommand(source, "…")`,
  once as a console source (permission 4) and once with the source clamped to
  permission 0 for the non-OP denial check.

Everything is reflection-free and runs on the game's own thread.

## Running it

Build the harness jar and copy it next to the production jar:

```powershell
.\gradlew.bat :forge-qa-harness:build
Copy-Item forge-qa-harness\build\libs\chunkporterqa-1.0.0-qa.jar `
          "$env:USERPROFILE\.minecraft\mods\"
```

Client launch (MCP `launch_minecraft`, or any launcher) with:

```
-Dchunkporter.qa.script=C:\path\to\client-script.txt
-Dchunkporter.qa.out=C:\path\to\client-summary.txt
```

Dedicated server launch with:

```
-Dchunkporter.qa.server=C:\path\to\server-script.txt
-Dchunkporter.qa.out=C:\path\to\server-summary.txt
```

The summary file is rewritten after every assertion, so a crash still leaves a
partial log. The final line is `HARNESS-PASS` or `HARNESS-FAIL`.

## Client script directives

One directive per line; blank lines and `#` comments are skipped. Paths are resolved
against the game directory when relative (the client game directory is the usual
`.minecraft`).

| Directive | Meaning |
|---|---|
| `wait <ticks>` | Pause the script for N ticks (20 ticks = 1 s). |
| `wait-world <ticks>` | Wait until a level and player exist. |
| `wait-singleplayer <ticks>` | Wait until an integrated-server world is loaded. |
| `wait-leave <ticks>` | Wait until the previous level is gone. |
| `cmd <command>` | Run a client-local command through Forge's dispatcher. |
| `send <command>` | Send a normal command to the connected server. |
| `use <x> <y> <z>` | Right-click the block (used to open the chest for container capture). |
| `screenshot <name>` | Save `screenshots/<name>.png`. |
| `assert-file <path> [ticks]` | PASS when the file appears (default timeout 600 ticks). |
| `assert-dir <path> [ticks]` | PASS when the directory appears. |
| `assert-no-file <path>` | PASS when the path is absent. |
| `assert-log-absent <path> <text>` | PASS when the log file exists and lacks the text. |
| `assert-log-contains <path> <text>` | PASS when the log file contains the text. |
| `log <text>` | Info line in the summary. |
| `finish` | Write `HARNESS-PASS`/`HARNESS-FAIL` and stop the script. |
| `stop` | Finish, then shut the client down gracefully (saves the world). |

## Server script directives

| Directive | Meaning |
|---|---|
| `wait <ticks>` | Delay before the next step. |
| `run <command>` | Run as console (permission 4), record the result. |
| `run-up <command>` | PASS when the command returns > 0 (successful export). |
| `run-down <command>` | PASS when the command returns 0 (refused/cap). |
| `run-low <command>` | Run with permission 0 and suppressed output; PASS when denied (result 0). |
| `log <text>` / `finish` | As above. |

## What the T17 scripts cover

`qa/T17/full-report/` contains the exact scripts used. The client script joins a
flat vanilla server, places a chest (opened once), a named armour stand, a named pig,
an item frame and distinctive blocks in several chunks, exports radius 4, imports
the result into a new singleplayer world, waits for the relight, exports that world
again and stops. The server script exercises the OP-only disk export, the non-OP
denial and the over-cap refusal.

The resulting `.cport` files are compared with `tools/nbtdiff`; the imported
world's saved region files are checked with `RegionLightCheck`; `CportSummary`
prints the entity and block-entity evidence.

## Topic scripts (`qa/harness/scripts/`)

One script per deferred QA topic. They are the reusable, per-topic version of the
one-shot `qa/T17/full-report/` scripts: same directives, ordered so the client is
in a world before any command runs (`connect` → `wait-world` → `wait 200` → steps),
each ending in the machine-readable `SUMMARY passed=… failed=…` + `HARNESS-PASS`/
`HARNESS-FAIL` block. Run one with
`-Dchunkporter.qa.script=C:\...\qa\harness\scripts\<topic>.script`
and `-Dchunkporter.qa.out=C:\...\qa\T17\<topic>\client-summary.txt`.

Shared prerequisites:

* QA server: the MCP launcher's flat void world (baseline stone layer at y=-64)
  with the baseline content described in the scripts' headers (chests at
  9,-64,9 and 11,-64,9, closed chests at 1,-60,0 and 3,-60,3, planks at 6,-60,5
  with an item frame, named armour stand, named pig).
* The QA player is opped on that server (gamerule/tp need op level 2).
* Absolute paths in `server-log-absence.script`, `server-export.script` and
  `streaming.script` point at the MCP launcher's fixed install layout
  (`C:\Users\18508\AppData\Roaming\.minecraft\mcp_launcher\…`); adjust them if
  the server directory moved.
* Topic scripts that import reuse earlier exports (`qa-containers.cport`,
  `qa-flow.cport`, `qa-live.cport`): run `containers.script`/`flow-export-import.script`
  first, or copy any `.cport` into `<gameDir>/chunkporter/exports/`.
* `import-live.script` uses `--name qa-t17-live`; delete a stale
  `saves/qa-t17-live*` directory first or expect a `-2` clash suffix.

| Script | Topic | Proves | Artifacts under `qa/T17/` |
|---|---|---|---|
| `flow-export-import.script` | flow-export-import | The full round trip: join, open the baseline chest, export radius 4, hand the file to the new-world import (which itself leaves the server session), re-open the imported chest, re-export. | `flow-export-import/`: `client-summary.txt`, `qa-flow.cport`, `qa-flow-target.cport`, screenshots, `nbtdiff.txt` (tools/nbtdiff on the pair) |
| `entities.script` | entities | Named armour stand, named pig and item frame are in range while the export runs; entity detail is printed offline with tools/cport-summary. | `entities/`: `client-summary.txt`, `qa-entities.cport`, screenshots, `cport-summary.txt` |
| `server-log-absence.script` | server-log-absence | Client-local `/chunkporter` commands leave zero trace in the dedicated server log (T9 property), with a positive control on the client log. | `server-log-absence/`: `client-summary.txt`, screenshots |
| `containers.script` | containers | The opened chest at 9,-64,9 merges; the closed chest at 11,-64,9 is listed as unsynced; the export file is written. | `containers/`: `client-summary.txt`, `qa-containers.cport`, screenshots |
| `info.script` | info | `/chunkporter info` prints the header fields (`FormatVersion:`, `Chunks:`, `ModFingerprint:`) plus the usage/missing-file error paths. | `info/`: `client-summary.txt`, screenshots |
| `into-current.script` | into-current | `--into-current` is recognised and answered client-side; this tree still answers with the "not available yet - implemented in T14" stub, which the script pins. | `into-current/`: `client-summary.txt`, screenshots |
| `server-export.script` | server-export | The operator-side forwarded export (`send chunkporter export radius 4`) reaches the dedicated server and produces the logged export line; console-side denial/cap checks are already captured in `server-export/server-summary.txt`. | `server-export/`: `client-summary.txt`, screenshots |
| `streaming.script` | streaming | Guard while T16 is not merged: the forwarded server export still works and the client never reports a streamed receipt (`server export received`). Post-merge assertions are listed in the script header. | `streaming/`: `client-summary.txt`, screenshots |
| `pause-buttons.script` | pause-buttons | The import flow stages a singleplayer world (the pause-button surface this tree has); the split buttons themselves need the operator or a future harness directive. | `pause-buttons/`: `client-summary.txt`, screenshots |
| `import-live.script` | import-live | Standalone import half: waits out the relight, asserts the created save directory (`saves/qa-t17-live`), re-exports the imported world. | `import-live/`: `client-summary.txt`, `qa-live-target.cport`, screenshots |

Status of every topic (SCRIPTED, awaiting the live run after the fix merge) is
tracked in `qa/T17/DEFERRED-STATUS.md`.

The harness summary is the machine verdict; the offline tools are the content
verdict: `tools/nbtdiff` compares source vs target `.cport` NBT, `RegionLightCheck`
validates the imported world's saved region files, and `CportSummary` prints the
entity and block-entity evidence from any `.cport`.
