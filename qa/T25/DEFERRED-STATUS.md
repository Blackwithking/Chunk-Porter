# T25 deferred / live-game status

T25 runs in an environment without an MCP Minecraft game launcher (same as T24), so
only build, unit-test, javap and source-verification evidence can be produced here.
Everything that needs a real client/server run is listed below as **DEFERRED** (not
failed, not claimed as passing).

## Verified in this session (see `qa/T25/build.log`, `qa/T25/forge-javap.txt`)

- `docs/era-1.21.md` amended first with the gaps discovered while porting
  (section 11; summary in `qa/T25/notes-amend.txt`): Forge 1.21.1 production runtime
  is official-mapped (no reobf, no refmap; only FG's userdev `universal-srg`
  intermediate uses SRG names), Forge 1.21.1 `ChannelBuilder` / `SimpleChannel`
  networking, Forge event/config/entrypoint differences, and Fabric 1.21.1
  toolchain/API notes.
- Naming evidence verified with `javap` on real Forge 1.21.1 jars
  (`qa/T25/forge-javap.txt`): production `universal.jar` calls
  `FriendlyByteBuf.readVarInt()` (official); only `universal-srg.jar` /
  `-injected.jar` (dev intermediates) contain `m_130242_` / `m_183388_` etc.;
  FG 6.0.54 creates no `reobfJar` task for 1.21.1.
- `:core:test` green (44 suites, 382 tests; unchanged from T24).
- `:forge-1.21.1:build` green (JDK 17 wrapper / JDK 21 daemon via
  `gradle/gradle-daemon-jvm.properties`): ForgeGradle 6.0.54, `forge 52.1.20`,
  official mappings, Java 21 toolchain, no reobf/refmap; the jar bundles core
  classes, `META-INF/mods.toml` and `MixinConfigs`; module tests = 29
  (ConfigValidationTest 17, LangParityTest 2, IntoCurrentOfflineProofTest 3,
  RegionWriterIntegrationTest 7).
- `:fabric-1.21.1:build` green (JDK 17 wrapper / JDK 21 daemon): Loom 1.10.5,
  Fabric Loader 0.16.14, Fabric API 0.116.19+1.21.1, official Mojang mappings,
  Java 21 toolchain; Loom generates `chunkporter-refmap.json` for intermediary;
  no tests (same as `fabric-1.20.1`). All four Fabric modules now use Loom 1.10.5
  to avoid the mixed-Loom `remapJar` classloader clash in one build.
- Regression: `:forge-1.20.1:build`, `:neoforge-1.21.1:build`,
  `:fabric-1.20.1:build`, `:fabric-1.19.2:build` and `:fabric-1.18.2:build` re-run
  under the same Loom 1.10.5 / daemon-JVM setup and stay green
  (`qa/T25/build.log`).
- Static checks: `core` stays Java 8 / zero `net.minecraft` imports; Forge jar
  bundles core + `META-INF/mods.toml` + `MixinConfigs`; Fabric jar bundles core +
  `fabric.mod.json` + Loom refmap.

## DEFERRED — needs a live game run

1. **Forge 1.21.1 client join / chunk recording**: verify chunk baselines land in
   `<gameDir>/chunkporter/cache` (or the debug sink) and `ChunkBatchTracker` logs
   `frames == announced` without gaps on a normal 1.21.1 join.
2. **Batch-edge live capture on both loaders**: disconnect mid-batch and verify
   `chunk batch gap: ... session-ended-mid-batch` while already-received frames stay
   recorded (pure state machine is unit-tested in core).
3. **Forge 1.21.1 `SimpleChannel` transfer (T16)**: client receives
   `TransferHeaderMessage`/`TransferDataMessage`/`TransferEndMessage`, writes a
   SHA-256-verified `.cport` under `chunkporter/exports/`; acks drive the 8-frame
   window; abort/timeout cleanup; verify the optional channel lets a Chunk Porter
   client join a vanilla/Forge server without the mod and `isRemotePresent` skips
   streaming.
4. **Client command** `/chunkporter` on both loaders: executes locally, never
   reaches the server; usage/error paths in chat.
5. **Config**: Forge generates `config/chunkporter-client.toml` and
   `config/chunkporter-server.toml` from `ForgeConfigSpec` with the same keys and
   defaults; invalid values fall back with warnings. Fabric reads
   `config/chunkporter.properties`.
6. **World creation/import (T12/T13) on 1.21.1**: Forge `Minecraft.doWorldLoad(access,
   packs, stem, true)`, `RegionFile(RegionStorageInfo, ...)`, `SavedData.Factory`;
   Fabric new-world path through `WorldCreator` (Fabric still uses
   `NoopRegionWriter`, same scope as `fabric-1.20.1`).
7. **Container capture (T6) and Forge pause-menu return (T40)** on 1.21.1:
   right-click menus, `ItemStack.save(HolderLookup.Provider)`, source mark read,
   split button, return to source.
8. **Server-side export command** on Forge 1.21.1 dedicated server: OP2 gate, cap
   check, `ChunkSerializer.write` output, streaming to client.
9. **Mixin validation in a real game**: Forge 1.21.1 mixins target official names
   (no refmap); Fabric Loom emits `chunkporter-refmap.json` (intermediary). A real
   launch must show the client mixins apply without `required: true` startup failure.

## Known scope limits carried over from fabric-1.20.1

- `fabric-1.21.1` keeps `fabric-1.20.1`'s feature scope: export/info/preflight
  remain stubs, `NoopRegionWriter` is used, there is no Fabric pause-menu button and
  no Fabric server export transfer. T25 only widens the version band, not the
  feature matrix.
