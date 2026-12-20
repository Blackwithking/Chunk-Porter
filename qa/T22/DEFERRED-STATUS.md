# T22 — 1.18.2 targets: verification status (honest scope)

Date: 2026-12-20
Worktree: `F:\vibecode事情\MC模组\Chunk Porter-wt\t22` (branch `chunk-porter/t22`)

## Verified in this task

- **Build gate** (JDK 17, `--no-daemon --console=plain`):
  - `:core:test` — 374 tests pass; `core` is unchanged (Java 8, zero
    `net.minecraft` imports).
  - `:forge-1.18.2:build` — compiles against Minecraft 1.18.2 + Forge 40.3.11
    (official 1.18.2 mappings, ForgeGradle 6.0.54), all 29 module tests pass
    (`ConfigValidationTest`, `LangParityTest`, T13 offline region fixtures, T14
    backup/rollback proof). The Mixin annotation processor validated every
    `@Inject`/`@Accessor` target and generated `chunkporter.refmap.json` with the
    1.18.2 SRG names; the built jar bundles the `core` classes and declares
    `MixinConfigs: chunkporter.mixins.json` (verified with `jar tf` /
    `unzip -p`).
  - `:fabric-1.18.2:build` — compiles against Minecraft 1.18.2 with Loom 1.5.8,
    Fabric Loader 0.16.14 and Fabric API 0.77.0+1.18.2; the remapped production
    jar is produced and bundles `core`.
- **Evidence files**:
  - `qa/T22/build.log` — successful build output tail (all three gates).
  - `qa/T22/compile-error.txt` — genuine capture of the first
    `:forge-1.18.2:compileJava` run: the unmodified 1.20.1 glue compiled
    against 1.18.2 failed with 25 javac errors (missing registries package,
    missing `ClientboundChunksBiomesPacket`, renamed Forge events, missing
    1.20.1 world-creation classes). This is the T22 failure-path evidence.
  - `qa/T22/t13`, `qa/T22/t14`, `qa/T22/t19` — 1.18.2 test evidence (kept under
    `qa/T22` so the 1.20.1 modules' committed T13/T14/T19 evidence is not
    overwritten).
  - `qa/T22/refmap.json` — the generated 1.18.2 Forge mixin refmap.
  - `docs/porting-notes.md` section 7 — full 1.18.2 drift findings (SRG names
    re-verified with `javap` on `forge-1.18.2-40.3.11-srg.jar`, API drift and
    the 1.18.2 world-creation chain).

## NOT verified — deferred

- **Live in-game regression of either 1.18.2 target was NOT run in this
  session.** There is no `qa/T22/verdict-PASS`: no 1.18.2 client or server was
  launched. The MCP launcher available in this session cannot run 1.18.2, so
  the live harness regression (`qa/harness` verdict PASS, reusing the T17
  harness with the target switched to 1.18.2) is **deferred to the T37/T17
  harness work on this machine**, which must run both `forge-1.18.2` and
  `fabric-1.18.2` clients (plus a 1.18.2 server for the Forge server-export /
  streaming path) and write `qa/T22/verdict-PASS`.
- Consequently the following are **only compile-time verified, not runtime
  proven**: the 1.18.2 world-creation chain rewritten in `WorldCreator`
  (`WorldGenSettings` -> `WorldStem` -> `saveDataTag` -> `Minecraft.loadLevel`),
  loading of chunks stamped with DataVersion 2975 by `ChunkNbtComposer` and the
  relight wait, region/entity writing and `--into-current` on a real save, the
  T40 pause-menu split and return flow, the 1.18.2 Forge `SimpleChannel` stream
  (`enqueueWork` handlers), the Fabric v1 client command dispatch, and runtime
  mixin application on both loaders.
- No 1.18.2 modded-server run and no Sodium/conflict sample were executed.
- Resource-pack format: Forge `pack.mcmeta` keeps `pack_format: 8` (1.18.2) and
  `fabric.mod.json` declares `minecraft: ~1.18.2`; neither was exercised by a
  real client in this session.
