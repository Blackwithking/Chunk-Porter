# Chunk Porter 1.0.0 — GitHub Release notes (bilingual)

> **AI-authored code** — this codebase, documentation and evidence were written by an
> AI coding agent under human direction; review before relying on it.
> **Testing is not yet complete (as of 2026-12-22)** — only 1.20.1 Forge has full
> in-game regression evidence; the other targets pass build/unit/offline gates with
> live in-game testing pending (see `docs/compat-matrix.md`).
>
> **代码由 AI 编写**（人工指示下由 AI 编码代理完成，使用前请自行审查）；
> **测试尚未完全完成（2026-12-22）**——仅 1.20.1 Forge 有完整游戏内回归证据，
> 其余目标通过构建/单测/离线验证，游戏内实测仍待补。

Portable chunk and structure data for Minecraft Java Edition: export the chunks
around you to one `.cport` file and import them into a new creative world (or an
existing save) — for blueprints and architecture design.

把 Minecraft Java 版里你周围的区块导出成一个 `.cport` 文件，再一键导入到新建的
创造世界（或已有存档），用于建筑设计与蓝图。

## What is in this release

One jar per Minecraft version + loader (`chunkporter-<mcver>-<loader>-<modver>.jar`).
All jars in this release are built from the same source tree (tag `v1.0.0`).

| Minecraft | Forge | NeoForge | Fabric |
|---|---|---|---|
| 1.20.1 | `chunkporter-1.20.1-forge-1.0.0.jar` | — | `chunkporter-1.20.1-fabric-1.0.0.jar` |
| 1.18.2 | `chunkporter-1.18.2-forge-1.0.0.jar` | — | `chunkporter-1.18.2-fabric-1.0.0.jar` |
| 1.19.2 | `chunkporter-1.19.2-forge-1.0.0.jar` | — | `chunkporter-1.19.2-fabric-1.0.0.jar` |
| 1.20.2 | `chunkporter-1.20.2-forge-1.0.0.jar` | — (deferred) | `chunkporter-1.20.2-fabric-1.0.0.jar` |
| 1.20.4 | `chunkporter-1.20.4-forge-1.0.0.jar` | `chunkporter-1.20.4-neoforge-1.0.0.jar` | `chunkporter-1.20.4-fabric-1.0.0.jar` |
| 1.20.6 | `chunkporter-1.20.6-forge-1.0.0.jar` | `chunkporter-1.20.6-neoforge-1.0.0.jar` | `chunkporter-1.20.6-fabric-1.0.0.jar` |
| 1.21.1 | `chunkporter-1.21.1-forge-1.0.0.jar` | `chunkporter-1.21.1-neoforge-1.0.0.jar` | `chunkporter-1.21.1-fabric-1.0.0.jar` |
| 26.3 | `chunkporter-26.3-forge-1.0.0.jar` | `chunkporter-26.3-neoforge-1.0.0.jar` | `chunkporter-26.3-fabric-1.0.0.jar` |
| 1.17.1 | `chunkporter-1.17.1-forge-1.0.0.jar` | — | `chunkporter-1.17.1-fabric-1.0.0.jar` |
| 1.16.5 | `chunkporter-1.16.5-forge-1.0.0.jar` | — | `chunkporter-1.16.5-fabric-1.0.0.jar` |
| 1.15.2 | `chunkporter-1.15.2-forge-1.0.0.jar` | — | — |
| 1.14.4 | `chunkporter-1.14.4-forge-1.0.0.jar` | — | — |
| 1.12.2 | `chunkporter-1.12.2-forge-1.0.0-alpha.1.jar` | — | — |
| 1.7.10 | `chunkporter-1.7.10-forge-1.0.0-alpha.1.jar` | — | — |

- **Fabric** targets need **Fabric API**; Forge / NeoForge targets have no required
  runtime dependency. Install the same jar on the server for server-enhanced mode.
- **1.20.2 NeoForge is not published** — the NeoForge 20.2.93 module metadata is not
  reachable from the build mirrors; use 1.20.4 NeoForge for that band.
- **1.13.x is not supported** (no maintainable toolchain/ecosystem in that gap).

## Highlights

- Client-only recording of the chunk packets the server sends (blocks, block states,
  biomes, heightmaps, block entities, live entities) into a persistent
  per-server/per-dimension cache; `/chunkporter export` turns any recorded range into
  a `.cport` file. Works on any server, nothing needed server-side.
- Server-enhanced mode (same jar on the server, OP level 2): disk export + chunked
  SHA-256-verified streaming for full fidelity.
- One-click import into a new creative world (`import`) or an existing save
  (`import --into-current`, with an automatic verified backup); pause-menu dual button
  returns to the source server/world.
- `.cport` container + canonical chunk format (`docs/cport-format.md`).

## Fixes in 1.0.0

- Delta sequence assignment is serialized with delivery, so out-of-order deltas no
  longer drop live cache writes.
- 1.14.4 / 1.15.2 client capture now decodes the legacy masked section wire
  (straddling packing, 16-section window, flat biome tail) — `LegacyWireChunkCodec`.
- 1.16.5 / 1.17.1 client capture now decodes the masked one-container wire (separate
  biome array, section mask).

## Verification

- **1.20.1 Forge** is the reference implementation: automated in-game harness
  (8/8 topics `HARNESS-PASS`) plus a 367-mod live run.
- All other targets pass their build/unit/offline gates; in-game live regression is
  **deferred** (per-target reasons in `docs/compat-matrix.md`). No target other than
  1.20.1 Forge claims a live pass.
- Root `./gradlew clean build` is green on the release commit (200 tasks, log in
  `qa/F7/full-clean-build.log`); `qa/F6/`, `qa/F7/` cover the legacy capture parsers.

## Links

- [README](../README.md) · [Compatibility matrix](../compat-matrix.md) ·
  [Fidelity](../fidelity.md) · [Commands](../commands.md) ·
  [Changelog](../../CHANGELOG.md) · [Release manifest](targets.md)

## 中文说明

**Chunk Porter** 把玩家周围的区块导出为单个 `.cport` 文件，再一键导入到新建创造
世界或已有存档，用于建筑设计与蓝图。本 Release 为每个 Minecraft 版本 + 加载器提供
一个 jar（文件名 `chunkporter-<mcver>-<loader>-<modver>.jar`，上表可查）。Fabric
目标需要 Fabric API；Forge/NeoForge 无必需运行时依赖。仅 **1.20.1 Forge** 有完整
游戏内回归证据，其余目标通过构建/单测/离线证明、游戏内回归暂缓（见
`docs/compat-matrix.md`）；1.20.2 NeoForge 不发布；不支持 1.13.x。
