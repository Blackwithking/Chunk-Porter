# The `.cport` Container Format — Format Version 1

This document is the **authoritative specification** of the Chunk Porter interchange
container (`.cport`) and of the **canonical chunk format** it carries. Every adapter in
this project (1.7.10 through 26.x bands) translates to and from exactly this format, so
the field names, validation rules and retention rules below are a **contract**: T7
(packet parser), T13 (region writer) and the legacy adapters (T28/T33/T35) all consume
the names defined here. Nothing in this document may be changed without bumping
`FormatVersion`.

The reference implementation lives in the pure-Java `core` module:

- `com.chunkporter.core.nbt` — the NBT tag model and binary codec
- `com.chunkporter.core.cport` — the container API (`CportReader`, `CportWriter`,
  `CportHeader`, `ChunkEntry`, `CportContainer`, `ModFingerprint`,
  `CportFormatException`)

---

## 1. Container overview

A `.cport` file is a **gzip-compressed, uncompressed-region-free, big-endian binary
NBT** stream with a single root `TAG_Compound` named **`CPort`**:

```
.cport file
  └── GZIP member (RFC 1952, deflate)
        └── Binary NBT (named root)
              └── TAG_Compound "CPort"
```

Rules:

- The whole file is exactly one gzip member. Multi-member gzip files are rejected.
- The gzip header is written with `java.util.zip.GZIPOutputStream` defaults. Java writes
  `MTIME = 0` and fixed XFL/OS bytes, so **the byte output of the writer is
  deterministic**: writing the same container twice inside one JVM produces
  byte-identical files. (The XFL/OS bytes are JDK-build constants; they do not vary
  between two writes on the same JVM.)
- Strings in the NBT layer use **modified UTF-8** (`DataInput.readUTF` /
  `DataOutput.writeUTF` semantics), each prefixed with an unsigned 16-bit byte length.
  This matches vanilla Minecraft NBT. Consequences: a string payload is limited to
  65 535 encoded bytes; supplementary characters (emoji, CJK extensions beyond BMP)
  are stored as two 3-byte surrogate sequences (CESU-8 style), which roundtrips
  correctly through `writeUTF`/`readUTF`.
- The decompressed stream must contain **exactly one** named root compound and nothing
  after it. Trailing bytes after the root compound are a format violation
  ("trailing garbage").

### 1.1 Error contract

All format violations — truncation, non-gzip bytes, bad tag ids, negative lengths,
wrong root name, unknown `FormatVersion`, missing or mistyped header fields — are
reported as a single checked exception, **`com.chunkporter.core.cport.CportFormatException`**
(extends `Exception`). It is checked on purpose: corruption of interchange files is an
*expected operational condition* and callers must handle it, while ordinary filesystem
failures (missing file, permission denied) propagate as `IOException`.

Readers **never return partial data**: if any violation is detected while reading, no
container, header or chunk is handed back. `EOFException` never leaks out of the API
surface — it is always wrapped in a `CportFormatException` with a message naming the
violation.

---

## 2. Root compound: header fields

The root compound `CPort` carries the following fields. The **type** column is the NBT
tag type that is mandatory on the wire; a field with the wrong type is a violation.

| Field            | NBT type      | Required | Meaning |
|------------------|---------------|----------|---------|
| `FormatVersion`  | TAG_Int       | yes      | Container format version. **This revision: `1`.** |
| `SourceMC`      | TAG_String    | yes      | Minecraft version the chunks were exported from (e.g. `"1.20.1"`). Non-empty. |
| `SourceLoader`  | TAG_String    | yes      | Mod loader and version the export ran on (e.g. `"forge-47.3.0"`, `"fabric-0.15.11"`, `"vanilla"`). Non-empty. |
| `ModFingerprint`| TAG_String    | yes      | Lowercase hex SHA-256 fingerprint of the source mod list (see §3). Non-empty. |
| `Dim`            | TAG_String    | yes      | Namespaced dimension id (e.g. `"minecraft:overworld"`). Non-empty. |
| `RangeMode`      | TAG_String    | yes      | `"radius"` or `"rect"` (see §4). |
| `CenterX`        | TAG_Int       | iff `RangeMode = "radius"` | X chunk coordinate of the export center. |
| `CenterZ`        | TAG_Int       | iff `RangeMode = "radius"` | Z chunk coordinate of the export center. |
| `Radius`         | TAG_Int       | iff `RangeMode = "radius"` | Radius in chunks, `>= 0` (`0` = single chunk column). |
| `X1`,`Z1`,`X2`,`Z2` | TAG_Int    | iff `RangeMode = "rect"`  | Rectangle corners in chunk coordinates. Corners are **not** normalized by the format: any ordering is legal on the wire; adapters compute min/max. |
| `CoordMode`      | TAG_String    | yes      | `"original"` or `"origin"` (see §5). |
| `Chunks`         | TAG_List      | yes      | List of `TAG_Compound` chunk entries (see §6). An empty export is a legal, empty list. |

