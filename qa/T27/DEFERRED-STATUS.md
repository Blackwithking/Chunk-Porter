# T27 deferred / live-game status

T27 runs in an environment without an MCP Minecraft game launcher, so only build,
unit-test and 26.3 jar/source verification evidence can be produced here. Everything
that needs a real client/server run is listed below as **DEFERRED** (not failed, not
claimed as passing). The build/test gate itself is PASS (see `matrix.txt` and the
`verdict-*-PASS` files).

## Verified in this session

- `fabric-26.3/` standalone Gradle 9.8.0 build (JDK 25 + Loom 1.19.7 +
  fabric-loader 0.20.1 + Fabric API 0.170.0+26.3), reusing `../core`; full glue
  ported from fabric-1.21.1 onto the 26.3 Minecraft API drift (era-26x.md), with
  Fabric-API-specific renames verified by javap (`ClientCommandManager` ->
  `ClientCommands`; the rest of the used API surface unchanged).
- `forge-26.3/` standalone Gradle 9.7.1 build (ForgeGradle 7.0.42 + Forge
  26.3-66.1.13), reusing `../core`; full 57-file glue ported with the same drift.
  Forge-layer drift verified by javap against the real jars: eventbus 7.0.6
  `listener.SubscribeEvent`, record events with static `EventBus BUS`,
  `TickEvent.ServerTickEvent.Post`, `ModList.getMods()`, FML 12-equivalent
  constructor injection (`FMLJavaModLoadingContext`), `ModConfig.Type.SERVER` kept,
  `@EventBusSubscriber(bus=...)` kept, `ChunkPos` record, `Permissions`
  command gate.
- Module unit tests green on JDK 25: fabric 7 tests, forge 29 tests
  (ConfigValidationTest, LangParityTest, IntoCurrentOfflineProofTest,
  RegionWriterIntegrationTest adapted from neoforge-26.3; forge gains a
  `LauncherSessionListener` that runs `SharedConstants.tryDetectVersion()` +
  `Bootstrap.bootStrap()` because ForgeGradle 7 has no FML-side JUnit harness).
- `:core:test` green on JDK 17 (root build, `qa/T27/core-test.log`).
- Build-chain findings recorded in `qa/T27/matrix.txt` and `docs/era-26x.md`.

## DEFERRED — needs a live game run (no MCP launcher in this session)

Everything T26 deferred for NeoForge 26.3 (qa/T26/DEFERRED-STATUS.md items 1-11)
applies to these two targets as well, plus the loader-specific surfaces:

1. **fabric-26.3 in-game**: mixin injection at `compatibilityLevel: JAVA_25`
   (ChunkPacketCaptureMixin / ContainerCaptureMixin / CompoundContainerAccessor /
   LevelChunkPacketDataAccessor), chunk recording with fixed-size section wire,
   container capture, `/chunkporter` via Fabric API `ClientCommands`, world
   creation through `WorldLoader`/`doWorldLoad` (fabric-26.3 keeps the fabric-1.21.1
   glue scope: client-only, NoopRegionWriter — no server export / transfer payload /
   pause buttons, matching fabric-1.21.1 and fabric-1.20.1).
2. **forge-26.3 in-game**: the four client mixins on the Forge 26.3 runtime,
   `SimpleChannel` transfer (HEADER/DATA/END/ACK/ABORT, optional channel),
   `RegisterClientCommandsEvent` local dispatch, `ModConfig.Type.CLIENT`/`SERVER`
   TOML generation, `Permissions.COMMANDS_GAMEMASTER` server export gate,
   `SerializableChunkData` server export + LZ4 region read, world creation /
   `SavedDataType` mark persistence, `TickEvent.ServerTickEvent.Post` watchdog,
   pause-menu buttons (`vanilla.onPress(null)` delegation) and return flow,
   `--into-current` offline rewrite.
3. **26.4**: still unverified (disk biome granularity, lowercase `status`,
   official date); not a T27 target (stable band is 26.3, 26.4 lines are beta).

## Not in T27 scope

- 26.4 support (T27/T38).
- 1.20.2~1.20.6 band (T39).
