# The 1.14 – 1.17 (flattened, pre-1.18) chunk era

This note documents the legacy adapter added in T28 — the pure-Java-8
`com.chunkporter.core.anvil.LegacySectionCodec` — which lifts Anvil chunk NBT from
Minecraft **1.14.4 through 1.17.1** into the canonical 1.18-style chunk `Data`
compound defined by [`docs/cport-format.md`](cport-format.md) §7.

It is the reference for the version modules that follow (T29 1.14.4, T30 1.15.2,
T31 1.16.5, T32 1.17.1). Those modules own the loader glue and the data-version
upgrade; this codec owns the section layout, the palette packing and the biome
layout.

## 1. Supported data versions

| Band | Data versions | Line |
|---|---|---|
| 1.14 | 1952 – 1976 | `18w43a` … 1.14.4 |
| 1.15 | 2200 – 2230 | 1.15 … 1.15.2 |
| 1.16 | 2529 – 2586 | `20w17a` … 1.16.5 |
| 1.17 | 2724 – 2730 | 1.17 … 1.17.1 |

`LegacySectionCodec.isSupportedDataVersion(version)` accepts
`1952 ≤ v ≤ 2230` (1.14/1.15) and `2529 ≤ v ≤ 2730` (1.16/1.17). The gap
`2231 – 2528` (1.15.2 → `20w17a`) is **not** supported: it mixes 1.16 snapshots
whose long-array packing changed part-way through. Anything outside both ranges
(1.13 and earlier, 1.18 and later) is rejected with a `CportFormatException`
naming the data version; T28 starts at the 1.14 line, and 1.13 and earlier belong
to the pre-flattening work (T33/T35).

The two ranges exist because the **block-state packing** changed inside the era:

| Versions | `BlockStates` long-array packing |
|---|---|
| 1.14 – 1.15 (`v < 2529`) | indices are one **contiguous** bit stream: `bit = cell * bits`, an index may straddle two longs; the array has `64 * bits` longs. |
| 1.16 – 1.17 (`v ≥ 2529`) | each index stays inside one long: `perLog = 64 / bits`, the array has `ceil(4096 / perLong)` longs, unused high bits of the final long are zero. |

`LegacySectionCodec.usesStraddlingPacking(version)` exposes the split. This codec
**decodes both forms and re-packs to the canonical non-straddling layout**, so the
emitted `block_states.data` is always the 1.18 shape regardless of source version.
This is the one place where a source-era chunk must be re-laid-out rather than
passed through.

## 2. Root and `Level` → canonical mapping

An era chunk is `{ DataVersion: int, Level: compound }`. The canonical form
flattens `Level` to the root. The codec copies everything and renames only what the
canonical naming scheme requires:

| Legacy (`Level`) | Canonical (root) | Notes |
|---|---|---|
| `Sections` | `sections` | re-built section by section (§3) |
| `Biomes` | per-section `biomes` | resolved to names (§4); the array itself is dropped |
| `TileEntities` | `block_entities` | lifted verbatim (absolute `x/y/z`) |
| `Entities` | `Entities` | 1.14/1.16 embed entities; absent in 1.17, which keeps them in the entity region — the canonical list is then empty and the caller merges the entity files |
| `Heightmaps` | `Heightmaps` | copied verbatim |
| `Structures` | `structures` | `Starts` → `starts`; `References` kept |
| `TileTicks` | `block_ticks` | schedule entries `{i,x,y,z,t,p}` |
| `LiquidTicks` | `fluid_ticks` | same shape |
| `Status` | `Status` = `minecraft:full` | a non-`full` status is rejected (§6) |
| `isLightOn`, `Lights` | *(stripped)* | lighting is recomputed by the target |
| `xPos`, `zPos`, `LastUpdate`, `InhabitedTime`, `PostProcessing`, `ToBeTicked`, `LiquidsToBeTicked`, … | same key at root | retained verbatim (unknown-to-1.18 extras travel with the chunk; target adapters may ignore them) |
| anything else | same key at root | retained verbatim (e.g. mod fields) |

`DataVersion` is retained **verbatim** (the source data version travels with the
chunk so the target adapter can run its DFU path), and the canonical `DataVersion`
type (`TAG_Int`) is required.

