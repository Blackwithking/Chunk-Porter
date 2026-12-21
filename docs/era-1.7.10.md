# The 1.7.10 era — pre-IBlockState numeric ids (Forge 1.2)

This note documents the T35 adapter — the pure-Java-8 package
`com.chunkporter.core.legacyid` (`Legacy7SectionCodec`) — which lifts Anvil chunk
NBT from Minecraft **1.7.10** into the canonical 1.18-style chunk `Data` compound
(`docs/cport-format.md` §7) and rebuilds 1.7.10 chunks from canonical form. It
reuses the T33 conversion engine (`LegacyNumericCodec`, `LegacyItemCodec`,
`biomeSection`, `buildLegacySection`) where the layouts are identical, but the
root shape, the metadata contract and the build chain are 1.7.10-specific. The
import side, the world-creation flow and the capture layer are **T36**
deliverables.

**Verification method.** Every layout fact below marked *(jar)* was verified
against the **real vanilla 1.7.10 client jar** (SHA-1
`e80d9b3bf5085002218d4be59e668bac718abbc6`, fetched from the official
`launcher.mojang.com` object store) by reading the string constants of the
deobfuscation-relevant classes: `aqk` = `AnvilChunkLoader`, `aqf` = `Chunk`,
`aor` = `TileEntity`, `ays` = `WorldInfo`, `aym`/`ayn` = the Anvil save handler.
Nothing in this document was written from memory; facts that could not be
re-verified on this machine are marked *(plan)* and are re-checked at T36
integration time.

## 1. Root and `Level` layout

1.7.10 is **pre-DataVersion**: chunk roots carry no `DataVersion` tag at all, and
`WorldInfo` writes no `DataVersion` either *(jar: no `DataVersion` constant exists
anywhere in the client jar)*. Chunk identity is the root shape
`{ Level: compound }` with a `Level.HeightMap` byte array — the 1.12.2 shape
(`{ DataVersion, Level }`) and the 1.7.10 shape are told apart by exactly that.

`Level` field set *(jar: union of the constants in `AnvilChunkLoader` and
`Chunk`)*:

| Field | Type | Handling |
|---|---|---|
| `Sections` | list of compounds | converted (§2); canonical `sections` |
| `Biomes` | byte[256], per column (`z*16+x`) | **retained verbatim** as a root-level `Biomes` in the canonical compound; the canonical per-section 4×4×4 containers are derived by middle-of-4×4 sampling (§5) — same strategy as 1.12.2 |
| `HeightMap` | byte[256], per column | **retained verbatim** as a root-level `HeightMap` in the canonical compound (§6); 1.7.10 has no `Heightmaps` long-array compound — that spelling does not exist in the jar |
| `TileEntities` | list | → canonical `block_entities`; short ids kept verbatim (§4), legacy items inside converted |
| `Entities` | list | → canonical `Entities`; items converted the same way; `Riding` chains travel verbatim *(jar: `Riding` constant in `AnvilChunkLoader`)* |
| `TileTicks` | list | → canonical `block_ticks` — **plural `TileTicks` already in 1.7.10** *(jar)*, unlike the singular name some older eras use |
| `xPos`, `zPos` | int | retained verbatim (root of canonical) |
| `LastUpdate` | long | retained verbatim |
| `TerrainPopulated` | byte | retained verbatim |
| `LightPopulated` | byte | retained verbatim |
| `InhabitedTime` | long | retained verbatim |
| (no `Status`) | — | canonical `Status` is set to `minecraft:full` |
| (no `Structures`, no `HasStructures`) | — | 1.7.10 chunk NBT carries **no** structure compound; structure start data lives in world-level storage, outside the chunk *(jar: neither constant exists)* |
| section `BlockLight` / `SkyLight` | byte arrays | stripped (lighting recomputed by the target) |

A root carrying a `DataVersion` tag is **rejected** by this codec — it belongs to
T33's codec (1.12.2), which requires the tag; the two eras can never be confused.

## 2. Sections: identical geometry to 1.12.2

Each section is `{ Y: byte, Blocks: byte[4096], Data: byte[2048] (nibble),
Add: byte[2048] (nibble, optional), BlockLight, SkyLight }` *(jar: `Blocks`,
`Data`, `Add`, `Y` constants in `AnvilChunkLoader`)* — byte-for-byte the same
layout the T33 codec consumes:

- effective block id of cell `i` = `(Blocks[i] & 0xFF) | (AddNibble(i) << 8)`;
  modded ids above 255 ride the `Add` nibble array, which is present only in
  sections that need it;
- cell metadata is the 4-bit `Data` nibble (low nibble = even cell);
- id 0 is `minecraft:air` and never consults a resolver;
- absent sections convert as all-air (capture documents may omit them).

