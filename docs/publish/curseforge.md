# CurseForge listing copy — Chunk Porter (bilingual, multi-version)

**本文件是模板 + 共用正文**。每个发布目标按 `docs/publish/targets.md` 的条目
单独创建版本：把 `{{MCVER}}` / `{{LOADER}}` / `{{MODVER}}` / `{{JARNAME}}`
替换为该条目的值（`{{JARNAME}}` 用 targets.md 的"上传文件名"列）。

- License / 协议: `MIT`
- Relations: Fabric 条目 = **Fabric API 必需**；Forge/NeoForge = 无关系要求
- Live regression: 除 1.20.1 Forge 外全部目标为 **deferred**（见
  `docs/compat-matrix.md`）；正文保留下方验证状态措辞。

---

## Title

Chunk Porter — Export & Import Chunks ({{MCVER}} {{LOADER}})

## Summary (EN)

Export the chunks around you to a single `.cport` file and import them into a
new creative world — on any {{MCVER}} {{LOADER}} server, or at 100% fidelity
when the server also runs the mod.

## Description (EN)

Chunk Porter moves chunks between Minecraft {{MCVER}} worlds as one portable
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

Per-era limits (include the row for this target):

- 1.12.2: numeric block ids and pre-flattening items convert through the live
  registries; items keep a versioned legacy compound; unresolvable states/items
  abort with every missing id named — nothing silently dropped or renamed.
- 1.7.10: unexpandable metadata preserved as `cport_legacy_meta` (raw 0–15
  value); block entities keep original short ids; same legacy item compound.
- 1.14.4 / 1.15.2: legacy capture wire parser unit-tested (F6); live capture
  not verified (regression deferred).
- 1.16.5 / 1.17.1: masked one-container capture wire unit-tested (F7); live
  regression deferred.
- Other targets: build/unit gate passes; live regression deferred.

Verification status: every target's verdict is in `docs/compat-matrix.md`.
Only 1.20.1 Forge has full in-game regression evidence; all other targets pass
build/offline proofs with live regression deferred — none of them claims a live
pass.

Not supported: write-back, cross-modpack import, settings GUI, view-distance
spoofing, 1.13.x.

## 中文简介

把玩家周围的区块导出为单个 `.cport` 文件并一键导入新建创造世界（{{MCVER}}
{{LOADER}}）；服务器也安装同一 jar 时可达 100% 保真并支持 OP 直读导出与流式传输。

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

各年代限制（按目标附对应条目）：1.12.2 数字 ID/物品经源/目标注册表转换（无法解析
时列出全部缺失 id 中止）；1.7.10 未展开元数据以 `cport_legacy_meta` 保留、方块
实体保留原始短 id；1.14.4/1.15.2 旧版捕获解析已由单测覆盖（F6）、实时捕获未验证；
1.16.5/1.17.1 掩码单容器捕获已由单测覆盖（F7）、实时回归暂缓；
其余目标构建/单测通过、游戏内回归暂缓。

验证状态：所有目标判定见 `docs/compat-matrix.md`。仅 1.20.1 Forge 有完整游戏内
回归证据；其余目标构建/离线通过、实时回归暂缓，不声称实时通过。

**不支持**：回写、跨整合包导入、配置界面、绕过服务器视距、1.13.x（Forge 25
烂尾 + Rift 已死 + 无生态）。