Only the range fields belonging to the active `RangeMode` are written and required;
the other set is absent. Readers require the active set to be present and typed
`TAG_Int`, and reject unknown `RangeMode`/`CoordMode` values.

**Forward compatibility inside a supported version:** readers ignore any *named* fields
they do not recognize inside `CPort` or inside a chunk entry; writers must emit exactly
the fields defined here for `FormatVersion` 1. (Byte-level trailing garbage after the
root compound is *not* ignored — that is a violation, see §1.)

### 2.1 Versioning rule

`FormatVersion` is the **major** compatibility switch of this format. Readers must:

1. reject any `FormatVersion` they do not implement, with a `CportFormatException`
   that names the found version, and
2. never return partial data — an unknown version means the whole file is refused
   before any chunk is handed to the caller.

Writers always emit the highest version the writer implements (currently `1`).

---

## 3. Mod fingerprint

`ModFingerprint` is the lowercase-hex SHA-256 over the UTF-8 bytes of the sorted
`modid@version` lines joined by `"\n"`:

```
fingerprint = lowerHex( SHA-256( UTF-8( join("\n", sort([ "modid@version", ... ])) ) ) )
```

Example: mods `[chunkporter@1.0.0-alpha.1, jei@15.2.0.27]` sort to
`["chunkporter@1.0.0-alpha.1", "jei@15.2.0.27"]`, join to
`"chunkporter@1.0.0-alpha.1\njei@15.2.0.27"`, and hash the UTF-8 bytes of that string.

Rules (implemented by `ModFingerprint.of(List<String>)`):

- Sorting is lexicographic by Unicode code point (`Collections.sort` on `String`),
  making the fingerprint **order-independent** with respect to the input mod list.
- Duplicate entries are preserved (they produce duplicate lines and therefore a
  different fingerprint) — callers deduplicate the mod list before hashing.
- An empty mod list hashes the empty string (`e3b0c442…`), which is a legal
  fingerprint for a mod-less vanilla export.
- The fingerprint is exactly 64 characters of `[0-9a-f]`.
- The fingerprint identifies the *source* environment, not the target: it is recorded
  so imports can warn when the source mod set differs. It is not validated beyond
  "non-empty string" by the reader.

---

## 4. Range modes (`RangeMode`)

`"radius"` — the exported region is the square of chunks within Chebyshev
(chunk-count) radius `Radius` around (`CenterX`, `CenterZ`). Fields: `CenterX`,
`CenterZ`, `Radius` (`Radius >= 0`).

`"rect"` — the exported region is the axis-aligned rectangle spanned by corners
(`X1`,`Z1`) and (`X2`,`Z2`) in chunk coordinates, inclusive. Corners may be given in
any order.

The header describes the *requested* export range; the `Chunks` list is the source of
truth for what was actually exported (a partially-generated range exports fewer
chunks).

---

## 5. Coordinate modes (`CoordMode`)

`"original"` — chunk entry `X`/`Z` hold the chunk's **absolute world coordinates**
exactly as in the source world.

`"origin"` — chunk entry `X`/`Z` hold **offsets relative to the range reference
origin**: for `rect`, the corner (`X1`,`Z1`); for `radius`, the center chunk
(`CenterX`,`CenterZ`). Offsets may be negative.

Import always receives absolute coordinates from the adapter (the adapter adds the
appropriate origin when the container says `origin`), so this mode only affects the
stored integers, not the amount of data.

---

## 6. Chunk entries

