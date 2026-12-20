# T17 live regression — status after the 2026-12-20 live pass

Verdict: **PASS** (see `qa/T17/verdict-PASS`). Every topic script now has a live run ending in
`HARNESS-PASS` on the SRG Forge 1.20.1 client/server (vanilla + Chunk Porter + QA harness).

| Topic | Script | Result | Evidence |
|---|---|---|---|
| flow-export-import | `qa/harness/scripts/flow-export-import.script` | HARNESS-PASS 18/18 | `qa/T17/flow-export-import/`, `qa/T17/full-report/` |
| server-export | `qa/T17/server-export/server-summary.txt` | HARNESS-PASS 3/3 | `qa/T17/server-export/` |
| containers | `qa/harness/scripts/containers.script` | HARNESS-PASS 12/12 | `qa/T17/containers/` |
| info | `qa/harness/scripts/info.script` | HARNESS-PASS 8/8 | `qa/T17/info/` |
| entities | `qa/harness/scripts/entities.script` | HARNESS-PASS 7/7 | `qa/T17/entities/` |
| server-log-absence | `qa/harness/scripts/server-log-absence.script` | HARNESS-PASS 10/10 | `qa/T17/server-log-absence/` |
| streaming | `qa/harness/scripts/streaming.script` | HARNESS-PASS 7/7 | `qa/T17/streaming/` |
| pause-buttons | `qa/harness/scripts/pause-buttons.script` | HARNESS-PASS 10/10 | `qa/T17/pause-buttons/` |

## Still deferred / not covered by this pass

1. **Modded test pack (Create, StorageDrawers, Touhou Little Maid, Waystones)** — this QA instance is
   vanilla + Chunk Porter + harness. The modded block-entity preflight assertion (a) is exercised by
   core unit tests (`PreflightRules`) and moves to the T18 imported-pack run; this pass does not
   claim it on a live modded server.
2. **pause-buttons click-through** — the topic imports a world and screenshots it; pressing the
   "Return to Server or World" half of the dual pause menu and checking the return path is left as
   a visual/manual follow-up (the button layout itself is covered by T40 unit tests).
3. **MCP-driven run** — this session had no minecraft-mod-mcp tools; the game was launched directly
   through `qa/harness/gen-client-launch.mjs` + the dedicated server `run-qa.bat`, equivalent
   command lines.

## How to run (reproducible)

See `qa/harness/README.md` and `gen-client-launch.mjs`. Each topic:
1. copy the topic script to `<game>/qa-run/client-script.txt`;
2. start the dedicated server (`run-qa.bat`, jar + harness jar in its `mods/`);
3. after `Done (` + ~10 s, run `client-launch.bat` (production + harness jars in `C:\Users\18508\.minecraft\mods`);
4. the summary lands in `<game>/qa-run/client-summary.txt`, ending in `HARNESS-PASS`/`HARNESS-FAIL`.

Note: the first `connecting` attempt intermittently stalls in the Forge FML handshake (~1 in 3 runs);
restarting the server and relaunching the client clears it.

## Product defects fixed during this pass

- `ContainerCaptureManager`: identical-state `ClientboundBlockUpdatePacket` re-sync invalidated a
  freshly captured chest snapshot → now ignored unless the block state actually changes.
- `ExportExecutor` (Forge 1.20.1 / NeoForge 1.21.1): operator-export forwarding re-entered the
  client command handler (StackOverflowError) → now sends the command packet directly.
