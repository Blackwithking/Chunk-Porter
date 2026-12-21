# T30 deferred / not-yet-true status

T30 ships the 1.15.2 Forge target (`forge-1.15.2`). This file separates what is
verified on this machine from what the QA harness must prove later.

## Verified in T30 (this machine)

- `:forge-1.15.2:compileJava` and `:forge-1.15.2:build` green (build log:
  `qa/T30/build.log`): jar produced, `reobfJar` ran, `MixinConfigs:
  chunkporter.mixins.json` in the manifest, `chunkporter.refmap.json` inside
  the jar carrying all 9 hooked handler SRG names + the 2 accessor fields
  (verified by unpacking the jar).
- Mixin targets verified member-by-member with `javap` against
  `joined-1.15.2-20200515.085601-srg.jar` (see
  `forge-1.15.2/mixin-mappings.tsrg` and `qa/T30/diff-notes.txt`): all 9
  ClientPlayNetHandler hooks and both `DoubleSidedInventory` fields carry the
  identical SRG names as 1.14.4 (`func_147263_a` … `func_147276_a`,
  `field_70477_b`/`field_70478_c`).
- Module tests green: `:forge-1.15.2:test` — 30 tests, 0 failures (config
  validation, i18n parity, T13 offline round trip through real `RegionFile`s
  including a per-cell biome assertion, T14 backup/rollback/abort/placement
  proofs). Evidence copies under `qa/T30/t13/`, `qa/T30/t14/` and
  `qa/T30/t19/` (written by the module test run itself; kept separate from the
  1.14.4 module's T29 evidence).
- `:core:test` green — 424 tests, 0 failures (`qa/T30/core-test.log`).
- Java 8 bytecode: the glue compiles with `options.release = 8` under the JDK 17
  toolchain; the shipped jar's `Legacy15Composer` and the bundled core classes
  are major version 52 (verified by reading the class file headers out of the
  built jar). The MCP pipeline's own JDK 8 recompile used the shared T28
  Temurin 8u514 toolchain registered in `gradle.properties`.
- Compile-time QA failure path (plan requirement): a 1.16-only class name used
  in the 1.15.2 build is caught at compile time — captured in
  `qa/T30/diff-notes.txt` §4.

## Deferred (needs a machine that can launch 1.15.2)

1. **Live in-game regression (full flow).** The MCP launcher on this machine
   cannot run a 1.15.2 client (same constraint recorded in T29 for 1.14.4), so
   the in-game happy path — pause-menu export from a live 1.15.2 world,
   `forge-qa-harness`-driven commands, world creation through
   `WorldCreator`, return-to-source, and the 1.15.2 render of an imported save
   — is deferred to the T37/T17 harness work. Everything the live flow touches
   offline (region writing, biome translation, backup/rollback, spawn
   placement, lang parity, config validation) is covered by the 30 module
   tests above.
2. **Cross-era import with a real DataFixer pass.** Same boundary as T29: the
   importer does not run a DataFixer, so a canonical payload from a newer
   Minecraft may name blocks/biomes the 1.15.2 world does not know; the
   preflight/missing-biome paths report it instead of fixing it. This is
   documented (`docs/fidelity.md`, `docs/era-1.14-1.17.md`) and needs the
   T31+/DFU work, not T30.
3. **Real 1.15.2 world fixture.** No real 1.15.2 save exists on this machine;
   the round-trip evidence uses synthetic canonical chunks (same policy as
   T29's T13 evidence). A real fixed-seed 1.15.2 world export → import →
   nbtdiff round trip is batched with the deferred live regression.
