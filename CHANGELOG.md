# Changelog

## 1.0.0 — first public release (2026-12-22)

The first public release of Chunk Porter: one `.cport` chunk transport format and
one pure-Java `core`, with a thin loader module per Minecraft target.

### Supported targets (28 published jars; 1.20.2 NeoForge is deferred)

- **Forge:** 1.7.10, 1.12.2, 1.14.4, 1.15.2, 1.16.5, 1.17.1, 1.18.2, 1.19.2,
  1.20.1, 1.20.2, 1.20.4, 1.20.6, 1.21.1, 26.3
- **NeoForge:** 1.20.4, 1.20.6, 1.21.1, 26.3
- **Fabric:** 1.16.5, 1.17.1, 1.18.2, 1.19.2, 1.20.1, 1.20.2, 1.20.4, 1.20.6,
  1.21.1, 26.3

1.20.1 Forge is the reference implementation with full in-game regression evidence
(automated harness + a 367-mod pack run). Every other target passes its
build/unit/offline gate; in-game live regression is deferred (see
`docs/compat-matrix.md`).

### Features

- Client-only recording of chunk packets (full chunk + block/section/block-entity/biome
  deltas) into a persistent per-server/per-dimension cache.
- Server-enhanced OP-2 disk export with range cap and chunked, SHA-256-verified
  streaming to the client.
- `.cport` container + canonical chunk format (gzip NBT, `FormatVersion=1`).
- `/chunkporter export`, `preflight`, `info`, `cache`, `import` (new world and
  `--into-current` with mandatory verified backup).
- Programmatic world creation, relight-before-entry, source mark and pause-menu
  dual button ("Return to Server or World").
- i18n (zh_cn / en_us), Forge TOML configs, release workflow and publishing copy.
- Legacy eras: 1.12.2 numeric-id/item conversion and 1.7.10 metadata preservation
  (`cport_legacy_meta` / `cport_legacy_item`).

### Fixes

- Delta sequence assignment is now serialized with delivery (F5), so out-of-order
  deltas no longer drop live cache writes.
- 1.14.4 / 1.15.2 client capture: legacy straddling section packing, the fixed
  16-section window, the section-mask prefix and the flat biome tail are decoded by
  the new `LegacyWireChunkCodec` (F6).
- 1.16.5 / 1.17.1 client capture: the masked one-container wire format (separate
  biome array, section mask) is decoded through the same codec (F7).

### Verification

- `:core:test` plus per-target module builds; root `./gradlew clean build` is green
  (built 2026-12-22; log in `qa/F7/full-clean-build.log`).
- QA evidence for every task lives under `qa/`; per-target verdicts and deferrals
  are in `docs/compat-matrix.md`.

### Known limitations

- Live in-game regression exists only for 1.20.1 Forge; the other 28 targets are
  build/offline verified with live regression deferred.
- Client-only mode can only keep what the server sends (see `docs/fidelity.md`).
- 1.13.x is not supported.
