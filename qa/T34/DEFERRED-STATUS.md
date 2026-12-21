# T34 — deferred live-game evidence status

**Task:** T34 — 1.12.2 import side and full flow (canonical→1.12.2 region
write-back, programmatic new world, capture layer, standalone build green).

## Delivered in T34 (verified, not deferred)

- **Import write-back** — core `AnvilRegionWriter` (shared Anvil `.mca` writer:
  merge into existing region files, atomic tmp-rename, sector layout) +
  `LegacyImportPipeline` (convert **every** chunk through the target registry
  encoders first; one batched missing-ids error before any region byte is
  written) + `LegacyImportManager` glue. Unit-tested by `AnvilRegionWriterTest`
  (green in `:core:test`, 444 tests total, 0 failures) and exercised end-to-end
  by the offline harness.
- **Programmatic new world** — `LegacyLevelDat` (1.12.2 `{Data:{...}}` builder +
  validator + gzip write/read, `version=19133` / `DataVersion=1343` contract) +
  `LegacyWorldCreator` glue (shared `WorldNaming`, `ChunkPorterSource` mark,
  create→validate→write→read-back-validate). Unit-tested by `LegacyLevelDatTest`.
- **Capture layer** — `LegacyWireCodec` (1.12.2 `SPacketChunkData` section
  buffer: palette/global palette, straddling `BitArray` packing, sky-light
  variant, biome tail, batched missing-global-id errors) + `LegacyCaptureReplay`
  (baseline/delta/tile-entity records replayed in `Seq` order) +
  `ChunkCaptureTransformer`/`ChunkPorterLoadingPlugin` coremod (ASM head-inject
  into `NetHandlerPlayClient.handleChunkData`/`handleUpdateTileEntity`) +
  `CaptureHook`/`LegacyCaptureStore`. Unit-tested by `LegacyWireCodecTest`
  (parse, merge, replay, and wire↔canonical equivalence).
- **Offline full-flow harness** — `qa/T34/LegacyFixtureTool34.java` compiled
  **and run under the JDK 8 toolchain** (`C:/Tools/jdk8/jdk8u514-b01`): capture
  wire (baseline + partial delta + tile-entity packet) → replay → `.cport`
  export → `level.dat` create/validate → import through the target encoders →
  real region file write → read-back → `NbtDiffer` semantic diff. Result:
  `qa/T34/verdict-PASS` (`T34-FULL-FLOW-PASS`, log `qa/T34/fixture-run.log`).
  Deliberately run on Java 8 — also proves the new core classes load on the
  1.12.2 runtime JVM.
- **Failure evidence** — `qa/T34/level-dat.txt` (wrong `version` / emptied
  `LevelName` / out-of-band `DataVersion` rejected by the writer's validator —
  the same fields the 1.12 save loader requires), `qa/T34/missing-id.txt`
  (target registry without the needed states → one batched import error, no
  region write).
- **Standalone build** — `legacy-1.12.2` (ForgeGradle 2.3 / Gradle 4.9 / JDK 8)
  `setupCIWorkspace build releaseJar`: `BUILD SUCCESSFUL`
  (`qa/T34/build-1122-t34.log`), artifact
  `releases/chunkporter-1.12.2-forge-1.0.0-alpha.1.jar` bundling the T34 core
  classes, coremod manifest attributes registered (`FMLCorePlugin`,
  `FMLCorePluginContainsFMLMod`).
- **Docs** — `docs/era-1.12.md` §8 (region write-back, the 1.12.2 internal
  new-world path vs the 1.20.1 `WorldStem` flow, capture coremod) and §6
  pointers; `docs/porting-notes.md` §10 (build isolation, hook contract).

## Deferred (with reason)

- **Live in-game regression on a real 1.12.2 instance** (launch a 1.12.2 client
  with the built jar against a live server, verify the ASM hook fires on real
  `SPacketChunkData` traffic, then import and play the created world): the
  offline harness covers the full data path (wire → replay → export → import →
  region → read-back → diff) but cannot prove three runtime-only facts:
  1. the SRG-named production runtime still matches the transformer's member
     names (`func_147263_a` / `func_147273_a` — verified against the 1.12.2
     `joined.srg` per `docs/porting-notes.md` §10, but not executed in-game);
  2. the coremod's `FMLCorePlugin` manifest attribute is honored by the 1.12.2
     Forge launcher (attribute registered in the built jar, not boot-tested);
  3. the created save directory loads through the real `AnvilSaveHandler` /
     `WorldInfo` path (level.dat matches the documented 1.12 `WorldInfo`
     layout, but the game itself was never started against it).
  The 1.12.2 band has no QA harness infrastructure on this machine yet (the
  forge-qa-harness targets 1.20.1; MCP input injection does not work on SRG
  runtimes), so a live run would need a manual 1.12.2 instance. **Deferred, not
  fabricated**: no live-game PASS is claimed.
- Real-modpack fixture (capture from a real 1.12.2 modpack world): the fixture
  is synthetic but covers the required cases (modded ids 307/4095 with `Add`,
  chest `facing` metadata, furnace state, damaged-tool durability, biome mix,
  partial-delta replacement). Same precedent as T33/T28.

## Status

**T34 deliverables complete; live 1.12.2 instance regression deferred (not
blocked).** Nothing in this file is a fabricated PASS; the `verdict-PASS` file
explicitly labels its scope (offline full flow, JDK 8 runtime).
