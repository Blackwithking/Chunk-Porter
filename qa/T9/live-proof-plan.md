# T9 live proof plan (deferred execution)

The T9 build is verified by unit tests and a full `clean build`; the live
in-game proof is deferred because another worker owns the single MCP
Minecraft instance (see `DEFERRED-live-qa.txt`). This file is the exact
sequence to run once the instance is free. Expected artifacts:
`qa/T9/server-log-absence.log` and `qa/T9/usage.png`, also reproduced by
the T17 harness under `qa/T17/server-log-absence/**`.

## Preconditions

- Client runs the T9 jar (chunkporter on the CLIENT only).
- Server is unmodded/vanilla (no chunkporter jar) so any server-side
  command trace would come from vanilla alone.
- Server log file: `<server>/logs/latest.log`, truncated or noted with a
  byte offset before the run.

## Sequence A — command stays local (happy path)

1. Join the server with the modded client.
2. MCP: `open_chat`
3. MCP: `type_text "/chunkporter cache info"` then submit (Enter).
4. Assert client chat HUD shows the stub line:
   `[Chunk Porter] cache is not available yet - implemented in T5.`
5. MCP: `open_chat`
6. MCP: `type_text "/chunkporter export --radius 4"` then submit.
7. Assert client chat HUD shows:
   `[Chunk Porter] export is not available yet - implemented in T10.`

## Sequence B — error path prints usage locally

1. MCP: `open_chat`
2. MCP: `type_text "/chunkporter"` then submit.
3. Assert the chat HUD shows `Missing subcommand.` followed by the usage
   block (`Usage: /chunkporter <subcommand> ...`).
4. Screenshot the chat HUD → `qa/T9/usage.png`.
5. MCP: `open_chat`
6. MCP: `type_text "/chunkporter frobnicate"` then submit.
7. Assert `Unknown subcommand 'frobnicate'.` + usage, locally only.

## Sequence C — server log absence (the guarantee)

1. Note the byte offset of `<server>/logs/latest.log`.
2. Run sequences A and B.
3. Read the log from the offset onward (server console output for the whole
   session). Save the excerpt to `qa/T9/server-log-absence.log`.
4. Assert the excerpt contains **no occurrence of `chunkporter`** — no
   `Unknown or incomplete command`, no command-dispatch line, nothing.
5. Negative control (proves the check can fail): type `/definitelynotacommand`
   in chat, then re-read the log. Vanilla MUST log an unknown-command error
   for it. If the control is absent, the log capture is broken and the
   absence assertion above is meaningless — fix the capture first.

## Why this proves the guarantee

Slash input on Forge 1.20.1 goes `ChatScreen#handleChatInput` →
`ClientPacketListener#sendCommand` → Forge
`ClientCommandHandler#runCommand(client dispatcher)`. Our registered
`chunkporter` node executes locally, `runCommand` returns true, and
`sendCommand` returns before `ServerboundChatCommandPacket` is built —
so no packet leaves the client and the server log cannot contain the
command. Wiring evidence: `qa/T9/interception-wiring.txt`.