`Chunks` is a `TAG_List` of `TAG_Compound`, one entry per exported chunk column:

| Field   | NBT type      | Required | Meaning |
|---------|---------------|----------|---------|
| `X`     | TAG_Int       | yes      | Chunk X (absolute or offset, per `CoordMode`). |
| `Z`     | TAG_Int       | yes      | Chunk Z (absolute or offset, per `CoordMode`). |
| `Data`  | TAG_Compound   | yes      | The chunk data, in the canonical chunk format (§7). |

Readers reject a list element that is not a compound, or an entry missing `X`, `Z` or
`Data` (or with any of them mistyped). Duplicate `X`/`Z` pairs are *not* rejected by
the core codec — merging policy belongs to the import adapter, which sees the entries
in list order.

---

## 7. The canonical chunk format (`Data`)

`Data` is the **1.18-style Anvil chunk NBT** — the format introduced by the 1.18 world
rework — normalized as described below. It is the single interchange shape for all
version bands: adapters for pre-1.18 versions lift section data into this shape, and
adapters for 1.18+ pass it through almost unchanged.

### 7.1 Top-level fields

| Field | Type | Meaning |
|-------|------|---------|
| `sections` | list of compounds | One entry per existing section, in any order (readers index by `Y`). |
| `block_entities` | list of compounds | Block entities, 1.18-style (`id`, `x`,`y`,`z` world-absolute, plus type-specific fields). |
| `Entities` | list of compounds | Entities, 1.18-style (`id`, `Pos` list of doubles, plus type-specific fields). |
| `Heightmaps` | compound | At least `MOTION_BLOCKING` and `WORLD_SURFACE` as packed `TAG_Long_Array` heightmaps when the chunk is generated. |
| `Status` | string | **Always written as `minecraft:full`** by exporters. The exporter only releases chunks that are fully generated; the field is retained for wire compatibility with region-file readers. |
| `DataVersion` | int | The source world's data version. **Retained verbatim** (see §8). |

### 7.2 Sections

Each element of `sections` is:

```
{
  Y: byte,                      // section index: world_Y >> 4 (may be negative)
  block_states: {
    palette: list<Compound { Name: string, Properties?: Compound<string,string> }>,
    data?: long[]               // present iff palette has more than one entry
  },
  biomes: {
    palette: list<string>,      // namespaced biome ids
    data?: long[]               // present iff the biome palette has more than one
  }                             // entry; same packing rule as block_states.data
}
```

Rules:

- `block_states.palette` entries are `{ Name: <namespaced block id>, Properties?: { key: "value" } }`.
  All block ids and all property keys/values are **strings**; property values are the
  vanilla string forms (e.g. `"level": "0"`). Blocks with no properties omit
  `Properties` entirely.
- `block_states.data` is the standard packed index array, exactly as Anvil stores it:
  `bits = max(4, ceil(log2(palette.size)))` bits per entry, `64 / bits` entries per
  `long`, indices packed LSB-first within each long, unused high bits zero, **no index
  spans across a long boundary**. A section whose palette has exactly one entry omits
  `data` (every position is palette index 0).
- Missing sections are empty (all air / void) — they are not represented.
- `biomes.palette` is a list of **namespaced strings** (e.g. `"minecraft:plains"`).
  Numeric biome ids never appear in canonical form; legacy adapters must resolve them
  through the source version's id map before export.
- **Biome granularity is negotiated by `FormatVersion`.** In `FormatVersion` 1 the
  biome container is the vanilla 1.18+ cell: **4×4×4 per section** (64 cells).
  `FormatVersion` 1 writes no granularity field; a future `FormatVersion` reserves a
  negotiation slot (e.g. a `BiomeCellSize` header field) to express finer granularity
  (2×2×2, 1×1×1). Readers must not guess finer granularity in v1.

### 7.3 Canonical retention rule

> **Strip only what is provably recomputable; pass through everything else.**

The only fields an exporter strips from the source chunk are **lighting**:

- `isLightOn` (top level), and
- any `BlockLight` / `SkyLight` arrays inside section compounds (present only in
  pre-1.18 legacy data lifted by adapters — the 1.18+ chunk format itself has no
  per-section light arrays).

