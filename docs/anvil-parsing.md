# 1.20.1 chunk-packet → canonical chunk parsing

This document describes the parser implemented in `core` under
`com.chunkporter.core.anvil` (T7). It turns the bytes the capture layer recorded from
`ClientboundLevelChunkWithLightPacket` — plus the ordered delta log — into the
canonical 1.18-style chunk `Data` compound defined by `docs/cport-format.md` §7.

The parser is pure Java 8, has no Minecraft dependency, and resolves every numeric id
through the `RegistrySnapshot` stored with the baseline. No live registry is ever
consulted.

## 1. Packet payload

`ChunkBaseline.rawSectionBytes` is the exact `byte[]` held by
`ClientboundLevelChunkPacketData` (`buffer`, captured by
`LevelChunkPacketDataAccessor`). It is the concatenation of
`LevelChunkSection.write` for every section of the column:

```
section:
  short    nonEmptyBlockCount     0 .. 4096, big-endian
  container block_states          4096 cells
  container biomes                 64 cells (4x4x4)
```

The section **count** comes from the dimension height, not from the payload length:
the overworld is 24 sections with `Y = -4 .. 19`. `CanonicalChunkParser` exposes the
defaults (`-4`, `24`) and an overload taking `(minSectionY, sectionCount)` for other
dimension heights.

### 1.1 Paletted container wire form

Verified against real 1.20.1 capture dumps (see §5):

```
byte    bitsPerEntry
if bitsPerEntry == 0:             // single-valued palette
  VarInt  singleRegistryId        // no palette-length prefix
  VarInt  dataArrayLength         // always 0
else if bitsPerEntry <= indirect maximum:
  VarInt  paletteLength           // >= 1
  VarInt  paletteId[paletteLength]
  VarInt  longCount
  long    data[longCount]         // big-endian
else:                             // direct palette (blocks 15, biomes 6 in vanilla)
  VarInt  longCount
  long    data[longCount]         // each entry is a registry id, no palette
```

Indirect maxima are 8 bits for block states and 3 bits for biomes; a width above the
maximum is decoded as a direct palette. The data packing is
LSB-first within each long, and **no entry spans a long boundary** (the 1.16+ rule):
`entriesPerLong = 64 / bitsPerEntry`, `longCount = ceil(cells / entriesPerLong)`.

The `dataArrayLength` VarInt is present even when `bitsPerEntry == 0`; omitting it
shifts every following section. This is the one place where the prose description of
the format is easy to get wrong, and it is pinned by a unit test.

A direct container (blocks with more than 256 states in one section, or biomes with
more than 8) has no palette on the wire. The codec decodes the raw registry ids and
re-derives a palette in first-encounter order, so canonical form (which is always
palette based) can represent it.

### 1.2 Trailing zero padding

Vanilla allocates the chunk-packet buffer with `calculateChunkSize`, whose
`getSerializedSize()` over-estimates a single-valued **block** palette by one byte
(the zero data-array-length is counted as `VarInt.getByteSize(4096)` = 2 instead of
the 1 byte actually written). The real section bytes therefore end before the buffer
and the tail is zero padding — 23 bytes for the superflat golden captures, one per
empty section below Y=0.

`ChunkSectionCodec.readAll` parses exactly the requested section count and tolerates
trailing **all-zero** bytes; any non-zero trailing byte is a `CportFormatException`.
This keeps the "never return a partial chunk" rule while accepting real packets.

## 2. Canonical output

`CanonicalChunkParser.toCanonical(CapturedChunk)` returns the `Data` compound:

- `sections`: one compound per section, in index order, `Y = minSectionY + index`:
  - `block_states.palette`: `{ Name, Properties? }` resolved through the snapshot,
  - `block_states.data`: omitted for a single-entry palette, otherwise the packed
    indices (`bits = max(4, ceil(log2(paletteSize)))`),
  - `biomes.palette`: namespaced biome id strings,
  - `biomes.data`: omitted for a single-entry palette, otherwise the packed indices
    (`bits = max(1, ceil(log2(paletteSize)))`, the vanilla biome rule),
  - no `blockCount`, no `SkyLight` / `BlockLight`.
- `block_entities`: the baseline's 1.18-style compounds (absolute `x`/`y`/`z`, `id`)
  after applying block-entity deltas.
- `Entities`: an empty list — entity snapshots are recorded separately (T8) and are
  merged by the exporter, not by the packet parser.
- `Heightmaps`: the baseline heightmaps passed through unchanged.
- `Status`: always `minecraft:full`.
- `DataVersion`: always `3465` (the 1.20.1 data version); the raw section bytes do not
  carry a data version, and the canonical field is retained for region readers.

## 3. Re-pack strategy

Pass-through is preferred. A container keeps the original palette order and the
original packed longs whenever nothing changed and the wire bit width already equals
the canonical width implied by the palette size. Re-packing happens only when:

- a delta added a palette entry (the palette grows at the end, keeping wire order),
- the palette crossed a bit-width boundary (e.g. 16 → 17 entries, 4 → 5 bits),
- the wire used a direct palette.

