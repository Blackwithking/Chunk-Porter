# Porting notes — client chunk capture (Forge 1.20.1)

This document is the **hook contract** for the recording layer implemented in
`forge-1.20.1`. It lists the exact vanilla members that are hooked, the SRG names the
production runtime resolves through `chunkporter.refmap.json`, and what to re-check
when the same capture model is implemented for another Minecraft era.

The point of the table is that the *seam* (six packet handlers + one raw-bytes
accessor) is stable across eras, while the names, payload framing and packet set are
not. Porting is re-deriving the right-hand column, not redesigning the capture model.

## 1. Hooked signatures

All injectors are `@Inject(at = @At("HEAD"), cancellable = false)` — read-only, no
`@Overwrite`, no `@Redirect`, no vanilla behaviour change. `HEAD` also guarantees the
capture sees the packet exactly as the server sent it, before the client applies it.

| Concern | Hooked member (1.20.1, official) | Descriptor | SRG name (Forge 47.x) | Drift to watch in other eras |
|---|---|---|---|---|
| Full chunk | `ClientPacketListener.handleLevelChunkWithLight(ClientboundLevelChunkWithLightPacket)` | `(Lnet/minecraft/network/protocol/game/ClientboundLevelChunkWithLightPacket;)V` | `m_183388_` | ≤1.16.5 has no `…WithLight` packet: chunk and light arrive separately (`ClientboundLevelChunkPacket` + `ClientboundLightUpdatePacket`), and sections are 16, not 24. Verify the packet class and the section count. |
| Raw section bytes | `ClientboundLevelChunkPacketData.buffer` (`byte[]`, `@Accessor`) | `[B` | `f_195648_` | Field was introduced with the 1.18 chunk-data split. 1.20.5+ changed the wire framing (length/compression prefix); confirm the stored array is still the uncompressed section payload before reusing the parser. |
| Section block batch | `ClientPacketListener.handleChunkBlocksUpdate(ClientboundSectionBlocksUpdatePacket)` | `(Lnet/minecraft/network/protocol/game/ClientboundSectionBlocksUpdatePacket;)V` | `m_5771_` | **Not** `handleSectionBlocksUpdate` — that name does not exist in 1.20.1 and a wrong `@Inject` target fails the config (`defaultRequire: 1`). In ≤1.12 this is `S23PacketBlockChange`-style batches. |
| Single block | `ClientPacketListener.handleBlockUpdate(ClientboundBlockUpdatePacket)` | `(Lnet/minecraft/network/protocol/game/ClientboundBlockUpdatePacket;)V` | `m_6773_` | Name stable since 1.13; ≤1.12 equivalent is `S23PacketBlockChange`. |
| Block entity | `ClientPacketListener.handleBlockEntityData(ClientboundBlockEntityDataPacket)` | `(Lnet/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket;)V` | `m_7545_` | 1.20.5+ block-entity metadata moved into the chunk packet; verify whether this handler still exists and whether NBT is still a packet field. |
| Biomes | `ClientPacketListener.handleChunksBiomes(ClientboundChunksBiomesPacket)` | `(Lnet/minecraft/network/protocol/game/ClientboundChunksBiomesPacket;)V` | `m_274374_` | Packet does not exist before 1.19 (biomes were inside chunk data). Verify whether the payload is a single chunk or a `List<ChunkBiomeData>` in the target era. |
| Chunk unload | `ClientPacketListener.handleForgetLevelChunk(ClientboundForgetLevelChunkPacket)` | `(Lnet/minecraft/network/protocol/game/ClientboundForgetLevelChunkPacket;)V` | `m_5729_` | Name stable; older eras call the packet `ClientboundForgetLevelChunkPacket` too, but the unload trigger set may differ. |

Packet accessors used *inside* the handlers (compiled against official names and
reobfuscated by ForgeGradle, so they need no refmap entry):

| Accessor | Returns |
|---|---|
| `ClientboundLevelChunkWithLightPacket.getX()/getZ()/getChunkData()` | chunk coords, `ClientboundLevelChunkPacketData` |
| `ClientboundLevelChunkPacketData.getHeightmaps()` | `CompoundTag` |
| `ClientboundLevelChunkPacketData.getBlockEntitiesTagsConsumer(x, z)` | `Consumer<BlockEntityTagOutput>`, `accept(BlockPos, BlockEntityType<?>, CompoundTag)` |
| `ClientboundSectionBlocksUpdatePacket.runUpdates(BiConsumer<BlockPos, BlockState>)` | every `(pos, state)` pair in the batch |
| `ClientboundBlockUpdatePacket.getPos()/getBlockState()` | position, new state |
| `ClientboundBlockEntityDataPacket.getPos()/getType()/getTag()` | position, type, NBT |
| `ClientboundChunksBiomesPacket.chunkBiomeData()` | `List<ChunkBiomeData>` with `pos()`, `buffer()` |
| `ClientboundForgetLevelChunkPacket.getX()/getZ()` | chunk coords |

## 2. Mixin wiring

- `forge-1.20.1/build.gradle` adds the Mixin annotation processor
  (`org.spongepowered:mixin:0.8.5:processor`) for compile-time target validation and
  the `MixinConfigs: chunkporter.mixins.json` jar manifest attribute, which is how
  Forge 47.x discovers client mixin configs.
- `chunkporter.mixins.json` is `required: true`, `compatibilityLevel: JAVA_17`,
  package `com.chunkporter.forge.mixin`, `injectors.defaultRequire: 1`, and lists
  `ChunkPacketCaptureMixin` and `LevelChunkPacketDataAccessor` under `client`.
- `chunkporter.refmap.json` maps the seven members above from official names (what
  the mixin source references) to SRG names (what the Forge production runtime
  actually contains). Forge ships Mixin itself, so the mod jar has no runtime
  dependency on it.

Because `defaultRequire` is `1`, a missing or renamed target is a **hard failure**
rather than a silent no-op. That is deliberate: a capture layer that records nothing
without saying so is worse than a crash that names the drifted member. The
`qa/T4/mixin-log.txt` excerpt proves the config applied cleanly on a real client.

## 3. What gets recorded

`CaptureManager` maps the six handlers onto `CaptureSink`:

- `handleLevelChunkWithLight` → `onBaseline(...)`: chunk x/z, raw section bytes
  (accessor, defensively cloned by `ChunkBaseline`), heightmaps, the 1.18-style block
  entity list built through `BlockEntityTagOutput`, the current
  `RegistrySnapshot`, and a per-chunk `generation` counter that increments every time
  a newer full packet replaces the baseline. The core model clears the delta log on a
  baseline replacement.
- the other five handlers → `onDelta(...)`, with deltas carrying a globally
  increasing `sequence` assigned on the client network thread.
- `handleForgetLevelChunk` → `onChunkUnloaded(...)`, which drops the in-memory entry
  (already written debug documents stay on disk).

Delta payload schema (`Payload` compound per `DeltaKind` wire name):

