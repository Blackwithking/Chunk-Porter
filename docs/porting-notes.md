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