Re-packing uses the canonical bit width and the same LSB-first/no-spanning packing, so
readers that infer the width from `palette.size()` read exactly what was written.
A section palette is capped at 256 entries for block states (the canonical format has
no direct-palette representation) and at 64 for biomes.

## 4. Delta replay

Deltas are applied in strictly increasing `sequence` order (a violation is rejected):

- `block_update` (`{X,Y,Z,StateId}`) and `section_blocks_update`
  (`{Updates:[{X,Y,Z,StateId}]}`): the state id is resolved through the snapshot; the
  cell is `((y&15)<<8)|((z&15)<<4)|(x&15)` in section `(y>>4)`. A state not yet in the
  section palette is appended and the container is marked dirty. Updates must belong
  to the captured chunk and to a captured section, otherwise the delta is rejected.
- `block_entity_data` (`{X,Y,Z,Type,Data}`): merges `Data` into the matching block
  entity (same absolute coordinates), keeps an existing `id`, falls back to `Type`
  when neither the existing entity nor `Data` has one, and rewrites `x`/`y`/`z`.
  A payload for an entity not in the baseline is appended.
- `chunk_biomes` (`{X,Z,RawBiomes}`): `RawBiomes` is decoded as `sectionCount`
  concatenated biome containers and replaces each section's biome container. The
  payload's chunk coordinates must match the captured chunk, and no trailing bytes are
  allowed.

## 5. Verification and known gap

`GoldenCaptureParseTest` parses three real debug dumps copied from
`<gameDir>/chunkporter/debug` into `core/src/test/resources/golden/`:

| Dump | What it covers |
|---|---|
| `delta-1_0.nbt.gz` | `chunk_biomes` ×2, `section_blocks_update` ×2, `block_entity_data` ×2 |
| `block-entity-0_0.nbt.gz` | baseline block entity (sign), 4-entry block palette |
| `plain--4_-1.nbt.gz` | no deltas, no block entities |

The debug document stores only the snapshot hash and sizes, not the mapping itself
(`docs/porting-notes.md` §5), so the tests synthesize a dense snapshot of the recorded
size (`minecraft:state_<id>`, `minecraft:biome_<id>`, with a property on state 1).
That exercises id resolution, palette size and packing against real wire ranges
(24135 block states, 64 biomes) without a live registry. `SyntheticChunkParseTest`
covers the pieces the dumps do not contain — notably plain `block_update`, palette
growth across a bit-width change, block-entity merge rules and a one-section column.

**Known gap:** this is a structural/self-consistency verification. The strongest
semantic check — parse the same chunk, write it to an Anvil region, and compare the
source world with the imported world block by block — is deferred to T13/T17, where
`tools/nbtdiff` diffs source vs imported worlds. Until then, chunk semantics are
proven only against the wire layout above and the capture model's own invariants.

## 6. Pre-1.18 capture wire (1.14.4 - 1.17.1)

`LegacyWireChunkCodec` decodes the masked chunk-packet format of the versions before
1.18 moved biomes into per-section containers. The capture layer of those modules
stores `rawSectionBytes` as:

```
4-byte big-endian availableSections mask
section body (only for mask-set bits, ascending Y)
optional biome ids, big-endian ints: 256 per-column (1.14.4) or 1024 per-cell (1.15.2, 1.16.5, 1.17.1)
```

- Sections carry **one** block-state container: `short nonEmptyBlockCount` + paletted
  block container. 1.14/1.15 pack palette indices as one contiguous bit stream (an
  index may straddle a long; `PalettedContainerCodec.unpackStraddling`), and
  1.16.5/1.17.1 pack each cell inside one long (`SectionFormat.VARINT_1_16`, the same
  form as §1.1). None of them has the `bits == 0` single-value encoding; widths
  `<= 4` are the 4-bit linear palette, `> 8` the global palette.
- Mask-unset sections are air (`LegacyWireChunkCodec` fills them with the snapshot's
  `minecraft:air` block state).
- Biomes: 1.14.4 samples the middle of each 4x4 area from the 256 per-column ids
  (`z * 16 + x`); the 1024-entry form maps
  `sectionY * 64 + localY * 16 + localZ * 4 + localX`.
- 1.14.4 / 1.16.5 captures ignore partial (`!isFullChunk`) chunk-data packets;
  1.17.1 converts the `BitSet` mask over the 16 section bits.
- Wire facts verified by `javap` against the mapped jars: `qa/F6/NOTES.md`
  (1.14.4 / 1.15.2) and `qa/F7/NOTES.md` (1.16.5 / 1.17.1). Unit coverage:
  `LegacyWireChunkCodecTest`.
- Delta replay on top of a legacy baseline uses the same `DeltaReplayer`; the
  capture delta kinds of this era (`BLOCK_UPDATE`, `SECTION_BLOCKS_UPDATE`,
  `BLOCK_ENTITY_DATA`) never carry a wire container.