The nibble packing and the `Add`-omission rule are **shared code**: the codec
reuses `LegacyNumericCodec.buildLegacySection` (public since T33) on the import
side and `PalettedContainerCodec.pack/unpack` for the palette data array. Only
the palette-entry semantics differ (§3), so `toCanonicalSection` /
`fromCanonicalSection` are implemented in `Legacy7SectionCodec` rather than
reused from `LegacyNumericCodec`.

## 3. Metadata: no `IBlockState` — the `cport_legacy_meta` contract

1.7.10 has **no `IBlockState` system** *(era fact)*: blocks are registered
plain `Block` objects, and everything a modern canonical `Properties` compound
would express lives in the 4-bit metadata, whose meaning is per-Block code
(`damageDropped`, `getSubBlocks`, placement logic) rather than a queryable state
container. A full-state expansion like T33's is therefore impossible from the
core side; the plan (T35) mandates a **versioned legacy metadata field** so
unexpanded metadata is preserved verbatim instead of dropped:

- The era `StateResolver` (loader glue, built from the live 1.7.10 `GameData`
  registry snapshot) returns the canonical palette entry
  `{Name, Properties?}`. When the glue **can** expand a metadata meaning into
  properties it does so (e.g. log axis, slab type); when it **cannot**, it adds
  a marker field to the same compound:

  ```
  cport_legacy_meta: TAG_Int   // the raw 0..15 metadata value, unreduced
  ```

- The codec dedupes palette entries by `(Name, Properties, cport_legacy_meta)` —
  two metadata values of the same block are **two distinct palette entries**
  whenever the marker is present, so a round trip can restore the exact metadata
  even with no property expansion at all.
- On import the era `StateEncoder` receives the whole palette entry:
  `encode(String name, NbtCompound properties, int legacyMeta)` — an encoder that
  knows the target's id↔meta table re-encodes by name/properties; an encoder
  without that knowledge returns `{id, legacyMeta}` directly. The raw metadata
  never has to be re-derived.
- Canonical readers that do not know the marker treat it like any unknown
  palette field and ignore it; nothing is silently merged.

`LegacyItemCodec` handles items unchanged: 1.7.10 item NBT is numeric
`id` (TAG_Short) + `Damage` (TAG_Short) + `Count` + `tag` *(jar-era layout; the
string-id item form appears only in later pre-flattening versions and never in
1.7.10 vanilla output)* — the codec's short-`id` path is the one this era uses.

## 4. Tile entities: un-namespaced short ids

`TileEntity` ids in 1.7.10 NBT are **short un-namespaced strings** *(jar: static
registry in `TileEntity`)*: `Chest`, `Trap` (dispenser), `Furnace`, `Sign`,
`MobSpawner`, `Music` (note block), `Piston`, `RecordPlayer` (jukebox), `Control`
(command block), `DLDetector` (daylight sensor), `Comparator`, `Hopper`,
`Dropper`, `Cauldron`, `EnchantTable`, `EnderChest`, `FlowerPot`, `Beacon`,
`Skull`, `Airportal`. Modded tile entities register their own short ids through
FML.

Mapping strategy: the canonical `block_entities` entries keep the **original
short id verbatim** (the whole point of an era-preserving canonical form — no
lossy rename at the core layer). The loader glue owns the era table
`short id → minecraft:<canonical-name>` for vanilla ids (e.g. `Chest` →
`minecraft:chest`, `Trap` → `minecraft:dispenser`) and applies it on the import
side (T36), where unknown/modded short ids are batched into the missing-ids
error like any other unresolvable name. Nothing is silently renamed or dropped.

## 5. Biomes

Identical to 1.12.2: `Level.Biomes` is a byte[256] per-column array indexed
`z * 16 + x`, retained verbatim in the canonical root, with the canonical
per-section containers derived by middle-of-4×4 sampling
(`LegacyNumericCodec.biomeSection`, reused unchanged). Forge 1.7.10 extends the
biome id space to 0..255 so modded biomes fit the byte array; the codec passes
raw ids to the caller's `BiomeNameResolver` and reports unknown ids as
`CportFormatException` — the same contract as T33.

## 6. HeightMap

`Level.HeightMap` is a byte[256] per-column array — 1.7.10's own height map, not
the modern `Heightmaps` compound. The canonical root retains it **verbatim**
under the key `HeightMap`, so the same-era round trip is exact.