| Kind | Payload fields |
|---|---|
| `block_update` | `X`, `Y`, `Z` (TAG_Int, world-absolute), `StateId` (TAG_Int, `Block.BLOCK_STATE_REGISTRY` id) |
| `section_blocks_update` | `Updates`: TAG_List of TAG_Compound, each `{X, Y, Z, StateId}` |
| `block_entity_data` | `X`, `Y`, `Z`, `Type` (namespaced block-entity type id), `Data` (TAG_Compound, the packet's NBT verbatim) |
| `chunk_biomes` | `X`, `Z` (TAG_Int), `RawBiomes` (TAG_Byte_Array, `ChunkBiomeData.buffer()`) |

Numeric ids in the payloads are only meaningful against the baseline's
`RegistrySnapshot`. Client and server id maps can differ between sessions, so a
differential carrier that stores only ids without the snapshot is undecodable — this
is why every baseline carries one.

## 4. Source identity

`CaptureSource.sourceId`:

- singleplayer → the integrated server's save-directory name
  (`getWorldPath(LevelResource.ROOT).getFileName()`), because that is the only stable
  identity an integrated server exposes. It must be checked **before** the server
  address: an integrated server also reports a `ServerData`, but with the placeholder
  `ip` of `"."`, which would otherwise collapse every singleplayer world into one
  bucket. (Live run 1 confirmed that placeholder.)
- multiplayer → `Minecraft.getCurrentServer().ip`, i.e. the `host:port` string the
  client is connected to. Chosen because it is stable across reconnects, unique per
  server, and available before any chunk packet is handled. The very first packets of
  a join arrive before Minecraft stores that `ServerData`, so the source falls back to
  the handling `ClientPacketListener`'s own connection remote address
  (`Connection.getRemoteAddress()`), which is already set; without that fallback the
  initial chunk burst lands in an `unknown` bucket. (Live run 2 confirmed both the
  placeholder and the pre-login window.)

`dimensionId` is always `ClientLevel.dimension().location()` (`minecraft:overworld`,
`minecraft:the_nether`, …). Both values are sanitised before becoming path segments.

## 5. Debug documents

`DebugDumpSink` writes one gzip NBT document per chunk column:

```
<gameDir>/chunkporter/debug/<source>/<dimension>/<x>_<z>.nbt.gz
```

Root compound `ChunkPorterCapture`, `FormatVersion = 1`:

| Field | Type | Meaning |
|---|---|---|
| `FormatVersion` | Int | Debug layout version (this revision: 1) |
| `DumpKind` | String | `chunkporter-capture-debug` |
| `Source`, `Dimension` | String | capture identity (unsanitised values) |
| `CapturedAt` | Long | wall clock of the write |
| `Baseline` | Compound | `CapturedChunk` baseline without the full snapshot: `X`, `Z`, `ReceivedAt`, `Generation`, `RawSections`, `Heightmaps`, `BlockEntities`, `SnapshotHash`, `SnapshotBlockStates`, `SnapshotBiomes` |
| `Deltas` | List | `{Sequence, Kind, Payload}` in arrival order |

Writes are temp-file + atomic rename, so a reader never observes a half-written
document. `InspectCapture` (in `tools`) reads one document with the core `NbtReader`
and prints chunk x/z, raw byte length, block-entity count, snapshot sizes/hash and the
delta summary.

The full `RegistrySnapshot` is deliberately *not* inlined per chunk: it is one large
mapping shared by every chunk of a session, and duplicating it per file would dwarf
the chunk data. The dump carries its hash and sizes so a future compaction step can
store one snapshot per source/dimension bucket.

## 6. Fabric 1.20.1 target (`fabric-1.20.1`)

The Fabric module reuses the whole `core` module and mirrors the Forge glue; it is
loader glue only and imports no Forge class. The Forge module remains untouched.

### 6.1 Mixin wiring differs from Forge

- **No hand-written refmap and no `mixin-mappings.tsrg`.** Fabric Loom 1.5.8 runs
  its Mixin annotation processor by default: it validates the `@Inject`/`@Accessor`
  targets at compile time and generates `chunkporter-refmap.json` mapping official
  (named) members to intermediary runtime names. `remapJar` adds
  `"refmap": "chunkporter-refmap.json"` to the packaged `chunkporter.mixins.json`
  and remaps the mixin bytecode. The checked-in
  `src/main/resources/chunkporter.mixins.json` therefore has **no** `refmap`
  property, and the generated refmap is never checked in.
- **No jar manifest `MixinConfigs` attribute.** Fabric Loader discovers configs
  from the `mixins` array in `fabric.mod.json`; Forge 47.x used the manifest
  attribute instead.
- Targets are identical to Forge (same vanilla members), so the capture code did
  not change. Generated refmap entries verified in `qa/T21/jar-contents.txt`:
  `handleLevelChunkWithLight -> method_11128`, `buffer -> field_34864`,
  `container1/container2 -> field_5769/field_5771`, plus the container handlers.

### 6.2 Client command

- `ClientCommandRegistrationCallback.EVENT` + `ClientCommandManager.literal` /
  `ClientCommandManager.argument` replace Forge's `RegisterClientCommandsEvent` +
  `Commands.literal`. A matched line executes in the client dispatcher and is
  never sent to the server.
- `ClientCommands` (the later facade named in the 26.x plan note) does **not**
  exist in Fabric API 0.92.x for 1.20.1; `ClientCommandManager` is its equivalent
  there. The callback is used as required.

### 6.3 Events and config

- `ClientPlayConnectionEvents.JOIN` / `DISCONNECT` replace Forge's
  `ClientPlayerNetworkEvent.LoggingIn` / `LoggingOut`.
- `UseBlockCallback` replaces `PlayerInteractEvent.RightClickBlock`; only the main
  hand and `level.isClientSide()` are observed.
- `ForgeConfigSpec` is replaced by `config/chunkporter.properties`
  (`worldGenerator`, default `minecraft:flat`) loaded from Fabric's config
  directory; an unknown value falls back to flat and is logged.

### 6.4 Networking seam

- `net/ChunkPorterNetworking` declares channel `chunkporter:capture` and registers
  a no-op `ClientPlayNetworking` receiver. The server half
  (`ServerPlayNetworking`) is reserved for T16. Forge's `SimpleChannel` has no
  direct Fabric analogue, so the seam is channel-based.
- Fabric API is a required dependency (`"fabric-api": "*"` in `fabric.mod.json`),
  the documented ecosystem-standard-library exemption.

### 6.5 Packaging

- The `jar` task bundles the `core` output exactly like Forge's; `remapJar`
  produces the production jar. `fabric.mod.json` sets `environment: "client"` and
  both `main` and `client` entrypoints.

### 6.6 Vanilla access difference

- Forge widens `Entity#getEncodeId()` to `public`; vanilla 1.20.1 keeps it
  `protected`. The Fabric `ClientEntitySnapshotter` reproduces the same rule via
  `EntityType#canSerialize()` + `BuiltInRegistries.ENTITY_TYPE.getKey(...)`
  instead of widening vanilla (no extra accessor mixin).


## 7. Minecraft 1.19.2 targets (`forge-1.19.2`, `fabric-1.19.2`)

T23 adds the 1.19.2 band: Forge 43.5.0 (ForgeGradle 6.0.54, official 1.19.2 mappings,
SRG production runtime) and Fabric Loom 1.5.8 + Fabric API 0.77.0+1.19.2. Both modules
reuse `core` unchanged (canonical 1.18+ format, DataVersion 3120); all drift is loader
glue and the 1.19.2 vanilla API. Every name below was verified with `javap` against
`forge-1.19.2-43.5.0_mapped_official_1.19.2.jar`, `forge-1.19.2-43.5.0-srg.jar` and the
Loom named 1.19.2 jar.

### 7.1 Hook contract

The five chunk hooks and four container hooks keep the same official names and
descriptors as 1.20.1, and the 1.19.2 SRG ids match too (`m_183388_`, `m_5771_`,
`m_6773_`, `m_7545_`, `m_5729_`, `m_5980_`, `m_6837_`, `m_5735_`, `m_7776_`,
`f_195648_`, `f_18910_`, `f_18911_`). One hook is absent: 1.19.2 has no
`ClientboundChunksBiomesPacket` and no `ClientPacketListener#handleChunksBiomes`
(that pair arrived after 1.19.2; biomes still ride inside the chunk section palettes of
`ClientboundLevelChunkWithLightPacket`). `forge-1.19.2/mixin-mappings.tsrg` therefore
has no biome line, and the generated refmap covers the five chunk hooks + container hooks
only. Fabric Loom generates the intermediary refmap the same way as 1.20.1.

### 7.2 Registry and world-creation drift

- `net.minecraft.core.registries` (`BuiltInRegistries`, `Registries`) does **not**
  exist in 1.19.2. Use `net.minecraft.core.Registry` constants
  (`Registry.BLOCK_REGISTRY`, `Registry.BIOME_REGISTRY`, `Registry.LEVEL_STEM_REGISTRY`,
  `Registry.WORLD_PRESET_REGISTRY`, `Registry.FLAT_LEVEL_GENERATOR_PRESET_REGISTRY`,
  `Registry.STRUCTURE_SET_REGISTRY`) and `net.minecraft.data.BuiltinRegistries`
  (`BuiltinRegistries.BLOCK`, `BuiltinRegistries.ACCESS`).
- `WorldOptions`, `WorldDimensions`, `WorldDataConfiguration`,
  `WorldLoader.DataLoadContext` and `WorldLoader.DataOutput` do not exist in 1.19.2.
  `WorldCreator` follows vanilla `WorldOpenFlows#createFreshLevel`:
  `BuiltinRegistries.ACCESS` + `WorldPreset#createWorldGenSettings(seed, true, false)`
  (and `FlatLevelSource(Registry<StructureSet>, FlatLevelGeneratorSettings)` for
  `THE_VOID`), `DataPackConfig.DEFAULT`, `PrimaryLevelData(LevelSettings, WorldGenSettings,
  Lifecycle)`, then `WorldStem.load(InitConfig, WorldDataSupplier<WorldData>, Executor,
  Executor)` returning `Pair<WorldData, RegistryAccess.Frozen>`. Also:
  `LevelStorageSource.createAccess` (no `validateAndCreateAccess`), no
  `ServerPacksSource.createPackRepository` (build `PackRepository(PackType.SERVER_DATA,
  new ServerPacksSource(), new FolderRepositorySource(datapackDir, PackSource.WORLD))`),
  and `Minecraft.doWorldLoad` takes four args (no trailing boolean).
- `WorldStem.registryAccess()` replaces `stem().registries().compositeAccess()`;
  `Registry#getHolder` returns `Optional<Holder<T>>` (not `Holder.Reference`);
  `LevelStem#typeHolder()` replaces `type()`.

### 7.3 Command tree and network drift

- `CommandSourceStack#sendSuccess` takes `(Component, boolean)` in 1.19.2; the
  `Supplier<Component>` overload from 1.20.1 does not compile here.
- `ClientPacketListener#sendCommand(String)` does not exist in 1.19.2. Vanilla
  `LocalPlayer` builds a signed `ServerboundChatCommandPacket(String, Instant, long,
  ArgumentSignatures, boolean, LastSeenMessages.Update)` and routes through Forge's
  `ClientCommandHandler#runCommand` first. `ExportExecutor` sends the packet directly
  with `ArgumentSignatures.EMPTY` and `connection.generateMessageAcknowledgements()` so
  the server export request is not intercepted by the client dispatcher.
- On Forge 1.19.2 the chat screen splits input before any event: slash commands reach
  `ClientPacketListener#sendCommand` and never post `ClientChatEvent`. Client commands
  are registered through `RegisterClientCommandsEvent`; a matching
  `ClientCommandHandler#runCommand` returns `true` and the line never reaches the server.

### 7.4 GUI, persistence and chunk-format drift

- 1.19.2 `AbstractWidget` exposes public `x`/`y` fields and `getWidth()`/`getHeight()`
  (no `getX()`/`getY()`); `Button.builder(...)` does not exist (use
  `new Button(x, y, w, h, Component, Button.OnPress)`); `ConnectScreen.startConnecting`
  takes four args.
- 1.19.2 `level.dat` has no `ForgeData` compound (it is dropped by the first vanilla
  save), so the return mark is stored as `SavedData` via `DimensionDataStorage`
  (`<save>/data/chunkporter_source.dat`).
- Chunks use DataVersion 3120, biomes in section palettes, and entities in the separate
  `entities/` region (position stored as an IntArray in this version).

### 7.5 Evidence

`qa/T23/build.log` (clean build + tests), `qa/T23/porting-notes-diff.txt` (verified
drift list + genuinely captured compile-error record),
`qa/T23/compile-error-1.19.2-drift.txt` (raw capture), and
`qa/T23/DEFERRED-STATUS.md` (live in-game regression deferred to the harness on a
machine that can launch 1.19.2).

## 8. 1.18.2 target (`forge-1.18.2`, `fabric-1.18.2`, T22)

Both 1.18.2 modules are thin mirrors of the 1.20.1 glue, built with JDK 17:
`forge-1.18.2` uses ForgeGradle 6.0.54 + Forge 40.3.11 (official 1.18.2
mappings), `fabric-1.18.2` uses Loom 1.5.8 + Fabric Loader 0.16.14 + Fabric API
0.77.0+1.18.2. The 1.18+ chunk payload format and `core` are unchanged; the
canonical window stays the overworld `minSectionY = -4`, 24 sections.

### 8.1 Mixin hooks: SRG names identical, one packet absent

`javap -p -s` on `forge-1.18.2-40.3.11-srg.jar` confirmed every hooked member
keeps the same SRG name as 1.20.1:

| Hook | 1.18.2 SRG |
|---|---|
| `handleLevelChunkWithLight` | `m_183388_` |
| `handleChunkBlocksUpdate` | `m_5771_` |
| `handleBlockUpdate` | `m_6773_` |
| `handleBlockEntityData` | `m_7545_` |
| `handleForgetLevelChunk` | `m_5729_` |
| `handleOpenScreen` | `m_5980_` |
| `handleContainerContent` | `m_6837_` |
| `handleContainerSetSlot` | `m_5735_` |
| `handleContainerClose` | `m_7776_` |
| `ClientboundLevelChunkPacketData.buffer` | `f_195648_` |
| `CompoundContainer.container1/2` | `f_18910_` / `f_18911_` |

**`ClientboundChunksBiomesPacket` / `handleChunksBiomes` does not exist in
1.18.2** (introduced in 1.19). The biome-update hook was removed from both
`ChunkPacketCaptureMixin`s, `CaptureManager.onChunkBiomes` and
`forge-1.18.2/mixin-mappings.tsrg`; biomes arrive inside the chunk column
payload in 1.18.2 and are covered by the baseline + `RegistrySnapshot`.

### 8.2 API drift fixed in the 1.18.2 glue

- **Registries**: `BuiltInRegistries.*` / `Registries.*` (1.19.2+) -> 1.18.2
  `Registry.BLOCK`, `Registry.BLOCK_ENTITY_TYPE`, `Registry.ENTITY_TYPE`,
  `Registry.BIOME_REGISTRY`, `Registry.DIMENSION_REGISTRY`,
  `Registry.LEVEL_STEM_REGISTRY`, `Registry.DIMENSION_TYPE_REGISTRY`,
  `Registry.STRUCTURE_SET_REGISTRY`.
- **Text components**: `Component.translatable(...)` / `Component.literal(...)`
  (1.19+) -> `new TranslatableComponent(...)` / `new TextComponent(...)`.
  `TranslatableContents` -> `TranslatableComponent#getKey()`.
- **Forge events**: `ClientPlayerNetworkEvent.LoggingIn/LoggingOut` ->
  `LoggedInEvent/LoggedOutEvent`; `ScreenEvent.Init.Post` ->
  `ScreenEvent.InitScreenEvent.Post`; `PlayerInteractEvent#getLevel()` ->
  `getWorld()`.
- **Forge networking**: `SimpleChannel.MessageBuilder#consumerMainThread` does
  not exist in 1.18.2; messages register `.consumer(...)` and each handler calls
  `context.get().enqueueWork(...)` + `setPacketHandled(true)`.
- **Commands**: `CommandSourceStack#sendSuccess(Supplier<Component>, boolean)` ->
  `sendSuccess(Component, boolean)`; `getPlayer()` ->
  `getEntity() instanceof ServerPlayer`; client-side server-command forwarding
  uses `LocalPlayer#chat("/" + command)` because
  `ClientPacketListener#sendCommand` does not exist yet (1.18.2's
  `ServerboundChatPacket` starting with `/` is dispatched as a command).
- **Widgets**: `Button.builder(...).bounds(...).build()` ->
  `new Button(x, y, w, h, Component, OnPress)`;
  `AbstractWidget#getX()/getY()` -> public fields `x`/`y`
  (`getWidth()/getHeight()` exist).
- **Client world opening**: `Minecraft#createWorldOpenFlows().loadLevel(...)`
  (1.19+) -> `Minecraft#loadLevel(String)`; `ConnectScreen#startConnecting`
  takes 4 args (no trailing flag).
- **World creation (1.18.2 chain)**: `WorldLoader`, `WorldOptions`,
  `WorldDimensions`, `WorldDataConfiguration`, `WorldPresets` and
  `FlatLevelGeneratorPresets` do not exist in 1.18.2. `WorldCreator` now builds
  `WorldGenSettings` from `RegistryAccess.BUILTIN.get()` (normal:
  `WorldPreset.NORMAL.create(...)`; flat/void: `FlatLevelGeneratorSettings` +
  `new FlatLevelSource(structureSets, settings)` +
  `WorldGenSettings.withOverworld`), loads a stem with
  `Minecraft#makeWorldStem(packRepository, false, settings::getDataPackConfig,
  supplier)` (the supplier round-trips the settings through
  `WorldGenSettings.CODEC` into data-pack registries, as vanilla does), and
  after the region writer runs calls `LevelStorageAccess#saveDataTag` + closes
  the stem/access + `Minecraft#loadLevel(levelId)`.
- **Chunk storage**: `ChunkNbtComposer.DATA_VERSION` is 1.18.2's **2975**
  (1.20.1 wrote 3465); `WorldStem#registries()` ->
  `WorldStem#registryAccess()`; `LevelStem#type()` -> `typeHolder()`.
- **Fabric 1.18.2**: Fabric API 0.77.0 ships only the v1 client command API
  (`net.fabricmc.fabric.api.client.command.v1.ClientCommandManager.DISPATCHER`,
  no `ClientCommandRegistrationCallback` / v2 package):
  `ClientCommandHandler` registers directly on the v1 dispatcher from the
  client entrypoint. `ClientPlayConnectionEvents`, `UseBlockCallback` and
  `ClientPlayNetworking` keep their 1.20.1 shapes.

### 8.3 Verification status

Build/test evidence for T22 lives in `qa/T22/`. Live in-game regression of the
1.18.2 clients/servers (harness verdict) is deferred to the T37/T17 harness on
this machine (the MCP launcher cannot run 1.18.2 in the T22 session); see
`qa/T22/DEFERRED-STATUS.md`.


## 9. T39：1.20.2–1.20.6 批量区块记录

- 本带不是 `ClientboundChunksPacket` 聚合包，而是 `ClientboundChunkBatchStartPacket` +
  逐块 `ClientboundLevelChunkWithLightPacket` + `ClientboundChunkBatchFinishedPacket`。
  原有 6 个区块 hook 外新增 `handleChunkBatchStart` / `handleChunkBatchFinished`；
  每个整块仍立即提交 baseline，批量核算复用 core `ChunkBatchTracker`，不能等 finish。
- Forge 1.20.2–1.20.6 的旧 `NetworkRegistry.newSimpleChannel`/`NetworkEvent` 已被移除，
  改用 `ChannelBuilder.named(...).networkProtocolVersion(1).simpleChannel()` +
  `CustomPayloadEvent.Context` + `CHANNEL.send(msg, PacketTarget)`；1.20.6 必须 Java 21。
- NeoForge 20.4 是 FML 2.x 的 payload 1.0（`RegisterPayloadHandlerEvent` +
  `CustomPacketPayload.write/id` + `FriendlyByteBuf.Reader`），20.6 才是与 1.21.1
  接近的 `RegisterPayloadHandlersEvent` + `StreamCodec`；loader 主版本分别为
  1/2/3，不能照抄 1.21.1 的 `[4,)`。NeoForge 1.20.2 组合因可达镜像缺 module
  元数据暂缓（见 `qa/T39/DEFERRED-STATUS.md`）。
- 详细版本、API 与逐目标证据索引见 `docs/era-1.20.2-1.20.6.md` 和 `qa/T39/`。

## 10. 1.12.2 target (`legacy-1.12.2`, T33) — the numeric-id era

1.12.2 is the first pre-flattening target: blocks are numeric ids
(`Blocks`/`Data`/`Add` nibble arrays), items are `id + Damage + tag`, and the
chunk layout is the old `Level` NBT. The conversion engine lives in the pure-Java
core package `com.chunkporter.core.legacyid` (`LegacyNumericCodec`,
`LegacyItemCodec`); the era specifics are documented in `docs/era-1.12.md`.
T34 owns the capture/import glue on top.

### 10.1 Standalone build isolation (T35 reuses this scheme)

ForgeGradle 2.3 needs **Gradle 4.9 + JDK 8** and cannot join the Gradle 8
multi-project in `settings.gradle`, so the target lives in a self-contained
Gradle build directory:

```
legacy-1.12.2/
  build.gradle            # ForgeGradle 2.3-SNAPSHOT, Forge 1.12.2-14.23.5.2847, MCP stable_39
  settings.gradle         # rootProject.name = 'chunkporter-legacy-1.12.2'  (NOT included by the main repo)
  gradle/wrapper/gradle-wrapper.properties  # Gradle 4.9 (Tencent mirror URL — services.gradle.org
                                            # is TLS-intercepted on this network; JDK 8 rejects the cert)
  src/main/java/...       # loader glue (RegistrySnapshotAdapter, ChunkPorterMod)
  src/main/resources/mcmod.info
```

Key properties of the scheme:

- The main repo's `settings.gradle` does **not** include `legacy-1.12.2`; a
  root `gradlew build` never touches it and the JDK 17 toolchain never sees
  ForgeGradle 2.3.
- Builds run with the T28 JDK 8 toolchain
  (`t28/.toolchain-t28/jdk8u514-b01`):
  `cd legacy-1.12.2 && set JAVA_HOME=<jdk8> && gradlew.bat setupCIWorkspace build releaseJar`.
- `legacy-1.12.2/gradle.properties` raises the heap to `-Xmx4G`: FG 2.3's
  `genSrgs` OOMs with the default heap. A failed first setup also poisons the FG
  cache (every later run marks `genSrgs`/`deobfMcMCP` SKIPPED and `compileJava`
  then fails with missing `cpw.mods.fml` classes) — recover with
  `gradlew cleanCache setupCIWorkspace build`
  (forge/forgegradle#202; recorded from this build, see
  `qa/T33/build-1122.log`).
- The only coupling to the main repo is the pre-built `core` jar as a file
  dependency: run `gradlew :core:jar` at the repo root first; `core` is Java 8
  bytecode (`--release 8`) so the JDK 8 build consumes it directly. The jar task
  bundles core classes like the Forge/Fabric modules do.
- The `releaseJar` task copies the built mod jar to the main repo's
  `releases/chunkporter-1.12.2-forge-<version>.jar` (the releases directory is
  the interchange point between the standalone builds and the main repo; it is
  gitignored).
- FG 2.3-SNAPSHOT resolves from `maven.minecraftforge.net` (2.3.4-gfc67182,
  verified in `qa/T33/build-1122.log`); no fork or local patch was needed.

### 10.2 Registry glue and hook contract

- `RegistrySnapshotAdapter` expands every `IBlockState` of every registered
  `Block` (`BlockStateContainer#getValidStates()` × `Block#getMetaFromState`)
  into the export-side `StateResolver` table and builds the inverse
  (`StateEncoder`) for the import side; items and biomes go through the same
  live-registries pattern (`ForgeRegistries` / `Item.REGISTRY` /
  `Block.REGISTRY`). Missing entries surface as the core codec's batched
  missing-ids error — the adapter itself never guesses.
- **Chunk baseline hook for T34**: `net.minecraft.network.play.server.SPacketChunkData`
  (fields `chunkX`, `chunkZ`, `includeExtract`-era layout: `chunks` byte[] with
  expanded size array). 1.12.2 Forge has **no Mixin support and no chunk packet
  events** — capture must go through a coremod/ASM transformer (or a Sponge Mixin
  bootstrapped by a dummy coremod `ITweaker`). Tile entities ride separately via
  `SPacketUpdateTileEntity`. This is the T34 deliverable; the seam is documented
  here so the re-derivation is mechanical.

### 10.3 Verification status

- `:core:test` (JDK 17, `--release 8` bytecode) covers the conversion engine:
  10 tests in `LegacyNumericCodecTest` incl. the golden binary round trip.
- `qa/T33/` carries the evidence: `roundtrip-PASS`, `missing-id.txt` (both
  produced by `qa/T33/LegacyFixtureTool12.java` **compiled and executed under
  the JDK 8 toolchain** — proving the core bytecode runs on Java 8),
  `build-core-test.log`, `build-1122.log` (standalone FG 2.3 build), and
  `DEFERRED-STATUS.md` for the live-game regression.


## 11. 26.x targets (`forge-26.3`, `fabric-26.3`, `neoforge-26.3`, T26/T27)

The 26.x band keeps its own era document, `docs/era-26x.md`, which is the source of
truth for the 26.3 Minecraft-layer drift (identifier rename, record ChunkPos, the
`{id, properties}` palette, fixed-size section wire, SavedData migration, the GUI
record refactor) and now also for the loader-layer facts. Summary of what is
loader-specific in 26.3:

- **Vanilla/26.3 core**: game jar fully deobfuscated, no mappings/refmap anywhere;
  `SavedDataType` is a 4-arg record (Fabric/Forge pass `null` for the DataFixTypes
  slot; only NeoForge patches a 3-arg overload).
- **Forge 26.3 (ForgeGradle 7 + Gradle 9.7.1)**: `SubscribeEvent` moved to
  `net.minecraftforge.eventbus.api.listener`; events are records with a static
  `EventBus BUS`; `TickEvent.ServerTickEvent.Post` replaces phase checks;
  `ModList.get()` removed. Forge keeps `ModConfig.Type.SERVER` and the
  `@EventBusSubscriber(bus=...)` attribute (unlike NeoForge's FML 12). Build needs
  a JDK 8 reachable through the `JAVA_HOME_8_X64` env var because FG7's mcmaven
  pipeline re-patches the game jar.
- **Fabric 26.3 (Loom 1.19.7 non-remap plugin `net.fabricmc.fabric-loom` +
  Gradle 9.8.0)**: plain `implementation` instead of `modImplementation`, no
  mappings lines; Fabric API renamed the client command facade to
  `ClientCommands`; loader 0.20.1.
- Plain-JVM tests on FG7 need `SharedConstants.tryDetectVersion()` +
  `Bootstrap.bootStrap()` (see `forge-26.3`'s `MinecraftBootstrapListener`).
- **Height accessor (26.3)**: `LevelHeightAccessor.getMinSection()` was renamed to
  `getMinSectionY()` (`getSectionsCount()` kept its name). `40b7eb3` switched the
  ExportPipeline windows to `level.getMinSection()` for every target while the
  root build excludes the standalone 26.3 modules; `forge-26.3` / `neoforge-26.3`
  failed to compile until the 1.0.0 release build caught it and the calls were
  moved to `getMinSectionY()` (same as their `IntoCurrentImporter`).
- Build/test evidence: `qa/T27/matrix.txt`; live-game regression deferred in
  `qa/T27/DEFERRED-STATUS.md`.

## 12. 1.14.4 target (`forge-1.14.4`, T29)

The first legacy-band target: Minecraft 1.14.4, Forge 28.2.28, and the whole mod
(glue + bundled core) ships as Java 8 bytecode. The module compiles with the JDK 17
toolchain under `options.release = 8`; ForgeGradle's MCP pipeline needs a real JDK 8
for its own vanilla-source recompile step, discovered through the standard Java
toolchain mechanism — `org.gradle.java.installations.paths` in `gradle.properties`
points at the T28 Temurin 8u514 toolchain (path escaped with `\uXXXX` because
`gradle.properties` is ISO-8859-1). `:forge-1.14.4:build` therefore runs the
Mojang-official-mapping pipeline on the same Gradle 8.14.3 wrapper as every other
band; no standalone build dir was needed.

### 12.1 Mappings reality check

`mappings channel 'official', version '1.14.4'` yields the 1.14.4 Mojang names,
which are NOT the 1.17+ names: the protocol/package restructure happened inside
Mojang's codebase at 1.17. Key renames vs the 1.18.2 glue this module was ported
from (all verified by `javap` against `forge-1.14.4-28.2.28_mapped_official_1.14.4.jar`):

| 1.18+ official | 1.14.4 official |
|---|---|
| `net.minecraft.network.protocol.game.Clientbound*` | `net.minecraft.network.play.server.S*Packet` |
| `ClientPacketListener` | `net.minecraft.client.network.play.ClientPlayNetHandler` |
| `ClientboundLevelChunkWithLightPacket` + `ClientboundLevelChunkPacketData` | one `SChunkDataPacket` (buffer via `getReadBuffer()`, heightmaps `getHeightmaps()`, block-entity tags `getBlockEntitiesTags()`) |
| `ClientboundForgetLevelChunkPacket` | `SUnloadChunkPacket` |
| `CompoundTag`/`ListTag`/`NbtIo` | `CompoundNBT`/`ListNBT`/`CompressedStreamTools` |
| `Component`/`TextComponent`/`TranslatableComponent`/`ChatFormatting` | `ITextComponent`/`StringTextComponent`/`TranslationTextComponent`/`TextFormatting` |
| `Level`/`ServerLevel`/`ClientLevel`/`LevelChunk` | `World`/`ServerWorld`/`ClientWorld`/`Chunk` |
| `LevelStorageSource`(+`.LevelStorageAccess`) | `SaveFormat`(+`SaveHandler`) |
| `SavedData`/`DimensionDataStorage.computeIfAbsent(fn,sup,name)` | `WorldSavedData`/`DimensionSavedDataManager.computeIfAbsent(sup,name)` |
| `Minecraft#loadLevel`/`setScreen`/`managedBlock` | `Minecraft#selectLevel`/`setScreen`/inherited `ThreadTaskExecutor#managedBlock` |
| `Player.containerMenu`/`menu.containerId`/`menu.slots` | same names (stable) |
| `CompoundContainer` | `net.minecraft.inventory.DoubleSidedInventory` (`container1/2`, same SRG fields) |
| `ForgeConfigSpec`/`SimpleChannel`/`NetworkEvent.Context#enqueueWork` | same (Forge-era classes barely moved) |

Forge 1.14.4 gaps that changed behaviour, not just names:

- **No `RegisterClientCommandsEvent`** (client commands arrive in Forge 1.15.2).
  The client command layer intercepts `ClientChatEvent` instead: a
  `/chunkporter ...` line is cancelled before the packet is built and dispatched
  locally; everything else reaches the server untouched.
- **No `RegisterCommandsEvent`** (1.15.2). The server command registers on the
  Brigadier dispatcher from `FMLServerStartingEvent#getCommandDispatcher()`;
  sources are `net.minecraft.command.CommandSource` with
  `hasPermission(int)`/`sendSuccess(ITextComponent, boolean)`/`sendFailure(...)`.
- **No `SimpleChannel#isRemotePresent`** (1.16.x). The transfer channel cannot
  probe channel presence; sending to a vanilla client is a harmless unknown
  payload drop, so the guard was replaced with a log line.
- **No `FMLClientSetupEvent#enqueueWork`**; the part-file cleanup hops onto the
  client thread via `event.getMinecraftSupplier().get().execute(...)`.
- **No Mixin on the compile classpath** (1.14.4 ships Mixin 0.7.11 as a coremod
  and the 0.7.11 line was never published to a public Maven): compileOnly
  `org.spongepowered:mixin:0.8.5`; the 0.8.5-generated refmap carries the SRG
  names the 0.7.11 runtime resolves.
- **`SCloseWindowPacket` has no id getter** (private field): the container-close
  hook reads the id off the player's currently open menu at HEAD (the close
  always targets the open menu, and vanilla resets it after the hook returns).
- **1.14.4 buttons are `String`-message widgets**: the pause-menu split finds the
  vanilla save-and-quit button by comparing `Button#getMessage()` with the
  resolved translation of `menu.returnToMenu` (locale-proof, the key has no
  format args) and builds both halves from resolved strings.
- **Entity positions**: `Entity` has public `x/y/z`, `xChunk/zChunk`, `removed`
  fields and `saveWithoutId(CompoundNBT)`/`getEncodeId()` (stable names).

### 12.2 World creation (no WorldStem era)

1.14.4 has no `WorldStem`/`PackRepository`/`RegistryAccess`; the vanilla chain is
`SaveFormat#getDataTagFor` -> `new WorldInfo(WorldSettings, name)` ->
`SaveHandler#saveLevelData(WorldInfo)` -> `Minecraft#selectLevel(folder, title,
settings)`. The import keeps the four-phase shape: phase 2 only picks a free save
id (`SaveFormat#isNewLevelIdAcceptable`/`levelExists`), phase 3 (RegionWriterImpl)
creates the save directory and writes region files offline, and phase 4 writes
`level.dat` with the writer's spawn through `SaveHandler#saveLevelData` before
calling `selectLevel`, which then loads the existing data instead of generating a
fresh world. The spawn cannot be set through a `WorldInfo#setSpawn(pos, angle)`
— 1.14 takes `setSpawn(BlockPos)` only. World types: no void preset in 1.14, so
`THE_VOID` falls back to `WorldType.FLAT` (documented in `WorldGenerator`).

Dimension identity is `DimensionType.getName(type)` (the only per-dimension
ResourceLocation in 1.14); storage folders come from
`DimensionType#getStorageFolder(File)` (`""`/`DIM-1`/`DIM1`), and the save root
from any `ServerWorld#getLevelStorage().getFolder()` (no `getWorldPath`).

### 12.3 Chunk data (1.14 target direction)

- Export (server): `ChunkSerializer.write(ServerWorld, IChunk)` produces the 1.14
  chunk root `{DataVersion=1976, Level:{...}}` with entities inside
  `Level.Entities`; conversion to canonical runs through the core
  `LegacySectionCodec.toCanonical` with the biome-name table built from
  `Registry.BIOME` (registration order = the save's stored ids).
- Import (offline writer): the inverse is `world/Legacy14Composer` — canonical
  sections are re-packed to the 1.14 STRADDLING bit stream
  (`bit = cell * bits`), all-air sections are written without Palette/BlockStates,
  biomes collapse to `Level.Biomes` int[256] (middle-of-4x4 sampling, matching
  `LegacySectionCodec.biomeSection` in the other direction), entities stay in the
  chunk (no entities region exists in 1.14, so all entities-dir plumbing from the
  1.18 writer is gone), `Status` is written as the vanilla 1.14 string `"full"`,
  and lighting is stripped (`isLightOn = 0`).
- The 1.20.1 wire-section parser (`CanonicalChunkParser`) does NOT apply: a
  1.14.4 client's `SChunkDataPacket` carries the 1.14 buffer layout, parsed by the
  capture layer of this target; the golden fixture
  (`core/src/test/resources/golden/legacy-1.14.4.nbt`) pins the target shape.
- Region files: `RegionFile(File)` single-arg ctor, no `flush()` — close() only.

### 12.4 Verification status

`:forge-1.14.4:build` green (29 tests, jar + reobf + refmap with all 9 SRG
targets verified — `qa/T29/build.log`), `:core:test` green (402 tests —
`qa/T29/core-test.log`), Java 8 load/run probe green (`qa/T29/java8.txt`).
Live in-game regression is deferred to the T37/T17 harness (the MCP launcher
cannot run 1.14.4 here); see `qa/T29/DEFERRED-STATUS.md`.



## 13. 1.15.2 target (`forge-1.15.2`, T30)

Second legacy-band target: Minecraft 1.15.2, Forge 31.2.60, official mappings
(`mappings channel: 'official', version: '1.15.2'` — Mojang has published
official maps for every version since 1.14.4), same build shape as §12:
JDK 17 toolchain + `options.release = 8`, MCP pipeline on the shared T28
JDK 8 toolchain, one `mixin-mappings.tsrg` per module.

### 13.1 Drift vs 1.14.4 (all verified by javap — see `qa/T30/diff-notes.txt`)

- **Chunk NBT**: layout identical to 1.14.4 except DataVersion 2230 and
  `Level.Biomes` int[256] → int[1024] per-4×4×4-cell ids (index
  `sectionY * 64 + cell`). The canonical per-section biome containers map
  one-to-one (no column collapsing — vertical biome variation survives); the
  straddling `BlockStates` packing, `Status = "full"`, chunk-embedded entities
  and verbatim heightmaps are unchanged.
- **Mixin hooks**: all 9 `ClientPlayNetHandler` handlers and both
  `DoubleSidedInventory` fields keep their 1.14.4 SRG names in the 1.15.2
  SRG jar (`func_147263_a` … `func_147276_a`, `field_70477_b/field_70478_c`),
  so the tsrg is content-identical to the 1.14.4 one.
- **`Entity` positions**: 1.14.4 official had public `x/y/z`; 1.15.2 makes
  them private with `getX()/getY()/getZ()` (compile error on transplant).
- **`RegionFile`**: `RegionFile(File)` → `RegionFile(File, File)`; the second
  argument is the folder for oversized-chunk (`.mcc`) data — pass the region
  directory itself.
- **Forge network API**: `SimpleChannel.MessageBuilder.direction(...)` is
  gone in Forge 31.x; the direction is an argument of
  `messageBuilder(Class, int, NetworkDirection)`.
- **`pack.mcmeta`**: pack_format 4 → 5 (resource pack format of 1.15–1.16.1).
- **Still-absent Forge APIs** (compared to 1.20.1):
  `SimpleChannel#isRemotePresent` and `FMLClientSetupEvent#enqueueWork`
  arrive in 1.16.x; `RegisterCommandsEvent` exists in 1.15.2 but the module
  keeps the proven `FMLServerStartingEvent#getCommandDispatcher()`
  registration path from T29.

### 13.2 Verification status

`:forge-1.15.2:build` green (30 tests — the T13 round trip grew a per-cell
biome assertion for the 1024-entry array; jar + reobf + refmap with all 9 SRG
targets verified — `qa/T30/build.log`), `:core:test` green (424 tests —
`qa/T30/core-test.log`). Glue + bundled core ship as major-version-52
bytecode (verified from the built jar's class headers). The plan's QA failure
path (a 1.16-only class name in a 1.15.2 build caught at compile time) is
captured in `qa/T30/diff-notes.txt` §4. Live in-game regression is deferred
to the T37/T17 harness (same constraint as §12.4); see
`qa/T30/DEFERRED-STATUS.md`.

Environment note for future bring-ups: from a cold ForgeGradle cache,
BMCLAPI may serve an anti-bot page instead of `mcp_config` zips to non-browser
download clients, which ForgeGradle then caches as a corrupt archive
("Invalid patcher dependency … zip END header not found"). Re-seeding the
cache file with the real zip (sha1-matched against upstream) resolves it;
nothing in the repo changes. Details in `qa/T30/diff-notes.txt` §5.

## 14. 1.7.10 target (`legacy-1.7.10`, T35) — the pre-IBlockState era

1.7.10 is the oldest supported band: numeric block ids with no state system at
all, the pre-DataVersion `Level` chunk layout, un-namespaced short tile-entity
ids (`Chest`, `Trap`, `Furnace`, ...) and ForgeGradle 1.2-era tooling. Every
layout fact was verified against the real vanilla 1.7.10 client jar
(SHA-1 `e80d9b3bf5085002218d4be59e668bac718abbc6`, official Mojang object
store) and is documented in `docs/era-1.7.10.md`; the conversion engine is
`Legacy7SectionCodec` (core, pure Java 8) reusing the T33 machinery
(`LegacyNumericCodec.buildLegacySection`, `biomeSection`, `LegacyItemCodec`).
T36 owns the capture/import glue on top (S21PacketChunkData wire, region
write-back, world creation).

### 14.1 Standalone build (ForgeGradle 1.2 era)

Same isolation scheme as §10.1: `legacy-1.7.10/` is a self-contained Gradle
build (wrapper Gradle 4.9 via the Tencent mirror, JDK 8 toolchain at
`C:/Tools/jdk8/jdk8u514-b01`, `core` injected as the pre-built Java 8 jar,
`releaseJar` copies the artifact to `releases/`). The main repo's
`settings.gradle` does not include it.

Toolchain selection (probes in `qa/T35/original-toolchain-probes.txt`):

- The ORIGINAL `net.minecraftforge.gradle:ForgeGradle:1.2-SNAPSHOT` is still
  hosted on `maven.minecraftforge.net`, but it downloads Minecraft from
  `s3.amazonaws.com/Minecraft.Download` (dead — DNS no longer resolves) and
  MCP mappings from `mcpbot.bspk.rs` (dead — DNS no longer resolves). Recorded
  as the would-be blocker; not used.
- The build uses the maintained anatawa12 fork
  `com.anatawa12.forge:ForgeGradle:1.2-1.1.1` (Maven Central). Verified by
  decompiling the plugin jar: its s3 constants are dead code (no referencing
  classes), the version JSON resolves through the live piston-meta manifest and
  MCP mappings through `maven.minecraftforge.net/de/oceanlabs/mcp`
  (`snapshot_20140925`, the newest hosted 1.7.10 snapshot).
- Result: `legacy-1.7.10` `setupCIWorkspace build releaseJar` → `BUILD
  SUCCESSFUL` (`qa/T35/build.log`), producing the reobfuscated
  `chunkporter-1.7.10-forge-1.0.0-alpha.1.jar` (155 bundled core classes, Java 8
  bytecode, `mcmod.info` version-expanded).
- **JDK 7 is not installed on this machine** (only the T28 JDK 8 toolchain and
  JRE 8). It is not required for this mod: the glue compiles with Java 8 sources
  and the 1.7.10 Forge runtime runs on Java 8. Compiled-era honesty is recorded
  here rather than installing around it.

### 14.2 Registry glue and hook contract

- `RegistrySnapshotAdapter` (legacy-1.7.10) builds the era tables from the live
  FML registries. API names verified by `javap` against the FG-generated
  deobf jar (`build/tmp/deobfBinJar/deobfed.jar`), not from memory:
  `cpw.mods.fml.common.registry.GameData.getBlockRegistry()/getItemRegistry()`
  (1.7.10 FML is `cpw.mods.fml`, not `net.minecraftforge.fml`),
  `FMLControlledNamespacedRegistry#getObjectById/getObject` and the inherited
  `RegistryNamespaced#getNameForObject/getIDForObject`, and
  `BiomeGenBase.getBiomeGenArray()` (`biomeList` itself is private in MCP).
- 1.7.10 has **no IBlockState** — there is no T33-style state expansion. The
  reversible contract is the core `cport_legacy_meta` marker: the glue resolver
  emits `{Name, cport_legacy_meta}` with the raw 4-bit metadata, and the codec
  keeps `(Name, Properties, marker)` as the palette identity, so the round trip
  is exact with no per-block metadata table. Bare 1.7.10 registry names
  (`stone`, mod entries as `modid.name`) are normalized to
  `minecraft:<name>` on export.
- **Chunk baseline hook (implemented in T36)**: `S21PacketChunkData`
  (`handleChunkData`/`func_147263_a`) + `S35PacketUpdateTileEntity`
  (`handleUpdateTileEntity`/`func_147273_a`), injected by the
  `ChunkPorterLoadingPlugin`/`ChunkCaptureTransformer` coremod — same ASM seam
  as 1.12.2 (§10.2). The S21 wire layout was verified by `javap -c` against the
  real vanilla 1.7.10 client jar (not the plan notes): header
  `{int x, int z, bool loadExisting, short chunkMask, short addMask, int len,
  zlib payload}`, payload = **grouped** Blocks/Data/BlockLight(/SkyLight) arrays
  per masked section, then Add arrays per the addMask, then a 256-byte biome
  tail gated on load-existing — **no heightmap, no tile entities**. The S21/S35
  accessors are unmapped in snapshot_20140925 and keep their `func_*` names in
  dev and production runtimes. Core parser: `Legacy7WireCodec`. Known capture
  limitation: fresh chunks stream in as `S26PacketMapChunkBulk` during initial
  load and are not hooked (docs/era-1.7.10.md §7).

## 15. 1.7.10 import side and full flow (T36)

- **Import write-back**: `Legacy7LevelDat` (era `level.dat`: `version=19133`,
  **no `DataVersion`** — verified from the `WorldInfo`/`GameRules` constant
  pools; era GameRules only: no `randomTickSpeed`/`doWeatherCycle`) +
  `LegacyImportPipeline.convertAllLegacy7` (every chunk converted before any
  error; one batched missing-ids message; `Level.xPos/zPos` stamped from the
  container) + the shared `AnvilRegionWriter`.
- **World creation**: `legacy7.world.LegacyWorldCreator` writes
  `<mcDataDir>/saves/<name>` with the validated gzipped `level.dat` (read-back
  re-validated) plus an empty `region/` folder; 1.7.10 has no creation API — the
  save directory is the internal path (docs/era-1.7.10.md §11).
- **Commands**: `ChunkPorterCommand` registered via Forge's
  `ClientCommandHandler` (1.7.10 has no client command event; the handler is
  processed before the chat send, so it never reaches the server). Grammar =
  the core parser's 1.20.1 grammar.
- **Offline full-flow harness**: `qa/T36/LegacyFixtureTool36.java` compiled and
  run under the JDK 8 toolchain: S21 payloads (grouped arrays, Add-carrying
  modded section) + S35 tile-entity record → `LegacyCaptureReplay` → canonical →
  `.cport` → `Legacy7LevelDat` → `convertAllLegacy7` → region write → read-back
  → `NbtDiffer`; failure evidence in `anvil-legacy.txt` (wrong-era level.dat,
  truncated/corrupt region with attribution) and `missing-id.txt`.

### 14.3 Verification status (T35; extended for T36 in the qa/T36 evidence)

- `:core:test` (JDK 17, `--release 8` bytecode): 460 tests, 0 failures —
  including 15 in `Legacy7SectionCodecTest` (same-era round trip incl.
  Add-carrying modded sections and the `cport_legacy_meta` contract, verbatim
  Biomes/HeightMap retention, short tile-entity ids, era error contract, and
  the golden binary fixture `legacy-1.7.10.nbt`).
- `qa/T35/` carries the evidence: `roundtrip-1.7.10.txt`, `roundtrip-PASS`,
  `nbt-diff.txt` (all produced by `qa/T35/LegacyFixtureTool35.java` **compiled
  and executed under the JDK 8 toolchain** — Java 8 runtime proof),
  `build.log` (standalone FG 1.2 build), `build-core-test.log`,
  `original-toolchain-probes.txt`, and `DEFERRED-STATUS.md`.

## 16. 1.16.5 targets (`forge-1.16.5`, `fabric-1.16.5`, T31)

### 16.1 Forge naming reality (MCP class names + official member names)

ForgeGradle 6 with `mappings channel: 'official'` on the 1.14–1.16 band does
NOT produce full Mojang class names (that is what Loom's
`officialMojangMappings` does). It keeps the MCP class names from
`mcp_config-joined.tsrg` and applies only the official member names. The two
targets therefore use different spellings for the same game:

| Mojang official (Fabric) | Forge 'official' (1.16.5 MCP) |
| --- | --- |
| `net.minecraft.client.multiplayer.ClientPacketListener` | `net.minecraft.client.network.play.ClientPlayNetHandler` |
| `net.minecraft.world.level.Level` | `net.minecraft.world.World` |
| `net.minecraft.nbt.CompoundTag` | `net.minecraft.nbt.CompoundNBT` |
| `net.minecraft.world.inventory.AbstractContainerMenu` | `net.minecraft.inventory.container.Container` |
| `net.minecraft.world.CompoundContainer` | `net.minecraft.inventory.DoubleSidedInventory` |
| `net.minecraft.world.level.dimension.LevelStem` | `net.minecraft.world.Dimension` |
| `net.minecraft.world.level.levelgen.WorldGenSettings` | `net.minecraft.world.gen.settings.DimensionGeneratorSettings` |
| `net.minecraft.resources.ResourceKey` | `net.minecraft.util.RegistryKey` |
| `net.minecraft.core.RegistryAccess$RegistryHolder` | `net.minecraft.util.registry.DynamicRegistries$Impl` |
| `net.minecraft.world.level.storage.LevelStorageSource$LevelStorageAccess` | `net.minecraft.world.storage.SaveFormat$LevelSave` |
| `net.minecraft.client.Minecraft$ServerStem` | `net.minecraft.client.Minecraft$PackManager` |
| `net.minecraft.world.level.storage.LevelResource` | `net.minecraft.world.storage.FolderName` |

The complete 1.16.5 official→MCP class map is committed as
`qa/T31/official-to-mcp-class-map.txt` (built by joining Loom's
`mappings-base.tiny` with the MCPConfig joined tsrg; 5445 classes), and the
compile classpath class list as `qa/T31/mc-1.16.5-mapped-classes.txt`.
Mixin source must use the Forge spellings; `mixin-mappings.tsrg` then uses
IDENTITY class lines (MCP class name = SRG class name) plus the member rows with
source-side descriptors — the 1.14.4 layout works verbatim because the hooked
members did not change between 1.14.4 and 1.16.5.

### 16.2 Forge API drift fixed in the 1.16.5 glue

- `SMultiBlockChangePacket` was rewritten in 1.16.2: no `UpdateData` inner
  class, no `getUpdates()`; use `runUpdates(BiConsumer<BlockPos, BlockState>)`.
- `ServerWorld#getLevelStorage()` is gone (it returned `SaveHandler` in
  1.14). The world root is `MinecraftServer#getWorldPath(FolderName.ROOT)`.
- `Entity` lost the public `x`/`z` fields; use `getX()`/`getZ()`.
- `Registry.BIOME` (1.14 static field) is gone; `WorldGenRegistries.BIOME`
  (official `BuiltinRegistries`) replaces it, and
  `DynamicRegistries#registryOrThrow(Registry.BIOME_REGISTRY)` on a live
  registry holder. CAUTION: `WorldGenRegistries` class-initialization bootstraps
  `NoiseChunkGenerator` and fails outside a running game
  (`NullPointerException: Registry.key() because ... is null`), so unit tests
  must not touch it — the offline tests use a synthetic `minecraft:plains` table.
- Commands register through `RegisterCommandsEvent#getDispatcher()`;
  `FMLServerStartingEvent#getCommandDispatcher()` no longer exists.
- `Button` takes `ITextComponent` (Forge-added ctor); passing a plain
  `String` does not compile.
- `SimpleChannel.MessageBuilder` takes the direction in
  `messageBuilder(Class, int, NetworkDirection)`; the chained
  `.direction(...)` from 1.14.4 is gone.
- Dimension identity is `World#dimension()` (`RegistryKey<World>`, exists in
  1.16 already); `dimensionType()` returns `net.minecraft.world.DimensionType`.

### 16.3 Capture-side section window

Every 1.16.5 dimension is 256 blocks tall: 16 sections, lowest Y 0 — there is no
negative section Y anywhere in the band. `ExportPipeline` therefore pins the
capture parse window to `DimensionWindow.STANDARD` (0/16) instead of
`DimensionWindow.of()`, whose overworld entry is the 1.20.1 window (−4/24) and
would make `ChunkSectionCodec.readAll` demand 24 sections from a 16-section
payload. (Committed `forge-1.14.4` still uses `DimensionWindow.of()` — a
T29 follow-up, see `qa/T31/DEFERRED-STATUS.md`.)

### 16.4 Chunk data (1.16 target direction)

- Export (server): `ChunkSerializer.write` produces `{DataVersion=2586,
  Level:{...}}`; `core.anvil.LegacySectionCodec` already understands the
  1.16/1.17 era (data versions 2529–2730): non-straddling section data and
  `Level.Biomes` as 1024 per-cell ids (`sectionY * 64 + cell`).
- Import (offline writer): `world/Legacy16Composer` writes the same shape —
  `DataVersion=2586`, 1.16 sections (per-long packed, no straddling; all-air
  sections carry no Palette/BlockStates), `Level.Biomes` int[1024] flattened
  from the canonical per-section 4×4×4 cells, entities inside
  `Level.Entities`, `Status="full"`, `isLightOn=0`.
- `RegionFile` ctor changed to `(File regionFile, File cacheDir, boolean
  sync)`; `doesChunkExist`/`getChunkDataInputStream` keep their names.

### 16.5 Fabric target

Loom 1.10.5 works fine for 1.16.5 (the plan's "old Loom" note is not a
constraint): `minecraft com.mojang:minecraft:1.16.5` +
`loom.officialMojangMappings()` gives the full Mojang names, so the fabric
glue keeps the 1.18-style spellings (`ClientPacketListener`,
`CompoundContainer`, `WorldGenSettings`) that Forge cannot use on this
band. Fabric API `0.42.0+1.16` is the last build for the band (a wrong version
fails dependency resolution at configure time — `qa/T31/fabric-api-diff.txt`).
Loom generates `chunkporter-refmap.json` (intermediary targets) inside the
jar automatically; command executors are stubs, mirroring the committed
`fabric-1.20.1` module (the export pipeline is T10, not T31 scope).

### 16.6 Verification status

`:forge-1.16.5:build` green (29 tests, jar + reobf + refmap with all 9 SRG
targets javap-verified against `forge-1.16.5-36.2.42-srg.jar`, core bundled
as Java 8 bytecode — `qa/T31/verdict-PASS-forge`),
`:fabric-1.16.5:build` green (`qa/T31/verdict-PASS-fabric`),
`:core:test` green (424 tests — `qa/T31/fabric-core-build.log`). Live
in-game regression is deferred with the T37/T17 batch; see
`qa/T31/DEFERRED-STATUS.md`.

## 17. 1.17.1 targets (`forge-1.17.1`, `fabric-1.17.1`, T32)

The last legacy-band target: Minecraft 1.17.1, Forge 37.1.1 (the band's last
build), Fabric API 0.46.1+1.17 (the band's last Fabric API build — the line is
published as `+1.17`, not `+1.17.1`). The glue ships as Java 16 bytecode
(`options.release = 16`: the band runs on a Java 16 runtime) while core stays
Java 8; both build on the shared wrapper with the daemon JVM toolchain, and
ForgeGradle's MCP pipeline requests a real **JDK 16** toolchain
(`mcp_config` `java_target: 16`) — `.toolchain-t32/jdk-16.0.2` (Oracle OpenJDK
16.0.2 GA, untracked) is registered in `gradle.properties`
`org.gradle.java.installations.paths` next to the T28 JDK 8 path. Forge
production runtime is SRG-named with the **new 1.17+ scheme**
(`m_XXXXX_`/`f_XXXXX_`), so the module has its own
`mixin-mappings.tsrg`; the runtime Mixin is 0.8.4 (Forge 37.1.1 POM) whose
`CompatibilityLevel` enum supports JAVA_16, and the full crosswalk evidence is
`qa/T32/srg-notes.txt`.

### 17.1 Drift vs 1.16.5 (all verified by javap/client.txt — see `qa/T32/srg-notes.txt`)

- **Official names already use the 1.17+ scheme.** The package/protocol
  restructure happened at 1.17, so 1.17.1 official names match the 1.18.2 glue
  for most classes (`ClientPacketListener`, `Level`, `CompoundTag`,
  `ClientLevel`, `CompoundContainer`) — the 1.17 glue is therefore a hybrid:
  the 1.18.2 module's capture/entity/network shape with the legacy-band data
  layer of T29/T30.
- **No chunk-with-light split yet.** `ClientboundLevelChunkWithLightPacket`
  and `ClientboundLevelChunkPacketData` do not exist (both are 1.18 renames);
  the column arrives in one `ClientboundLevelChunkPacket` with public
  `getReadBuffer()` (FriendlyByteBuf), `getHeightmaps()`,
  `getBlockEntitiesTags()` (a plain `List<CompoundTag>`, like 1.15) and
  `getBiomes()`. The 1.18 `LevelChunkPacketDataAccessor` is therefore dropped:
  no accessor is needed and the tsrg has no chunk-packet field entries.
- **Block-entity packets carry an int, not a registry object.**
  `ClientboundBlockEntityDataPacket.getType()` returns `int` (the 1.18
  `BlockEntityType` payload arrives later); the capture records the int like
  1.15 does and relies on the update tag's own `id` string.
- **Section window** is the fixed 16 sections Y 0..15 (datapack height
  extension is 1.18), and `LevelHeightAccessor.getMinSection()` /
  `getSectionsCount()` already exist — `ExportPipeline` uses them like 1.18.
- **Chunk NBT** is still the `{DataVersion, Level:{...}}` legacy root
  (`Level` wrapper flattened only in 1.18) with `Level.Biomes` int[1024]
  per-4×4×4-cell ids (unchanged since 1.15; the per-save dynamic registry only
  arrives in 1.18, so ids are builtin-registry order) and non-straddling
  `BlockStates` (v >= 2529) — the canonical layout already matches, so the
  import composer passes section data through verbatim (no straddling re-pack,
  unlike 1.14/1.15) and vanilla's singleton paletted container writes no data
  stream. `DataVersion` = 2730.
- **Entities live outside the chunk** (the 1.17 change): chunk NBT has no
  `Level.Entities` and the import writes the same `{DataVersion, Position,
  Entities}` entities-region entries as 1.18.
- **RegionFile ctors**: `(File, File, boolean)` and
  `(Path, Path, RegionFileVersion, boolean)`; the 1.18
  `(Path, Path, boolean)` form does not exist yet.
- **Forge APIs**: the whole network stack lives in
  `net.minecraftforge.fmllegacy.network` (`NetworkEvent`, `NetworkRegistry`,
  `simple.SimpleChannel`, `NetworkDirection`, `PacketDistributor` — the
  `net.minecraftforge.network` package is a 1.18 rename). Screen events are
  still `GuiScreenEvent.InitGuiEvent` (`getGui()`, `getWidgetList()`,
  `addWidget`/`removeWidget`); `ScreenEvent.InitScreenEvent` is 1.18.
  **No `RegisterClientCommandsEvent`** (the client command dispatcher event
  only exists from 1.18 on, verified against the mapped 37.1.1 jar) — the
  client command layer intercepts `ClientChatEvent` like 1.14.4, which works
  because 1.17 chat still routes every line through
  `Screen#sendMessage` -> `ForgeEventFactory#onClientSendMessage` (verified by
  disassembling `Screen.sendMessage`), unlike the 1.19+ chat/command split.
- **No `com.mojang.logging.LogUtils`** yet (1.18): the glue logs through
  `org.apache.logging.log4j.LogManager`. `net.minecraft.resources.RegistryOps`
  is `RegistryReadOps` in 1.17.
- **No `WorldStem`** (1.18): world creation is `WorldPreset` (client-side,
  `NORMAL` public, `FLAT` private in 1.17) + `PrimaryLevelData` +
  `LevelStorageAccess#saveDataTag` + `Minecraft#loadLevel`;
  `LevelStorageAccess` has no `close()` and no `getDimensionPath()`, and the
  dimension folder comes from
  `DimensionType.getStorageFolder(ResourceKey, File)`. There is no void preset
  (it arrives in 1.18), so `THE_VOID` falls back to an empty-layer superflat
  with the void biome (same documented fallback as 1.14/1.15).
- **Fabric API 0.46.x** keeps the event/network surfaces the 1.18 glue uses
  (client commands v1, networking v1, screen v1) — the fabric module only
  needed the packet-shape and logging drift above; Loom 1.10.5 remaps the mod
  to intermediary exactly like every other band.

### 17.2 Environment note for future bring-ups

BMCLAPI intermittently serves its anti-bot HTML page (200 + `<script>`) to
Java HTTP clients for Forge-maven paths, which ForgeGradle then caches as a
corrupt archive ("zip END header not found"); the page itself is saved as the
artifact. Reseeding the cache file with the sha1-verified real zip fixes a
single run but FG re-downloads the alias artifacts on the next run. The stable
fix is `-PchinaMirrors=false` for 1.17.1 builds (the real Forge maven and
piston are reachable here), recorded in `qa/T32/srg-notes.txt`.

### 17.3 Verification status

`:forge-1.17.1:build` green (30 tests; jar + reobf + refmap with all 11 SRG
targets crosswalk-verified — `qa/T32/forge-build.log`, `qa/T32/srg-notes.txt`),
`:fabric-1.17.1:build` green (remap to intermediary verified from the built
jar — `qa/T32/fabric-build.log`). Glue + bundled core ship as major-60 /
major-52 bytecode (verified from the built jars). The plan's QA failure path
(a record / pattern-matching `instanceof` rejected under a Java 8/11 release
target, compiled fine at `--release 16`) is captured in `qa/T32/java16.txt`.
Live in-game regression is deferred to the T37/T17 harness (same constraint as
the other legacy bands); see `qa/T32/DEFERRED-STATUS.md` — no live PASS is
claimed anywhere.
