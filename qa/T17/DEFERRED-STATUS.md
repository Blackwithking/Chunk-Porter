# T17 deferred QA topics — status

Every deferred topic now has a runnable harness script under
`qa/harness/scripts/` (phase 1, offline). All topics are **SCRIPTED** and await
the live run once the fix branch merges; the final PASS/FAIL verdict is a
separate follow-up dispatch.

| Topic | Script | Planned artifacts (`qa/T17/<topic>/`) | Status |
|---|---|---|---|
| flow-export-import | `qa/harness/scripts/flow-export-import.script` | `client-summary.txt`, `qa-flow.cport`, `qa-flow-target.cport`, screenshots, `nbtdiff.txt` (tools/nbtdiff) | SCRIPTED — awaiting live run after fix merge |
| entities | `qa/harness/scripts/entities.script` | `client-summary.txt`, `qa-entities.cport`, screenshots, `cport-summary.txt` (tools/cport-summary) | SCRIPTED — awaiting live run after fix merge |
| server-log-absence | `qa/harness/scripts/server-log-absence.script` | `client-summary.txt`, screenshots | SCRIPTED — awaiting live run after fix merge |
| containers | `qa/harness/scripts/containers.script` | `client-summary.txt`, `qa-containers.cport`, screenshots (merge evidence is in the summary's log lines) | SCRIPTED — awaiting live run after fix merge |
| info | `qa/harness/scripts/info.script` | `client-summary.txt`, screenshots | SCRIPTED — awaiting live run after fix merge |
| into-current | `qa/harness/scripts/into-current.script` | `client-summary.txt`, screenshots (pins the current "not available yet - implemented in T14" stub; re-run after the T14 merge for the real flow) | SCRIPTED — awaiting live run after fix merge |
| server-export | `qa/harness/scripts/server-export.script` + console script `server-export/non-op-and-cap.txt` | `client-summary.txt`, screenshots; console-side `server-summary.txt` already captured (HARNESS-PASS, 3/3) | SCRIPTED — awaiting live run after fix merge |
| streaming | `qa/harness/scripts/streaming.script` | `client-summary.txt`, screenshots (guard: T16 streaming is not in the t17 tree; post-merge assertions are listed in the script header) | SCRIPTED — awaiting live run after fix merge |
| pause-buttons | `qa/harness/scripts/pause-buttons.script` | `client-summary.txt`, screenshots (stages the imported singleplayer world; the button click needs the operator or a future harness directive) | SCRIPTED — awaiting live run after fix merge |
| import-live | `qa/harness/scripts/import-live.script` | `client-summary.txt`, `qa-live-target.cport`, screenshots, `saves/qa-t17-live` dir check | SCRIPTED — awaiting live run after fix merge |

## Known defects the live run is waiting on (owned by the fix branch)

1. Client export executed while the player was not yet in the world (NPE) and
   the resulting `assert-file` timeouts — fixed by ordering every script
   `connect` → `wait-world` → `wait 200` → commands, plus the production fix.
2. Empty-entities region on the dedicated-server export (`run-up` returned 0) —
   production fix in progress.

## How to run

See `qa/harness/README.md` ("Running it" and "Topic scripts"): build the
`chunkporterqa` jar, copy it next to the production jar, launch the client with
`-Dchunkporter.qa.script` / `-Dchunkporter.qa.out`, launch the dedicated server
the same way for console scripts. Each summary ends with `HARNESS-PASS` or
`HARNESS-FAIL`.