Restrictions:

- Exactly the 16 vanilla sections `Y = 0..15` must be present (the “16-section,
  256-height layout”). A missing or duplicate section, or a `Y` outside `0..15`,
  is a `CportFormatException`. 1.17 datapack worlds with extended height are out
  of scope for this codec.
- A conflicting field name (for example a root `sections` next to the synthesized
  one) is a `CportFormatException`, so the output never silently merges two
  different values.

## 3. Section layout

A legacy section is `{ Y: byte, Palette: list<{Name, Properties?}>, BlockStates:
long[]?, BlockLight: byte[]?, SkyLight: byte[]? }`.

- **`Y`** is the section index; `0..15`. Emitted sections are ordered by `Y`.
- **`Palette` absent** means the section is empty (all air): vanilla writes no
  `Palette`/`BlockStates` for an air-only section. The codec emits the canonical
  single-entry `minecraft:air` palette with no `data`. A `BlockStates` without a
  `Palette` is rejected.
- **Palette size 1**: `BlockStates` may be present (all zeros, 256 longs) or
  absent; the canonical form is a single-entry palette with no `data`. A present
  array with a non-zero entry is rejected.
- **Palette size 2..4096**: `BlockStates` is required. `bits = max(4,
  ceil(log2(size)))`; both the source array and the canonical `data` are lengths
  implied by that width (see §1). Every decoded index is range-checked against the
  palette, and for the non-straddling form the unused high bits of the final long
  must be zero. The codec then re-packs to the canonical non-straddling layout.
- **Palette size > 4096** is impossible in a 4096-cell section and is rejected.
  Note that a legacy palette can hold **more than 256** entries (up to 4096):
  unlike the 1.20.1 *network* container there is no 8-bit indirect ceiling in
  Anvil, so the “direct palette” boundary does not exist here and the canonical
  form (which is always palette-based) represents every width up to 12 bits.
  See `qa/T28/direct-palette.txt`.
- Palette entries must be compounds with a non-empty string `Name`; `Properties`,
  when present, must be a compound of string values. These are validated before
  anything is emitted.
- `BlockLight` / `SkyLight` are stripped. Other fields on the section are copied
  verbatim (e.g. mod extras).

## 4. Biomes

The era stores biomes in `Level.Biomes`, not per section. Two layouts exist, told
apart by the array length:

| Length | Line | Meaning | Index |
|---|---|---|---|
| 256 | 1.14 | one id per **block column**, valid for the whole height | `z * 16 + x` (`x`, `z` are block coords `0..15`) |
| 1024 | 1.15 – 1.17 | one id per **4×4×4 cell** | `sectionY * 64 + (y * 16 + z * 4 + x)` |

The canonical `biomes` container is 64 cells per section in YZX order
(`cell = y * 16 + z * 4 + x`).

- **1024** ids map one-to-one: canonical cell `cell` of section `sectionY` is
  source index `sectionY * 64 + cell`.
- **256** ids (1.14) have no vertical component, so every section gets the same
  pattern, and each 4×4×4 cell samples the id at the **middle** of its 4×4 area —
  block `(x4*4+2, z4*4+2)` → index `z * 16 + x`. This mirrors Mojang's own 1.15
  data fixer, which “takes biome data from the same indexes … the middle of
  4×4×4 areas” (ViaVersion commit `68a18df`).

Each cell id is resolved to a namespaced name through the supplied
`BiomeIdResolver`; the codec never consults a modern registry. A palette is
derived in first-encounter order; a single distinct biome omits `data`, otherwise
`bits = max(1, ceil(log2(size)))` (1..6) and the usual packing applies. An unknown
id (resolver returns `null`/empty or throws) or an array length other than 256/1024
is a `CportFormatException`. The legacy "unset" value `-1` is passed to the
resolver like any other id, so the version adapter can decide its fallback.

Because numeric biome ids are version-specific, the **caller** owns the id → name
map for the source version (T29/T30/T31/T32 supply it).

## 5. Lighting

Lighting is the only thing an exporter strips: `Level.isLightOn`, `Level.Lights`
and the per-section `BlockLight` / `SkyLight` arrays. Everything else — including
`PostProcessing`, `ToBeTicked` and mod fields — travels with the chunk.

## 6. Error contract

