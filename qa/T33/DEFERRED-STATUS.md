# T33 — deferred live-game evidence status

**Task:** T33 — 1.12.2 adapter layer and build chain (start of the numeric-ID era).

## Delivered in T33 (verified, not deferred)

- `core` package `com.chunkporter.core.legacyid`: full 1.12.2 ↔ canonical
  conversion (numeric ids + `Add` nibble array + metadata, reversible versioned
  legacy item representation, verbatim biome passthrough, batched missing-id
  errors). Unit-tested by `LegacyNumericCodecTest` (10 tests, green in
  `:core:test`) plus the golden binary fixture
  `core/src/test/resources/golden/legacy-1.12.2.nbt`.
- Evidence `qa/T33/roundtrip-PASS` and `qa/T33/missing-id.txt`, produced by
  `qa/T33/LegacyFixtureTool12.java` compiled **and run under the JDK 8
  toolchain** against the `core` classes (Java 8 runtime proof).
- Standalone build chain `legacy-1.12.2/` (ForgeGradle 2.3 / Gradle 4.9 /
  JDK 8 / MCP stable_39 / Forge 1.12.2-14.23.5.2847), loader glue
  (`RegistrySnapshotAdapter`, `ChunkPorterMod`), documented in
  `docs/porting-notes.md` §9. Build log: `qa/T33/build-1122.log`.
- `docs/era-1.12.md` era documentation.

## Deferred to T34 (with reason)

- **Live in-game regression** (export from a running 1.12.2 client/server,
  import into a new 1.12.2 world, in-game nbtdiff): T33 delivers the conversion
  engine, the registry glue and the build chain; the chunk-packet capture layer
  (`SPacketChunkData` hook via coremod/ASM — 1.12.2 Forge has no Mixin support
  and no packet events) and the canonical→region import writer are T34
  deliverables. There is deliberately no in-game flow to drive in T33, so a
  live-game PASS is **not claimed here and would be fabricated evidence**.
  T34's harness run (per plan: full-flow regression PASS `qa/T34/verdict-PASS`)
  covers this.
- Modded-world fixture from a real 1.12.2 modpack (e.g. a Create-class 1.12.2
  mod): the golden fixture is synthetic but covers the required cases
  (`Add` array with modded ids 307/271/4095, chest orientation metadata, stone
  subtype, furnace facing, damaged tool durability Damage, mod item subtype
  Damage, string-id item). A real fixed-seed modded world capture is T34 scope
  (same precedent as T28, whose synthetic fixtures were accepted with the real
  round trip deferred to the version modules).

## Status

**T33 core deliverables complete; live-game regression deferred to T34 by
design (not blocked).** Nothing in this file is a fabricated PASS.
