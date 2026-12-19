# Server-to-client transfer (T16)

A server-side export (`/chunkporter export radius <r>` or `rect ...`, OP level
2) writes a `.cport` into `<save>/chunkporter/exports/` and then streams that
file to the player who requested it. The client reassembles it into
`<gameDir>/chunkporter/exports/`, verifies the SHA-256 and only then exposes it
as a normal `.cport` ready for `/chunkporter import`.

The protocol itself is pure Java in `com.chunkporter.core.transfer`; the Forge
1.20.1 channel (`com.chunkporter.forge.network`) only carries encoded frames.

## Frames

A transfer is exactly one HEADER, `totalFrames` DATA frames and one END. All
integers are big-endian; the hash is 64 lower-case ASCII hexadecimal characters.

```
HEADER: kind 0 | nameLen:int | name:nameLen UTF-8 | totalFrames:int |
        totalBytes:long | sha256:64
DATA  : kind 1 | index:int | payloadLen:int | payload:payloadLen
END   : kind 2 | frameCount:int | sha256:64
```

Exact overhead (excluding any outer transport length prefix):

| Frame | Overhead | Maximum total |
|---|---|---|
| HEADER | `81 + nameLen` bytes | `209` bytes (name capped at 128 ASCII chars) |
| DATA | exactly `9` bytes | `32 777` bytes (32 KiB payload) |
| END | exactly `69` bytes | `69` bytes |

Raw DATA payload never exceeds **32 KiB** (`TransferFrame.MAX_DATA_BYTES`).
File names are validated by `TransferFrame.isSafeFileName`: ASCII letters,
digits, `.`, `-`, `_`, no leading dot, no `..`, at most 128 characters, and a
`.cport` suffix. A malicious or buggy sender cannot escape the exports
directory.

The client rejects, with an explicit `TransferException.Reason`:

| Condition | Reason |
|---|---|
| DATA with a lower index than expected | `DUPLICATE` |
| DATA that skips an index | `OUT_OF_ORDER` |
| second HEADER / second END | `DUPLICATE` |
| DATA before HEADER, DATA after END | `UNEXPECTED_FRAME` |
| payload past the announced byte count, extra frame | `OVERSIZE` |
| END count/byte mismatch, short stream, short file | `TRUNCATED` |
| END hash echo differs, or assembled file hash differs | `HASH_MISMATCH` |

## Flow control

The server keeps at most **8 unacknowledged DATA frames** in flight
(`ChunkPorterChannel.WINDOW_FRAMES`). The client sends one `TransferAckMessage`
after each frame is written to the part file; every ack dispatches more frames
until the window is full again. The END frame follows the last DATA frame on
the same ordered channel, so it can never overtake data.

A session with no ack for **30 seconds** is aborted (the client is told to drop
its part file). A player logout closes the session, releases the file handle
and sends nothing. The server reads the file on demand (32 KiB per frame), so
memory use per transfer is one window, not the whole export.

## Part files and commit

```
<gameDir>/chunkporter/exports/
  <name>.cport                       final, verified file
  tmp/<name>.<transferId>.part       in-flight transfer
```

The client writes into `tmp/`, and only after the END frame agrees with the
HEADER does `PartFileLifecycle.commit` move the file onto its final name:
`ATOMIC_MOVE` first, with a `REPLACE_EXISTING` fallback for filesystems that
cannot replace atomically. A killed client therefore leaves a `.part` but never
a half-written `.cport`.

At client startup (`FMLClientSetupEvent`), part files older than **6 hours**
(`PartFileLifecycle.DEFAULT_STALE_MILLIS`) are deleted. A fresh part is left
alone in case another game instance is still writing it. The cleanup only ever
touches `*.part` files.

## Reachability

The client dispatcher claims every `/chunkporter` line, so `ExportExecutor`
recognizes the server-owned positional forms (`export radius <r>`,
`export rect <x1> <z1> <x2> <z2>`, no flags) and forwards them to the server
with `ClientPacketListener#sendCommand`. The local flag forms (`--radius`,
`--rect`, `--name`, `--strict`) keep running entirely on the client.

When the server export finishes it calls `ChunkPorterChannel.sendExport` with
the requesting `ServerPlayer`. A console export has no player and stays on
disk; a client without the channel (vanilla or another loader) is logged and
skipped. The server file is never deleted automatically.

## No resume in v1

There is no partial-range request and no resume: an interrupted transfer starts
again from frame 0 on the next command. A `.part` left by the interruption is
removed by startup cleanup. This is deliberate for v1; resuming would require
server-side transfer IDs, range requests and client-side session persistence.
