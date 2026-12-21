# Changelog

## 1.0.0+1.20.1-forge — P1 milestone (in preparation)

First release for Minecraft 1.20.1 (Forge 47.3.0+, Java 17).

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

Verified at this version: automated export/import regression harness on Forge 1.20.1
(`qa/T17/verdict-PASS`, 8/8 topics `HARNESS-PASS`) and a live run in the 367-mod
FarmingTales ForgeⅡ pack (`qa/T18/farmtales-report.md`, zero crashes; see its known
limits). Additional Minecraft versions are delivered by later targets.