Lighting is always recomputed in the target world, so carrying it is pure bloat.
Everything else is **passed through verbatim**, including but not limited to:

- `DataVersion` — the source data version travels unchanged; the target adapter
  applies (or skips) the DFU upgrade path,
- `block_ticks` / fluid ticks (`fluid_ticks`, legacy `TileTicks`/`LiquidTicks`) —
  scheduled ticks,
- `structures` (`starts`, `References`, structure seeds) — structure starts and
  references,
- `InheritableHeightmaps`, carving masks (`CarvingMasks`), noise data (`noise_seed`),
  blend data (`blend_data`) and any other persistent field present in the source
  chunk.

If a future field turns out to be recomputable, removing it requires a new
`FormatVersion` — never silently drop data inside version 1.

---

## 8. Corruption and validation rules (reader behavior)

`CportReader.read` rejects a file with `CportFormatException` — never a partial
container, never a leaked `EOFException` — in every case below. Each bullet names the
message content so adapters can distinguish the violations:

| Violation | Guaranteed message content |
|-----------|---------------------------|
| File is not gzip at all (`Not in GZIP format`) | `not a valid gzip stream` |
| Truncated gzip member / truncated NBT payload | `truncated` |
| gzip CRC/trailer mismatch | `corrupt compressed data` |
| NBT string with invalid modified-UTF-8 | `malformed modified-UTF-8 string` |
| Unknown tag id on the wire | `unknown tag id <id>` |
| Negative list or array length | `negative <list/int array/…> length: <n>` |
| NBT nesting deeper than 512 compounds/lists | `nesting` |
| Bytes after the root compound | `trailing garbage` |
| Root compound not named `CPort` | root compound must be named `CPort` |
| `FormatVersion` missing or not `TAG_Int` | `FormatVersion` |
| `FormatVersion` != 1 (e.g. 2) | `unsupported FormatVersion <found>` |
| Required header string missing/empty/mistyped | the field name |
| Unknown `RangeMode` / `CoordMode` | `RangeMode` / `CoordMode` and the found value |
| Range ints for the active mode missing/mistyped | the field name |
| `Chunks` missing/mistyped | `Chunks` |
| Entry not a compound, or missing `X`/`Z`/`Data` | `Chunks[i]…` naming the field |

Robustness notes implemented by the reader:

- Array lengths are validated non-negative, and array payloads are buffered
  incrementally: a tiny crafted file claiming a two-billion-element array fails with
  the truncation error after the real bytes run out, never with `OutOfMemoryError`.
- The NBT recursion depth is capped at **512** nested compounds/lists, so a
  bomb-style file cannot overflow the stack; deeper input is rejected as a format
  violation.

### 8.1 Writer behavior

- `CportWriter.write` emits only `FormatVersion` 1 and validates the header (via the
  self-validating `CportHeader` factories) before any byte is written.
- Writes are **atomic-ish**: the payload is fully serialized to
  `<target>.tmp`, the stream is closed, and only then is the temp file moved onto the
  target with `ATOMIC_MOVE`, falling back to `REPLACE_EXISTING` where the filesystem
  does not support atomic move. A crash mid-write can leave a `.tmp` file but never a
  half-written `.cport`.
- Serialization is deterministic (see §1), so re-exporting identical data is
  byte-stable and files can be diffed.

---

## 9. Exception API summary

```
CportFormatException extends Exception        // checked; carries a message naming the violation
CportHeader                                   // immutable, self-validating value object
  CportHeader.radius(SourceMC, SourceLoader, ModFingerprint, Dim, CenterX, CenterZ, Radius, CoordMode)
  CportHeader.rect (SourceMC, SourceLoader, ModFingerprint, Dim, X1, Z1, X2, Z2, CoordMode)
  CportHeader.FORMAT_VERSION == 1
ModFingerprint.of(List<String> modidAtVersion) → 64-char lowercase hex SHA-256
ChunkEntry(x, z, NbtCompound data)             // immutable value object, deep equals on Data
CportContainer(header)                         // mutable add(ChunkEntry); chunks() is an unmodifiable view
CportWriter.write(CportContainer, Path)        // gzip, atomic-ish
CportReader.read(Path) → CportContainer        // full validation, no partial reads
```
