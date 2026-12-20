# T29 deferred / not-yet-true status

T29 ships the 1.14.4 Forge target (`forge-1.14.4`). This file separates what is
verified on this machine from what the QA harness must prove later.

## Verified in T29 (this machine)

- `:forge-1.14.4:compileJava` and `:forge-1.14.4:build` green (build log:
  `qa/T29/build.log`): jar produced, `reobfJar` ran, `MixinConfigs:
  chunkporter.mixins.json` in the manifest, `chunkporter.refmap.json` inside the
  jar carrying all 9 hooked handler SRG names (verified by unpacking the jar).
- Mixin targets verified member-by-member with `javap` against
  `forge-1.14.4-28.2.28-srg.jar` (see `forge-1.14.4/mixin-mappings.tsrg`):
  `handleLevelChunk`=`func_147263_a`, `handleChunkBlocksUpdate`=`func_147287_a`,
  `handleBlockUpdate`=`func_147234_a`, `handleBlockEntityData`=`func_147273_a`,
  `handleForgetLevelChunk`=`func_184326_a`, `handleOpenScreen`=`func_217272_a`,
  `handleContainerContent`=`func_147241_a`,
  `handleContainerSetSlot`=`func_147266_a`, `handleContainerClose`=`func_147276_a`,
  `DoubleSidedInventory.container1/2`=`field_70477_b`/`field_70478_c`.
- Module tests green: `:forge-1.14.4:test` — 29 tests, 0 failures (config
  validation, i18n parity, T13 offline round trip through real `RegionFile`s,
  T14 backup/rollback/abort/placement proofs). Evidence copies under
  `qa/T29/t13/` and `qa/T29/t14/` (test-named files, written by the module test
  run itself).
- `:core:test` green — 402 tests, 0 failures (`qa/T29/core-test.log`).
- Java 8 runtime verification (`qa/T29/java8.txt`): the Temurin 1.8.0_514 JDK
  compiles and runs a probe against the shipped `core` classes (major version 52)
  AND the forge-1.14.4 glue classes (major version 52), and the golden 1.14.4
  fixture (`core/src/test/resources/golden/legacy-1.14.4.nbt`) converts through
  `LegacySectionCodec.toCanonical` inside the Java 8 JVM.

## Deferred (needs a machine that can launch 1.14.4)

1. **Live in-game regression (full flow).** The MCP launcher cannot run 1.14.4 in
   this session, so the harness round trip recorded in the plan (`qa/T29/verdict-PASS`)
   is NOT produced here and is NOT fabricated. What a later harness run must prove:
   - 1.14.4 client joins a server: chunk capture arms, baselines land in the
     recording cache, mixins fire without crashing (the refmap/manifest checks
     above only prove static wiring, not runtime injection).
   - `/chunkporter export` on a 1.14.4 client produces a `.cport` whose canonical
     chunks convert through `LegacySectionCodec` (the wire-section parser for the
     1.14 buffer layout ships in this target's capture path and is unit-covered
     only indirectly through the golden fixture).
   - `/chunkporter import` creates a world through the 1.14.4
     `SaveFormat/SaveHandler/selectLevel` chain with the writer's spawn, loads it,
     and the relight wait converges.
   - pause-menu return-to-source splits `IngameMenuScreen` (1.14.4 String-message
     buttons; the translation-based key match is locale-sensitive — the harness
     must try at least one non-English locale).
   - `--into-current` against an open 1.14.4 save, backup + rollback included.
2. **Modded-server export** (`/chunkporter export` on a dedicated 1.14.4 server):
   registered via `FMLServerStartingEvent`, never exercised live here.
3. **The T16 transfer channel** against a real 1.14.4 client (channel registration
   and frame layout are compile-verified; the flow is loader-era-independent but
   the 1.14 runtime check is deferred).

No live PASS is claimed anywhere in this task. Everything above this section is
static or offline verification only.
