# CurseForge listing copy — Chunk Porter (bilingual)

Version to publish: `1.0.0+1.20.1-forge`
Game version: `1.20.1` · Loader / category: `Forge` · License: `MIT`
Relations: none required (Forge only)
File to upload: `chunkporter-1.0.0+1.20.1-forge.jar`

---

## Title

Chunk Porter — Export & Import Chunks (1.20.1 Forge)

## Summary (EN)

Export the chunks around you to a single `.cport` file and import them into a
new creative world — on any 1.20.1 Forge server, or at 100% fidelity when the
server also runs the mod.

## Description (EN)

Chunk Porter moves chunks between Minecraft 1.20.1 worlds as one portable
`.cport` file, for blueprints and architecture design.

**Client-only mode** works on any server (the server needs no mod). It records
the chunk packets the server sends into a persistent per-server/per-dimension
cache while you play; `/chunkporter export --radius 8` (or `--rect x1 z1 x2 z2`)
exports a range. Opened containers are captured with their items; preflight
lists unsynced containers and `--strict` refuses until you open them.

**Server-enhanced mode** (same jar on the server, OP level 2) adds
`/chunkporter export radius <r>` and `/chunkporter export rect <x1> <z1> <x2> <z2>`
(chunk coordinates), reading the save directly for 100% fidelity (including
entities in unloaded chunks) and streaming the file to the requesting client.

**Import** with `/chunkporter import <file>`: the mod saves and quits, creates a
new creative flat world `chunk_porter <source> <x>,<z> <yyyyMMdd-HHmm>`, writes
the chunks offline, relights and enters it. After an import the pause menu shows
two half-width buttons: **Save and Quit to Title** and **Return to Server or
World**. `--into-current` imports into the open save after a verified automatic
region/entities backup (`region-backup-<timestamp>/`).

Fidelity table:

| | Client-only | Server-enhanced |
|---|---|---|
| Blocks / block states / biomes / heightmaps | 100% | 100% |
| Container contents | opened containers only (since latest baseline) | 100% |
| Other block-entity NBT | client-synced data | 100% |
| Entities | live-only best effort, no players | 100% |

Full field-level table: `docs/fidelity.md` in the repository.

Not supported: write-back, cross-modpack import, settings GUI, view-distance
spoofing, 1.13.x.

## 中文简介

把玩家周围的区块导出为单个 `.cport` 文件并一键导入新建创造世界（1.20.1 Forge）；
服务器也安装同一 jar 时可达 100% 保真并支持 OP 直读导出与流式传输。

## 中文详情

**纯客户端模式**：服务器无需安装本 mod。游玩时后台记录服务器发来的区块包到
按「服务器+维度」分桶的持久缓存，`/chunkporter export --radius 8` 或
`--rect x1 z1 x2 z2` 导出；打开过的容器连同物品一起捕获，预检列出未同步容器，
`--strict` 在打开前拒绝导出。

**服务端增强模式**（服务端装同一 jar，OP 2 级）：新增
`/chunkporter export radius <r>` 与 `/chunkporter export rect <x1> <z1> <x2> <z2>`
（区块坐标），直读存档 100% 保真（含未加载区块实体），并分帧流式推送给请求的
客户端。范围上限由 `chunkporter-server.toml` 的 `maxExportChunks` 控制（默认 4096）。

**导入**：`/chunkporter import <文件>` 自动保存退出、新建创造超平坦世界
`chunk_porter <来源> <x>,<z> <yyyyMMdd-HHmm>`、离线写入区块并进入；暂停菜单
变为双按钮「保存并退出游戏」与「回到服务器或存档」。`--into-current` 导入当前
单机存档，覆盖前自动备份并校验 `region-backup-<时间>/`。

保真度：方块/方块状态/生物群系/heightmaps 两种模式均 100%；容器内容与方块实体
NBT 客户端仅限已同步部分；实体仅实时且尽力而为、绝不导出玩家；服务端模式全部
100%。逐字段说明见仓库 `docs/fidelity.md`。

**不支持**：回写、跨整合包导入、配置界面、绕过服务器视距、1.13.x。
