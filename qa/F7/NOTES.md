# F7 — 1.16.5 / 1.17.1 chunk wire format (verified facts + capture contract)

Verified with `javap -p -c` against the mapped jars
(`forge-1.16.5-36.2.42_mapped_official_1.16.5.jar`,
`forge-1.17.1-37.1.1_mapped_official_1.17.1.jar` in
`~/.gradle/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/`).

## 1.16.5

- `ChunkSection.read` = `readShort` + `PalettedContainer.read` — **one** block
  container per section, no per-section biome container.
- `PalettedContainer.read` = bits byte (`setBits` clamp: `<= 4` → 4-bit
  `ArrayPalette`, `< 9` → `HashMapPalette`, `>= 9` → global palette with the
  wire width kept) + `palette.read` (VarInt count + VarIds; no-op for the global
  palette) + `readLongArray(BitArray.getRaw())` = VarInt long count + longs.
- `BitArray.get` indexes via `cellIndex()`/`valuesPerLong` → each cell stays
  inside one long (**non-straddling**, the 1.16+ rule). No `bits == 0`
  single-value encoding (a fully air section is `bits=4` + 1-entry palette).
- `SChunkDataPacket`: x, z, `availableSections` (int mask), heightmaps,
  `int[] biomes`, buffer, blockEntitiesTags, fullChunk. Constructor:
  `fullChunk = (mask == 65535)`, `biomes = chunk.getBiomes().writeBiomes()`
  (BiomeContainer, 1024 ids, `sectionY * 64 + localY * 16 + localZ * 4 + localX`);
  `getReadBuffer()` = section body only; `getBiomes()` returns the `int[]`.
- `extractChunkData` skips empty sections on full chunks → the mask selects the
  sections actually present in the buffer.

## 1.17.1

- `LevelChunkSection.read(FriendlyByteBuf)` = `readShort` + `PalettedContainer.read`
  — one block container per section.
- `PalettedContainer` (`net.minecraft.world.level.chunk`) `read` = bits byte +
  `setBits` clamp (`<= 4` → `LinearPalette`, `< 9` → `HashMapPalette`, `>= 9`
  global) + `palette.read` + `readLongArray(BitStorage.getRaw())`.
- `BitStorage.get` uses `cellIndex`/`valuesPerLong` → non-straddling; no
  `bits == 0` encoding.
- `ClientboundLevelChunkPacket`: x, z, `BitSet availableSections`, heightmaps,
  `int[] biomes` (= `chunk.getBiomes().writeBiomes()`, `ChunkBiomeContainer`
  `MAX_SIZE = 1024`, index `(y >> 2) * 16 + (z >> 2) * 4 + (x >> 2)`), buffer,
  blockEntitiesTags. No `fullChunk` flag (this packet only carries full chunks).
  `getReadBuffer()` = section body only; `getBiomes()` returns the `int[]`;
  `getAvailableSections()` returns the `BitSet`.

## Capture contract adopted by F7

- Both `CaptureManager.onLevelChunk` implementations prepend the 4-byte
  big-endian section mask (1.17.1 converts the `BitSet` over the 16 section
  bits) and append the packet's biome ids as big-endian ints (1024) after the
  section body; 1.16.5 additionally ignores `!isFullChunk()` packets (a partial
  packet would replace the full baseline with a fragment and clear its deltas).
- Core: `LegacyWireChunkCodec.readAll(..., SectionFormat.VARINT_1_16)` reads
  mask-selected sections with `PalettedContainerCodec.readBlocks(reader,
  VARINT_LENGTH)` (non-straddling, bits clamped >= 4) + air fill for unset bits +
  `CELL_1024` biome tail; `CanonicalChunkParser.toCanonicalLegacy(...,
  CELL_1024, VARINT_1_16)` replays deltas and canonicalizes.
- Old pre-F7 caches of these versions (no mask prefix) fail strict validation
  and are skipped by the exporter with a warning; they were unparseable before.

## Verification

- `:core:test` — `LegacyWireChunkCodecTest` 7/7 (the new
  `modernMaskedSectionsAndCell1024TailParse` covers the VARINT_1_16 masked
  payload, the air fill and the CELL_1024 tail; the 6 F6 cases stay green).
- `:forge-1.16.5:build` + `:forge-1.17.1:build` → BUILD SUCCESSFUL, exit 0
  (full log in `qa/F7/build-and-test.log`).
- Live in-game regression for 1.16.5/1.17.1 stays DEFERRED (no launcher on this
  machine; same policy as `docs/compat-matrix.md` §3.1).
