# T6 Live QA Proof Plan

Live in-game QA for container content capture is **deferred**: another worker
owns the single minecraft-mod-mcp instance right now. This document is the
executable recipe for the worker who gets the instance (T17 regression tooling
will automate it; `qa/T17/containers/**` is where the proof artifacts land —
see `DEFERRED-live-qa.txt`).

The scenarios below verify exactly what the unit tests cannot: the packet →
mixin → manager → marks chain inside a real 1.20.1 client.

## Setup

- Launch a 1.20.1 Forge 47.3.0 client + vanilla server via minecraft-mod-mcp
  (`install_server`/`launch_server` + `launch_minecraft`, version `1.20.1`).
- Build: `gradlew clean build`, jar from `forge-1.20.1/build/libs/`.
- Game mode creative for placement convenience.

## Scenario 1 — opened chest's `Items` match (happy path)

1. Place two chests, A and B, ~5 blocks apart (record both coordinates).
2. Put known items into A (e.g. 3 stacks: stone 32, oak log 7, diamond 1) and
   into B (e.g. 1 stack: dirt 64) — from creative, then verify server-side
   content with `/data get block <pos>` if available.
3. **Open only chest A** (right-click it; wait for the GUI). Close it.
4. Trigger the export path (T10) over a small range covering both chests.
5. Assertions (record into `qa/T17/containers/opened-chest.md`):
   - Chest A's canonical NBT has an `Items` list whose per-slot
     `{id, Count}` match what was placed (slot order = chest slot order).
   - Chest B's canonical NBT has **no** `Items` (or an empty one).
   - The preflight listing (via the export summary once T10 lands, or
     `ContainerCaptureManager.get().preflightUnsynced(...)` in a debug
     harness) contains B's coordinates with decision `NOT_SYNCED` and does
     **not** contain A's coordinates.
   - `/chunkporter` capture logs contain no `[chunkporter] container capture
     failed in handle*` lines (evidence file `qa/T17/containers/logs.txt`).

## Scenario 2 — read-only block entity on the same path (failure path)

1. Place a **sign**, write text on it; also place a **jukebox** with a music
   disc and a **campfire** with food on it.
2. Open and close the sign (right-click opens its editor — same
   `handleOpenScreen` path).
3. Assertions (`qa/T17/containers/sign.log`):
   - No client crash (the sign's editor menu has no block-entity slots; the
     jukebox/campfire BEs carry item NBT through the baseline path).
   - Sign does not appear in the preflight listing
     (`NOT_CONTENT_BEARING`); jukebox with `RecordItem` and campfire with
     `Items` do appear as `NOT_SYNCED` (rather-list-more rule).

## Scenario 3 — generation invalidation (`qa/T17/containers/generation-invalidate-live.txt`)

1. Open chest A (synced per Scenario 1), close it, run the preflight: A is
   absent from the listing.
2. Force a new full chunk packet for A's chunk: move > view distance away and
   back (unloads + reloads the chunk), or `forceload remove`/re-add on the
   server, or teleport far and return.
3. Run the preflight again **without reopening A**:
   - A is listed again as `NOT_SYNCED` (new baseline generation invalidated
     the mark) — this is the live twin of unit tests
     `newBaselineGenerationInvalidatesOlderSnapshotsInThatChunk` /
     `generationInvalidationSparesOtherChunksSourcesAndCurrentGeneration`.
   - A's stale snapshot is still retrievable via `latestSnapshotFor` with the
     old timestamp (non-strict hint), while `snapshotFor` returns null.
4. Reopen A: preflight listing no longer contains A; `snapshotFor` returns
   the fresh snapshot with the new generation.

## Scenario 4 — BE-delta invalidation (second scene of the same evidence file)

1. With chest A synced (reopened in Scenario 3), have the server resend the
   chest's BE update tag without a new baseline. Easiest reliable trigger on
   vanilla: replace the block with `/setblock <pos> chest[facing=north]` —
   that fires a block update + BE data — or open B, put an item in it, and
   note the `ClientboundBlockEntityDataPacket` a viewer-less chest does NOT
   get (so use the `/setblock` route).
2. Assert the preflight lists A again (`NOT_SYNCED`) until it is reopened
   (unit-test twin: `invalidateAtDropsTheMarkButKeepsStaleHistory`).

## Scenario 5 — reconnect / session change

1. Sync chest A, disconnect, reconnect to the same server.
2. Assert the preflight lists A (session change cleared the marks) and
   `snapshotFor` is null even though the source id (host:port) is unchanged.

## Scenario 6 — double chest (slot attribution)

1. Place a double chest; put different items in both halves; open it by
   right-clicking the **west** half, then separately the **east** half.
2. Assert each half's snapshot only claims the indices 0–26 of its own half
   (the other half's slots were skipped by the `CompoundContainer` mapping),
   and both halves end up synced while a never-opened neighbor single chest
   stays listed.

## Evidence layout

```
qa/T17/containers/
  opened-chest.md          scenario 1 assertion results + NBT diff
  sign.log                  scenario 2 client log (no crash, listing output)
  generation-invalidate-live.txt   scenarios 3+4 transcript
  reconnect.txt             scenario 5 transcript
  double-chest.md           scenario 6 assertion results
  logs.txt                  full client log for the run
```