On import, a canonical chunk without the verbatim array (cross-era case) gets a
rebuilt array: topmost non-air cell per column, `0` for an empty column. This is
an **approximation**: 1.7.10's height map tracks sky-light opacity, and core
cannot know which block ids are opaque; the rebuilt value may differ from the
source until the game re-lightens the chunk. Same-era imports always have the
verbatim array (the export side guarantees it), so the approximation only ever
affects cross-era imports, and it is never silently *absent* — a rebuilt array is
always written.

## 7. Capture layer (recorded here, implemented in T36)

*(plan)* The 1.7.10 chunk baseline packet is
`net.minecraft.network.play.server.S21PacketChunkData`; tile entities arrive via
the update-tile-entity packet, not the chunk packet. The chunk payload carries
**no heightmap** — the client/generator recomputes it — and carries the `Add`
(extended-id) nibble arrays on the wire through the extended-ids bitmask. Like
1.12.2, 1.7.10 Forge has no Mixin support: capture is a coremod/ASM transformer.
The wire parser for this layout is a T36 deliverable; T35 fixes only the chunk
NBT contract it will feed.

## 8. Build chain: ForgeGradle 1.2, Gradle 2.x-era, JDK 8

The 1.7.10 toolchain is even older than 1.12.2's (ForgeGradle **1.2**, target
Forge `1.7.10-10.13.4.1614`, *(plan)* MCP mappings era `snapshot_20141002`):
isolated standalone build under `legacy-1.7.10/` exactly like
`legacy-1.12.2/` — its own Gradle wrapper (Tencent mirror), its own settings,
`core` injected as a pre-built Java-8 jar file dependency, artifact copied into
`releases/` (see `docs/porting-notes.md` §"1.12.2 standalone build" for the
isolation rationale; T35 reuses it verbatim).

- **JDK 8** at `C:/Tools/jdk8/jdk8u514-b01` (installed in T28, reused by T33) is
  the build JVM. **JDK 7 is not installed on this machine**; 1.7.10 mods are
  conventionally compiled with Java 7 sources, but the mod's own code is plain
  Java 8 (`core` is `--release 8` bytecode) and the 1.7.10 runtime runs fine on
  Java 8, so JDK 7 is not required for *this* glue — the constraint is
  documented honestly here rather than installed around.
- The historical `mcpbot` mapping server is dead; mapping download is the known
  failure point of any original-toolchain attempt. Whichever resolver the build
  uses (original server, mirror, or the maintained ForgeGradle fork) is recorded
  with exact commands and output in `qa/T35/` — a documented blocker with
  evidence is an acceptable outcome per the task contract, same as T33's
  `DEFERRED-STATUS.md` discipline.
- The glue module mirrors `legacy-1.12.2/`: mod entry + coremod/ASM capture
  wiring + registry adapters (`RegistrySnapshotAdapter` builds the era
  `StateResolver`/`StateEncoder`/item/biome tables from the live `GameData`
  registries; the 1.7.10 shape is Block-level id+metadata without state
  expansion). The T35 build-chain deliverable proves the chain compiles a
  minimal glue module into a jar; the full capture/import flow is T36.

## 9. Error contract

Same discipline as T33/T28: every violation is a `CportFormatException` naming
the offender, the whole chunk is validated before anything is emitted (missing
ids batched into one error), the input compound is never mutated, and no partial
output is ever produced. 1.7.10-specific guards:

- root must carry a `Level` compound and must **not** carry a `DataVersion`;
- `Level.Biomes` and `Level.HeightMap` must be byte arrays of exactly 256 entries
  on export;
- section `Y` in 0..15, no duplicates, `Blocks`/`Data` exact lengths, `Add` (when
  present) exact length;
- unknown biome id / unknown block id+meta / unknown item id → batched into the
  single missing-ids error;
- a canonical chunk handed to `fromCanonical` must not already carry era fields
  (`Level`, `TileEntities`, `HeightMap` at the wrong level, ...) — conflicting
  fields are rejected, never merged.

## 10. Verification

`Legacy7SectionCodecTest` (JUnit 5) covers the full synthetic
1.7.10 → canonical → 1.7.10 round trip (Add-carrying modded section, chest
orientation via expandable metadata, `cport_legacy_meta` preservation for an
unexpandable one, furnace metadata, chest item with Damage, biome round trip,
`HeightMap` verbatim restore, all-air omission, rebuilt `HeightMap` fallback) and
the error contract (DataVersion rejection, missing/duplicate/out-of-range
sections, wrong array lengths, unknown ids, non-mutation on failure). The golden
binary fixture `core/src/test/resources/golden/legacy-1.7.10.nbt` and
`qa/T35/roundtrip-1.7.10.txt` are produced by `qa/T35/LegacyFixtureTool35.java`,
compiled and run under the **JDK 8 toolchain** to prove the core bytecode runs
on Java 8 — the same runtime the 1.7.10 game uses.
