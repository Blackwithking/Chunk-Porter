# F6 — 1.14.4 / 1.15.2 legacy chunk wire format (verified facts + capture contract)

Verified with `javap -p -c` against the mapped jars
(`forge-1.14.4-28.2.28_mapped_official_1.14.4.jar`,
`forge-1.15.2-31.2.60_mapped_official_1.15.2.jar` in
`~/.gradle/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/`).

## 1.14.4

- `ChunkSection.read(PacketBuffer)` = `readShort` + `BlockStateContainer.read`.
- `BlockStateContainer.read`:
  byte bits → (`setBits(bits, true)` when it differs from the current width:
  `bits <= 4` clamps to a 4-bit linear palette, `5..8` keeps the width,
  `> 8` selects the global palette where bits stays the wire value) →
  `palette.read` (VarInt count + VarIds; no-op for the global palette) →
  `buf.readLongArray(storage.getRaw())` = **VarInt long count + longs**.
- `BitArray.get(i)`: bit position `i * bits`, spans two longs when it crosses a
  64-bit boundary (straddling); `BitArray(bits, 4096)` length =
  `roundUp(4096*bits, 64)/64` = `64 * bits`.
- `SChunkDataPacket(Chunk, mask)`: `fullChunk = (mask == 65535)`;
  `extractChunkData` writes a section only when it is not `EMPTY_SECTION`,
  (when full chunk) not `isEmpty()`, and `(mask & 1 << i) != 0`; the returned
  mask (`packet.getAvailableSections()`) is what the client reads back.
- `Chunk.replaceWithPacketData`: walks 16 sections, `section.read` only where the
  mask bit is set; then (full chunk) reads `biomes.length == 256` ints from the
  same buffer (`Chunk.getBiomes()` order = `z * 16 + x`).

## 1.15.2

- `ChunkSection.read(PacketBuffer)` = `readShort` + `PalettedContainer.read`
  (`net.minecraft.util.palette.PalettedContainer`): identical wire shape to
  1.14.4 (bits byte, palette, VarInt long count, straddling `BitArray`).
- `SChunkDataPacket` fields: x, z, fullChunk, availableSections, heightmaps,
  **biomes (BiomeContainer, a separate packet field)**, buffer, blockEntities.
  `read()` constructs `new BiomeContainer(packetBuffer)` from the packet stream
  when full chunk — so `getReadBuffer()` contains **only** the section body.
- `BiomeContainer.writeBiomes()` returns the 1024 ids in wire order; index
  layout = `sectionY * 64 + localY * 16 + localZ * 4 + localX`.

## Capture contract adopted by F6

- `CaptureManager.onLevelChunk` (both versions): ignore `!packet.isFullChunk()`
  packets (a partial packet would replace the full baseline with a fragment and
  clear its deltas); prepend the 4-byte big-endian `getAvailableSections()` mask;
  1.15.2 additionally appends `getBiomes().writeBiomes()` as 1024 big-endian ints
  after the section body. 1.14.4's buffer already ends with the 256-int biome
  tail on full chunks.
- Core `LegacyWireChunkCodec.readAll` decodes `[mask][sections][biome tail]`
  (mask-selected sections, air fill for unset bits, COLUMN_256 sampling at the
  middle of each 4x4 area, CELL_1024 direct mapping), and
  `CanonicalChunkParser.toCanonicalLegacy` replays deltas + canonicalizes.
- Old pre-F6 caches of these two versions (no mask prefix) fail strict validation
  and are skipped by the exporter with a warning; they were unparseable before.

## Follow-up discovered while verifying (registered as F7)

1.16.5 `ChunkSection.read` and 1.17.1 `LevelChunkSection.read` also carry **one**
block container per section (no per-section biome container), with biomes in a
separate `int[] biomes` packet field (`SChunkDataPacket.biomes` /
`ClientboundLevelChunkPacket.biomes`) and an `availableSections` mask
(int / BitSet) that the capture does not record. Both modules still parse with
the 1.20.1 two-container `ChunkSectionCodec.readAll`, so live export is broken
there exactly like F6 was (1.16.5's block container is the non-straddling
`VARINT_LENGTH` form, so only the container count / biome source / mask need
fixing).

## Verification

- `:core:test` → `LegacyWireChunkCodecTest` 6/6 (full mask + straddling bits 7 /
  direct bits 12 / single-entry palette, 16-section canonical output, sparse mask
  air fill, CELL_1024 mapping, delta replay, 8 malformed-input cases).
- `:forge-1.14.4:build` + `:forge-1.15.2:build` → BUILD SUCCESSFUL, exit 0.
  Full log: `qa/F6/build-and-test.log`.
