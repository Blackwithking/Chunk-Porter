# The 1.12.2 era — numeric block IDs and pre-flattening items

This note documents the T33 adapter — the pure-Java-8 package
`com.chunkporter.core.legacyid` (`LegacyNumericCodec`, `LegacyItemCodec`) — which
lifts Anvil chunk NBT from Minecraft **1.12.2** into the canonical 1.18-style
chunk `Data` compound (`docs/cport-format.md` §7) and rebuilds 1.12.2 chunks from
canonical form. Build-chain isolation is described in `docs/porting-notes.md`
§"1.12.2 standalone build".

## 1. Data versions and layout

1.12.0 = DataVersion **1139**, 1.12.1 = 1241, 1.12.2 = **1343**. The codec accepts
`1139 ≤ v ≤ 1343` and rejects anything else (1.13 flattened the ids; 1.11 and
earlier belong to T35's era).

An era chunk root is `{ DataVersion: int, Level: compound }` where `Level`
contains:

| Field | Type | Handling |
|---|---|---|
| `Sections` | list of compounds | converted (§2); canonical `sections` |
| `Biomes` | byte[256], per column (`z*16+x`) | **retained verbatim** in the canonical root as `Biomes`; the canonical per-section 4×4×4 containers are derived by middle-of-4×4 sampling (§4) |
| `TileEntities` | list | → canonical `block_entities`; legacy items inside are converted (§5) |
| `Entities` | list | → canonical `Entities`; items converted the same way |
| `Heightmaps` | compound of int[256] maps | retained verbatim |
| `TileTicks` | list | → canonical `block_ticks` |
| `Structures` | `{Starts, References}` | `Starts` → `starts` |
| `TerrainPopulated`, `HasStructures`, `LightPopulated`, `xPos`, `zPos`, `LastUpdate`, `InhabitedTime`, ... | scalars | retained verbatim (unknown-to-1.18 extras travel with the chunk) |
| (no `Status` field exists in 1.12) | — | canonical `Status` is set to `minecraft:full`; export only takes fully-generated chunks |
| section `BlockLight` / `SkyLight` | byte arrays | stripped (lighting recomputed by the target) |

## 2. Sections: `Blocks` + `Data` + `Add`

Each legacy section is `{ Y: byte, Blocks: byte[4096], Data: byte[2048] (nibble),
Add: byte[2048] (nibble, optional), BlockLight, SkyLight }`.

- Effective block id of cell `i` = `(Blocks[i] & 0xFF) | (AddNibble(i) << 8)`.
  **The `Add` array is mandatory to support**: modded block ids routinely exceed
  255, and any section containing them carries `Add`. Sections with only vanilla
  ids (all Add nibbles 0) usually omit the array entirely.
- Cell metadata is the 4-bit nibble in `Data` (low nibble = even cell, high nibble
  = odd cell within each byte).
- Id 0 is emitted as `minecraft:air` without consulting the resolver.
- All other cells are resolved against the supplied **registry snapshot**
  (§3), building a canonical palette in first-encounter order and packing
  `data` with the canonical non-straddling layout (`bits = max(4,
  ceil(log2(paletteSize)))`).
- Unlike the 1.14–1.17 codec (T28), **absent sections are allowed**: capture
  documents may store only non-empty sections, so a missing `Y` is converted as an
  all-air section instead of being rejected.

On import (`fromCanonical`) the adapter rebuilds `Blocks`/`Data` plus an `Add`
array **only when at least one id exceeds 255**, matching vanilla's practice of
omitting all-zero `Add` arrays; an entirely-air section is omitted exactly as
vanilla omits it. Because the canonical import path re-encodes through the
*target instance's* registry, the rebuilt arrays may differ from the source's if
the target modpack assigned different ids — this is correct behaviour (see §3).

## 3. Numeric-id conversion strategy

Core alone never resolves numeric ids: under Forge the id↔name assignment is
instance-specific (FML shifts registry positions between modpacks). The loader
glue (`legacy-1.12.2/src/main/java/com/chunkporter/legacy12/
RegistrySnapshotAdapter.java`) builds both directions from the live instanced
registries:

- **Export (`StateResolver`)**: numeric `id + Data metadata` → canonical
  `{Name, Properties}` by expanding every `IBlockState` of every registered
  `Block` (`BlockStateContainer.getValidStates()` mapped through
  `Block.getMetaFromState`). This is the **full state expansion**, not a bare
  id→name map: facing, variants and subtypes survive as `Properties`.
- **Import (`StateEncoder`)**: canonical `{Name, Properties}` → numeric `id +
  metadata` of the **target instance** (its own block registry, plus
  `getMetaFromState` inversion). The source's numeric ids are never reused.
- **Missing ids**: every unresolvable state/item during a conversion is collected
  and reported as one `CportFormatException` naming all missing ids; a corrupt
  or partial chunk is never produced (`qa/T33/missing-id.txt`).

## 4. Biomes

1.12 stores `Level.Biomes` as a byte[256] per-column array. The canonical
per-section 4×4×4 container is derived by sampling the **middle** of each 4×4
area (the same rule as Mojang's own 1.15 data fixer, see
`docs/era-1.14-1.17.md` §4). Because that mapping is many-to-one (rain can split
biomes inside one 4×4 area), a pure per-section round trip would be lossy; to
keep the **same-era** round trip exact the canonical compound additionally
retains the original byte[256] verbatim as a root-level `Biomes` field, and
`fromCanonical` restores from it when present. Cross-era targets simply ignore
that extra key (canonical readers tolerate unknown named fields). A cross-era
import without the verbatim array needs a `BiomeIdEncoder`; it reconstructs the
per-column array by expanding each sampled cell across its 4×4 area and reports
missing biome names explicitly.

## 5. Items: reversible versioned legacy representation

1.12 item NBT is `{ id (TAG_Short numeric, or string late in the era), Damage
(TAG_Short — durability *or* subtype semantics, per item), Count (TAG_Byte), tag,
Slot, ... }`. Damage is item-specific and cannot be re-derived, so the plan
forbids flattening items to a modern representation. Instead, `LegacyItemCodec`
converts any compound with an `id` (short/string) + `Damage` (short) into a
**versioned legacy compound**:

```
{ cport_legacy_item: Int = 1,       // representation version marker
  raw_id: <original id tag>,        // TAG_Short or TAG_String, verbatim
  id: "minecraft:diamond_pickaxe",  // resolved registry name (authoritative
                                    // for re-encoding on the target side)
  Damage, Count, Slot, tag, ...     // all other fields preserved verbatim }
```

Recognition recurses through block-entity and entity NBT, so nested items
(`tag.Items` in shulker-style containers, villager trades, mob armor) convert
too. The discriminator (id + short Damage) mirrors vanilla's own item shape;
block entities also carry `id` but never a short `Damage`, so they are never
mis-converted.

On import the numeric `id` is **re-encoded against the target registry**
(`ItemIdEncoder`); unknown names are batched into the same missing-ids error.
`Damage`, `Count`, `Slot`, `tag` and every other field round-trip verbatim.

## 6. Packet hook (recording layer)

The 1.12.2 chunk baseline packet is `net.minecraft.network.play.server.
SPacketChunkData`. Unlike 1.14+, it has no separate block-entity list; tile
entities arrive via `SPacketUpdateTileEntity` (or are read from disk on the
server side). 1.12.2 Forge has no Mixin integration and no dedicated packet
events, so capture requires a coremod/ASM transformer (or Sponge Mixin bootstrapped
via a coremod). The capture glue and the import writer are **T34** deliverables;
T33 ships the conversion engine, the registry adapters and the standalone build
chain (`qa/T33/DEFERRED-STATUS.md`).

## 7. Verification

`LegacyNumericCodecTest` (JUnit 5, runs under JDK 17 against `--release 8`
bytecode) covers a full synthetic 1.12.2 → canonical → 1.12.2 round trip with an
`Add`-carrying modded section (ids 307, 271, 4095), chest orientation (`facing`),
stone/log subtypes, furnace metadata, a chest carrying a damaged tool (durability
Damage), a mod item with subtype Damage and a string-id item; item conversion
shape; missing-state/missing-item export and import errors; DataVersion guards;
canonical binary round trip; and all-air section omission. The golden binary
fixture `core/src/test/resources/golden/legacy-1.12.2.nbt` and the
`qa/T33/roundtrip-PASS` / `qa/T33/missing-id.txt` evidence are produced by
`qa/T33/LegacyFixtureTool12.java`, **compiled and run under the JDK 8 toolchain**
(`.toolchain-t28/jdk8u514-b01`) to prove the core bytecode runs on Java 8.

## 8. Import side and programmatic world creation (T34)

T34 adds the write-back half: canonical → 1.12.2 region files, the programmatic
new-world flow, and the capture layer that feeds the export path.

### 8.1 Region write-back

The Anvil region file layout (8 KiB header, sector-addressed payloads,
compression ids 1/2/3, the optional 0x80 external flag) is identical from 1.2 to
current, so the shared core `AnvilRegionWriter`
(`com.chunkporter.core.anvil`) is used unchanged: converted chunk roots are
zlib-compressed, written under the empty root name vanilla expects, merged into
existing region files byte-for-byte for untouched slots, and moved into place
atomically (`.mca.cporttmp` → rename). 1.12 region files never use the external
flag (no 1 MB+ chunks), but the writer still re-inlines `.mcc` payloads correctly
when importing into a region file that happens to carry one.

The chunk roots themselves are built by `LegacyNumericCodec.fromCanonical` (T33):
the old `Level` layout, `Blocks`/`Data` plus `Add` only when some id exceeds 255,
all-air sections omitted, `Biomes` restored from the canonical root's verbatim
copy, tile entities and entities re-encoded against the **target instance's**
FML registries (numeric ids re-derived locally — the source's ids are never
reused, §3). Every unresolvable state/item/biome is collected across all chunks
into one `CportFormatException` (`LegacyImportPipeline.convertAll`) **before**
a single region byte is written; a corrupt or partial chunk is impossible.

### 8.2 Programmatic new world — internal API path differences

The 1.20.1 flow builds a world through `CreateWorldScreen`/`WorldStem`/
`PrimaryLevelData` and lets vanilla write `level.dat`. 1.12.2 has **no public
creation API** either, but its construction path is simpler and fully
file-driven, which the flow exploits:

- 1.20.1: `WorldStem.load` → `LevelStorageSource.createAccess` →
  `PrimaryLevelData` (Tag) → `WorldServer` construction with dimension options;
  the game serializes `level.dat` itself.
- 1.12.2: the save loader (`AnvilSaveHandler` + `WorldInfo`) reconstructs the
  world purely from `{Data: {...}}` NBT fields in `level.dat`:
  `version=19133` (Anvil), `DataVersion=1343`, `LevelName`, `RandomSeed`,
  `generatorName=default`, `GameType`, spawn `SpawnX/Y/Z`, `GameRules`,
  `LastPlayed`. Writing a save directory that carries exactly this file plus an
  (initially empty) `region/` folder makes the world selectable and loadable on
  next start — the game generates terrain lazily for chunks the import did not
  write.

The glue is `LegacyWorldCreator` (loader module): shared `WorldNaming` rules,
`Data.ChunkPorterSource` source mark (vanilla ignores unknown tags),
`LegacyLevelDat.create` → `validate` → `write` → **read-back validate** so a
corrupt level.dat surfaces at import time, not at game startup. The deliberate
failure capture (`qa/T34/level-dat.txt`) records the rejection contract:
wrong `version` (19132 pre-Anvil), emptied `LevelName`, or a `DataVersion`
outside the 1.12 band is refused by the writer's validator — the same fields the
1.12 save loader itself requires.

### 8.3 Capture layer (export feeding)

1.12.2 Forge has no Mixin support and no chunk-packet events, so capture is a
coremod: `ChunkPorterLoadingPlugin` (`FMLCorePlugin` manifest attribute)
registers `ChunkCaptureTransformer`, an ASM `IClassTransformer` injecting a
`CaptureHook.onChunkData`/`onUpdateTileEntity` call at the head of
`NetHandlerPlayClient.handleChunkData` (`func_147263_a`) and
`handleUpdateTileEntity` (`func_147273_a`). The injected call passes the packet
as `Object` and references only the hook class, so the same bytecode works in the
MCP dev runtime and the SRG production runtime. `CaptureHook` copies the packet
buffer, converts tile entities through `NbtBridge` (re-serialization through the
standard compressed NBT stream — no per-type accessors needed), and parses the
section data with `LegacyWireCodec` into the same legacy root shape the Anvil
adapter consumes; `LegacyCaptureReplay` merges baselines, partial deltas (section
bitmask) and tile-entity updates in sequence order. Export replays the store,
converts through `LegacyNumericCodec.toCanonical` and writes the `.cport`
container (`LegacyExportManager`).
