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
