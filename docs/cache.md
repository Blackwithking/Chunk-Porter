# The recording cache (T5)

While you play, Chunk Porter records every chunk packet the server sends into a
persistent disk cache. `/chunkporter cache info` and `/chunkporter cache clear`
inspect and empty it.

## Layout

```
<gameDir>/chunkporter/cache/
  manifest.json                                  bucket index (see below)
  <encoded bucket>/<x>_<z>.nbt.gz               one gzip NBT document per chunk column
```

The root is `<gameDir>/chunkporter/cache` by default. For a test instance (or
before the TOML config lands in T19) it can be relocated with the JVM flag
`-Dchunkporter.cache.dir=<path>`; a relative path resolves against the game
directory.

One bucket holds every chunk recorded from one server (or singleplayer save) in one
dimension: the bucket is the `(sourceId, dimensionId)` pair the recording layer
uses — `host:port` for multiplayer, the save-directory name for singleplayer, and
the dimension id (e.g. `minecraft:overworld`) as the second field.

## Bucket name encoding

The bucket directory name is the pair encoded so it is a **legal, reversible
Windows path segment**: every character in `[ \ / : * ? " < > | % ]` and every
ISO control character is replaced by `%XX` (uppercase hex); everything else —
including CJK save names — stays literal. `127.0.0.1:25565` becomes
`127.0.0.1%3A25565`. A trailing space or dot is escaped too, because Windows
silently strips those from path segments. The two fields are joined by `%%`,
which can never occur inside an encoded field (every `%` there starts a `%XX`
triple), so decoding is unambiguous. Example:

```
127.0.0.1%3A25565%%minecraft%3Aoverworld/10_-5.nbt.gz
```

## Entry documents

Each `<x>_<z>.nbt.gz` is envelope version 1 around the recording model's captured
chunk: `{EnvelopeVersion:1, SourceId, Dim, X, Z, SavedAtMillis, Generation,
Baseline, Deltas}`. The baseline carries its **full registry snapshot** (the
numeric block-state/biome id mapping of the recording session), so an entry stays
decodable after a restart or a datapack reload. Writes are atomic: temp file +
move, one small rewrite per captured event. A new full chunk packet for the same
column overwrites the file and clears its delta log; a chunk being unloaded keeps
the file (persistence is the point) and only drops the in-memory working copy.

## Manifest

`manifest.json` maps each encoded bucket name to
`{sourceId, dimensionId, lastWriteMillis}` and is rewritten atomically on every
capture. It is an index of convenience: bucket identity lives in the directory
names, so a corrupt manifest is reported once and rebuilt — it never costs the
cache.

## `cache clear` semantics

Clear deletes every bucket directory and the manifest. Chunks recorded after the
clear simply start filling the cache again. Entries from an older session are
gone for good.

## Low disk and unwritable roots

After every capture the repository checks usable space at the root; below
**1 GiB** it warns **once per game session** (log only — no chat spam) and keeps
recording. If the root cannot be created or written at all (read-only directory,
disk issue), the repository degrades to in-memory-only: capture keeps working,
`cache info` reports the in-memory entries, nothing crashes, and one warning is
logged. Corrupt or truncated entry files are skipped with a warning when read;
they never abort a session.

## Debug capture

The T4 debug dump sink (`<gameDir>/chunkporter/debug/...`, one document per event
without registry snapshots) is still available for diagnostics: launch with
`-Dchunkporter.capture.debug=true`. In that mode the persistent cache is not
written and `cache info` says so.