Every violation is a `CportFormatException` with a message naming the offender, and
the conversion runs to completion before returning, so a failure never yields a
partial chunk and never mutates its input:

- missing / duplicate / out-of-range section `Y`,
- palette missing next to `BlockStates`, empty palette, palette > 4096 entries,
  a palette entry without a non-empty `Name`, a non-compound palette entry, a
  malformed `Properties`,
- a missing `BlockStates` for a multi-entry palette, wrong `BlockStates` length,
  a palette index outside the palette, non-zero unused high bits (non-straddling),
- `Level.Biomes` missing / not an int array / length other than 256 or 1024,
  an unresolvable biome id,
- `DataVersion` missing / mistyped / unsupported,
- a `Level.Status` that is present and not `full` / `minecraft:full` (a
  partially-generated chunk must not be exported as full),
- a conflicting output field name.

## 7. Heightmaps are passed through verbatim

`Level.Heightmaps` is copied unchanged. Its 9-bit packing is itself era-specific:
1.14/1.15 packed 256 values as a straddling stream (`36` longs); 1.16/1.17 use the
non-straddling form (`37` longs). The canonical chunk therefore carries the
source's heightmaps, and a **cross-era** target must let its data-version upgrade
(DFU) re-pack them; a same-era target can consume them directly. This is the one
known fidelity caveat of the adapter (see `qa/T28/DEFERRED-STATUS.md`).

## 8. Verification

`LegacySectionCodecTest` (JUnit 5) covers:

- a binary-NBT round-trip of three full fixtures (`legacy-1.14.4.nbt`,
  `legacy-1.16.5.nbt`, `legacy-1.17.1.nbt`): 16 sections, palette/width
  conversions, biome mapping, metadata renames, lighting removal;
- the straddling-vs-non-straddling split (a 17-entry palette is 320 longs in
  1.14 vs 342 in 1.16, and feeding the wrong form fails);
- the bit-width boundary (`1,2,3,4,16,17,256,257,300,4096` entries → 4/5/8/9/12
  bits, with exact long counts and a ramp round-trip);
- missing/duplicate/out-of-range sections, a palette-less (empty) section,
  palette/`Properties` validation, status and data-version guards, and an
  input-not-mutated check on failure.

The three fixtures are **synthetic** (no real 1.14/1.16/1.17 world is available on
this machine) but follow the documented layout exactly; the generator and the
evidence live under `qa/T28/`. A real fixed-seed world plus an
export → region → nbtdiff round trip is deferred to the version modules (T29/T31/
T32), where a matching world exists.

## 9. Build prerequisite: a full JDK 8

The era's build chains (T29 1.14.4 onward) need a real **JDK 8** (this machine had
only a JRE 8, which has no `javac`). T28 installs Eclipse Temurin
`1.8.0_514-b01` under `.toolchain-t28/jdk8u514-b01/` and uses it to compile and run
the fixture/tooling against the `core` module (`core` ships Java 8 bytecode —
`options.release = 8`). Details and the verified checksum are in
`qa/T28/jdk8.txt`.

## 10. References

- Minecraft Wiki, [Chunk format](https://minecraft.wiki/w/Chunk_format) and
  [Java Edition 1.15](https://minecraft.wiki/w/Java_Edition_1.15) (biome array
  1024 / 4×4×4 change).
- `mcmap-util`, [chunk layouts by data version](https://docs.rs/mcmap-util/latest/mcmap_util/chunk/index.html)
  (1.13–1.15 straddle longs; 1.16+ do not).
- `fastanvil`, [`pre18.rs`](https://docs.rs/fastanvil/latest/src/fastanvil/java/pre18.rs.html)
  (biome index `(y/4)*16 + (z/4)*4 + (x/4)` for 1.15+; per-column `z*16+x` for 1.14).
- ViaVersion commit [`68a18df`](https://github.com/ViaVersion/ViaVersion/commit/68a18df9698ab41bf85d5392e6cc0a8fad2e90f9)
  (“Take biome data from same indexes as Mojang — middle of 4×4×4 areas”).
- `docs/cport-format.md` §7 — the canonical chunk contract.
- `docs/anvil-parsing.md` — the 1.20.1 network parser and its paletted-container
  wire form.
