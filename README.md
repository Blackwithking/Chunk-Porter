# Chunk Porter

Portable chunk and structure data for Minecraft Java Edition: export the chunks
around you to a single `.cport` file and import them into a new creative world
(or an existing save) — for blueprints and architecture design.

**Supported versions:** Minecraft **1.7.10 – 1.21.1 and 26.3** across Forge,
NeoForge and Fabric, one thin loader module per target. The 1.20.1 Forge target
is the reference implementation with full in-game regression evidence; all
other targets pass their build/unit gate and offline proofs, with live in-game
regression marked deferred (reasons per target). See the
[compatibility matrix](docs/compat-matrix.md). MIT licensed.

中文说明见下方「中文说明」章节。

> **AI-authored code.** Every source file, document and evidence file in this
> repository was written by an AI coding agent under human direction — review it
> yourself before relying on it.
>
> **Testing is not yet complete (as of 2026-12-22).** Only Minecraft 1.20.1 Forge
> has full in-game regression evidence; all other targets pass build/unit/offline
> gates with live in-game testing still pending. See `docs/compat-matrix.md`.
>
> **代码由 AI 编写**：本仓库的代码、文档与测试证据由 AI 编码代理在人工指示下完成，
> 使用前请自行审查。**测试尚未完全完成（2026-12-22）**：目前只有 1.20.1 Forge 有
> 完整游戏内回归证据，其余目标仅通过构建/单测/离线验证，游戏内实测仍待补。
> 详见 `docs/compat-matrix.md`。

## Supported versions and loaders

| Minecraft | Forge | NeoForge | Fabric |
|---|---|---|---|
| 1.20.1 | ✅ | — | ✅ |
| 1.18.2 | ✅ | — | ✅ |
| 1.19.2 | ✅ | — | ✅ |
| 1.20.2 | ✅ | ⏸ deferred (mirror metadata unavailable) | ✅ |
| 1.20.4 | ✅ | ✅ | ✅ |
| 1.20.6 | ✅ | ✅ | ✅ |
| 1.21.1 | ✅ | ✅ | ✅ |
| 26.3 | ✅ | ✅ | ✅ |
| 1.17.1 | ✅ | — | ✅ |
| 1.16.5 | ✅ | — | ✅ |
| 1.15.2 | ✅ | — | — |
| 1.14.4 | ✅ | — | — |
| 1.12.2 | ✅ (standalone legacy build) | — | — |
| 1.7.10 | ✅ (standalone legacy build) | — | — |

- ✅ = build and offline unit/export-import tests pass. **In-game live
  regression evidence exists only for 1.20.1 Forge**; every other target is
  marked deferred with per-target reasons in the
  [compatibility matrix](docs/compat-matrix.md).
- Other minor versions in the same band (e.g. 1.19.4, 1.21.4, 1.21.11) share
  the band's chunk format and API surface and can be added on request.
- **1.13.x is not supported** — see the FAQ below.
- Fabric targets require **Fabric API** (declared in `fabric.mod.json`); Forge
  and NeoForge targets have no required runtime dependency.
- 1.14.4 - 1.17.1 client capture uses the pre-1.18 masked wire format
  (one block container per section, flat biome tail); the legacy parsers are
  covered by unit tests (F6/F7), but live client capture for those four
  targets is not verified here — see `docs/compat-matrix.md` §3.3.

## Download

Every target has its own jar on the
[Releases](https://github.com/Blackwithking/Chunk-Porter/releases) page — pick the
file for your Minecraft version and loader:
`chunkporter-<mcver>-<loader>-<modver>.jar` (Fabric targets also need Fabric
API). The full per-target manifest is in [`docs/publish/targets.md`](docs/publish/targets.md).

## Two modes, honestly different fidelity

| Capability | Client-only mode (any server, nothing installed server-side) | Server-enhanced mode (`chunkporter` installed on the server, OP level 2) |
|---|---|---|
| Blocks, block states, biomes, heightmaps | ✅ recorded from the chunk packets the server sends | ✅ read straight from the save |
| Container contents (`Items` in block entities) | ⚠️ only for containers you actually opened (synced); preflight lists the ones you did not | ✅ complete |
| Other block-entity NBT | ⚠️ whatever the server sends to the client | ✅ complete |
| Entities | ⚠️ best effort, live only — see `docs/fidelity.md` | ✅ complete (including entities in unloaded chunks) |
| Scheduled ticks, structures, persistent fields | recorded from the packet data | ✅ complete (`ChunkSerializer`) |
| Range | anything inside the recording cache (chunks from earlier sessions included) | up to `maxExportChunks` (default 4096 chunks = 64×64) |
| `.cport` delivered to | local exports folder | streamed to the requesting client (SHA-256 verified) or kept on the server |

The client-only limits are physical (the client cannot see what the server never
sent it). The full per-field entity table and the explicit boundaries are in
[`docs/fidelity.md`](docs/fidelity.md). Container preflight rules are in
[`docs/fidelity.md`](docs/fidelity.md) and `docs/cache.md`.

Fidelity classes (entities, client-only mode):

| Class | Meaning | Examples |
|---|---|---|
| ≈ full | every field that decides look/behaviour round-trips | item frames, paintings, armour stands |
| partial | listed fields kept; the rest becomes a default on import | mobs, sheep/cats/wolves, leashed mobs, dropped items |
| relationship rebuilt | vehicle + in-range passengers re-linked on import | boats, minecarts |
| best effort | shared fields + whatever the mod syncs to the client | modded entities |
| never | not exported at all | players |

## Install

1. Install the loader for your Minecraft version: Forge (all Forge targets),
   NeoForge (1.20.4+), or Fabric Loader + Fabric API (Fabric targets).
   The 1.12.2 / 1.7.10 / 1.14.4–1.15.2 targets are Forge only and use separate
   legacy build chains.
2. Drop the matching jar (`chunkporter-<mcver>-<loader>-<modver>.jar`) into the
   instance's `mods/` folder on the client. For server-enhanced mode, put the
   **same jar** in the server's `mods/` folder — no extra dependency is required
   (Fabric needs Fabric API on both sides).
3. Launch the game. The mod is client-side first: it works on any server,
   including vanilla servers with no mods installed.

## Quick start

In any world (singleplayer or multiplayer):

```
/chunkporter export --radius 8
```

Walk into a new singleplayer world to import it:

```
/chunkporter import cport-overworld-20261216-175807.cport
```

Pause menu: after a `chunkporter import` world opens, ESC shows two half-width
buttons — **Save and Quit to Title** (right, vanilla behaviour) and
**Return to Server or World** (left, jumps back to the server or save you
exported from). Worlds without a source mark keep the vanilla pause menu.

## Command reference

Full reference with every flag and error rule: [`docs/commands.md`](docs/commands.md).
The command grammar is defined once in the shared `core` module and every
version target implements the same command surface; per-era behaviour is
described under "Per-era limitations" below.

| Command | What it does |
|---|---|
| `/chunkporter export --radius <r>` | Export a square range of radius `r` chunks around you |
| `/chunkporter export --rect <x1> <z1> <x2> <z2>` | Export a block-coordinate rectangle (order irrelevant, rounded out to full chunks) |
| `/chunkporter export ... [--name <name>] [--strict]` | `--name` sets the output file name; `--strict` refuses while unsynced containers exist |
| `/chunkporter preflight --radius <r>` / `--rect <x1> <z1> <x2> <z2> [--strict]` | List containers in the range whose contents were not synced yet |
| `/chunkporter info <file>` | Show the header of a `.cport` file and warn when the mod fingerprint differs |
| `/chunkporter cache info` | Bucket count, chunk count, disk usage |
| `/chunkporter cache clear` | Empty the persistent recording cache |
| `/chunkporter import <file> [--name <name>] [--at <x> <z> \| --to-origin]` | Save & quit, create a new creative world named `chunk_porter <source> <x>,<z> <yyyyMMdd-HHmm>`, write the chunks, enter it |
| `/chunkporter import <file> --into-current [--at <x> <z> \| --to-origin]` | Rewrite the currently open singleplayer save after an automatic region/entities backup |

All of the above are handled locally on the client, so the server log contains
no trace of them.

Operator-only, forwarded to a server that runs the mod:

| Command | What it does |
|---|---|
| `/chunkporter export radius <r>` | Export `r` chunks around the executing player from the server save (OP level 2) |
| `/chunkporter export rect <x1> <z1> <x2> <z2>` | Export a rectangle given in **chunk coordinates** (OP level 2, console allowed) |

Range cap: `maxExportChunks` in `chunkporter-server.toml` (default 4096). An
over-cap request is rejected before anything is loaded, naming the count, the
limit and the config key.

## Configuration

Forge TOML configs are generated on first launch:

- `config/chunkporter-client.toml` — `worldGenerator` (default `minecraft:flat`,
  also `the_void` / `normal`), `cacheDirectory`, `lowDiskThresholdMiB`
  (default 1024; below it a chat warning appears), `preflightStrictDefault`.
- `config/chunkporter-server.toml` — `maxExportChunks` (default 4096),
  `streamWindowFrames` (default 8), `frameSizeKiB` (default 32).

## Per-era limitations

- **1.14.4 / 1.15.2 (Forge):** the legacy capture wire parser is covered by
  unit tests (F6: masked sections, straddling packing, biome tail); live client
  capture is not verified on these two targets, so live regression stays
  deferred (see `docs/compat-matrix.md` §3.3).
- **1.12.2 (Forge, standalone):** numeric block ids and pre-flattening item NBT
  are converted through the live registries of the source and target instance
  (full `IBlockState` expansion on export, re-encoded against the target
  registry on import). Items keep a versioned legacy compound
  (`cport_legacy_item` with `raw_id`, resolved `id`, `Damage`, `Count`,
  `Slot`, `tag`). Any unresolvable block state or item aborts the conversion
  with one error naming every missing id — nothing is silently dropped or
  renamed. See `docs/era-1.12.md`.
- **1.7.10 (Forge, standalone):** no `IBlockState` system exists. When the
  loader glue cannot expand a metadata meaning into properties, the canonical
  palette entry carries `cport_legacy_meta` (the raw 0–15 metadata value), so
  the exact metadata survives a round trip. Block-entity ids stay the original
  un-namespaced short ids (`Chest`, `Trap`, …); the glue maps them on import
  and batches unknown/modded ids into the missing-ids error. Item NBT uses the
  same `cport_legacy_item` representation. See `docs/era-1.7.10.md`.
- **1.16.5 – 1.17.1:** the legacy masked capture parser is covered by unit
  tests (F7: non-straddling 1.16+ section packing, 16-section window, separate
  biome array); live regression is deferred.
- **1.20.2 – 1.20.6, 1.21.1, 26.3:** build/unit gate passes (26.3 uses the
  fixed-length section wire format, the 26.1+ `dimensions/` world layout and
  LZ4-capable region reads); live regression deferred. See `docs/era-1.20.2-1.20.6.md`,
  `docs/era-1.21.md`, `docs/era-26x.md`.
- **General:** client-only fidelity limits apply to every version (see
  `docs/fidelity.md`).

## FAQ

**Why is 1.13.x not supported?** Forge 1.13 (Forge 25) was an abandoned rewrite
with no stable ecosystem, Rift is dead, and there is no maintainable toolchain
or mod ecosystem to build against. 1.12.2 and 1.14.4 land on either side of that
gap; 1.13.x is excluded by design.

**Why does the matrix mark most targets "deferred" for live regression?** The
in-game harness drives a Forge 1.20.1 SRG production runtime; other versions
could not be launched in the build environment. Their build/unit/offline proofs
are recorded, and the live runs are batched as deferred work.

**Can I use a target whose live regression is deferred?** Yes, at your own
risk: the build and offline codecs are exercised, but the in-game capture /
import path has not been run on that version in this repository.

## Build from source

Requires JDK 17 (`JAVA_HOME` must point to it). The build uses the Gradle wrapper:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon --console=plain clean build
.\gradlew.bat --no-daemon --console=plain :core:test
```

The mod jar is produced at `forge-1.20.1/build/libs/chunkporter-<version>.jar`.
`core/` is pure Java 8 and must never import `net.minecraft`.

## What Chunk Porter does not do

- **No write-back** (local → server). Export and import are local-save only.
- **No cross-modpack import.** Import into an instance with the same mods; the
  mod fingerprint in `.cport` is a warning, not a gate (Minecraft's own missing
  registry notice is the backstop).
- **No settings or main-menu GUI.** v1 is command-line only; the single GUI
  exception is the pause-menu dual button described above.
- **No spoofing server view distance** — client-only mode records only what the
  server sends.
- **No 1.13.x** support.
- **No silent overwrite**: `--into-current` refuses to proceed unless the
  region/entities files it will touch were copied and verified first.
- **No silent data loss**: the export preflight lists unsynced containers and
  `--strict` refuses the export until you open them.

## Verification status

- Automated regression harness on Forge 1.20.1 (real dedicated server + client on the SRG
  production runtime): `qa/T17/verdict-PASS` — all 8 topics `HARNESS-PASS`
  (flow-export-import 18/18, server-export 3/3, containers 12/12, info 8/8, entities 7/7,
  server-log-absence 10/10, streaming 7/7, pause-buttons 10/10). `nbtdiff` across 81 chunks:
  identical except 3 slimes that spawned in the imported world.
- High-pressure live run in the 367-mod FarmingTales ForgeⅡ pack: `qa/T18/farmtales-report.md`
  — export 277 chunks → import into a new world → re-export 280 chunks, zero crashes; the
  residual `nbtdiff` differences are live-world ticking (amethyst/plant growth, Create machine
  timers) and chunks recorded only after the import. Known limit: that save contains no
  maid/Storage Drawers block entities to exercise.

## Documentation

- [`docs/commands.md`](docs/commands.md) — command reference
- [`docs/fidelity.md`](docs/fidelity.md) — client vs server fidelity, entity field table, explicit boundaries
- [`docs/cport-format.md`](docs/cport-format.md) — `.cport` container and canonical chunk format
- [`docs/cache.md`](docs/cache.md) — persistent recording cache layout
- [`docs/transfer.md`](docs/transfer.md) — server → client chunked streaming
- [`docs/i18n-keys.md`](docs/i18n-keys.md) — localization keys (zh_cn / en_us)
- [`docs/compat-matrix.md`](docs/compat-matrix.md) — every target × build/offline/live verdict
- [`docs/era-1.12.md`](docs/era-1.12.md), [`docs/era-1.7.10.md`](docs/era-1.7.10.md), [`docs/era-1.14-1.17.md`](docs/era-1.14-1.17.md), [`docs/era-1.20.2-1.20.6.md`](docs/era-1.20.2-1.20.6.md), [`docs/era-1.21.md`](docs/era-1.21.md), [`docs/era-26x.md`](docs/era-26x.md) — per-era format and limit notes
- [`docs/porting-notes.md`](docs/porting-notes.md) — per-version API drift notes
- [`docs/publish/targets.md`](docs/publish/targets.md) — release manifest (one entry per target)
- [`docs/publish/release-v1.0.0.md`](docs/publish/release-v1.0.0.md) — 1.0.0 GitHub release notes (bilingual)
- [`CHANGELOG.md`](CHANGELOG.md) — change log
- [`RELEASE_CHECKLIST.md`](RELEASE_CHECKLIST.md) — release procedure

## 中文说明

**Chunk Porter** 把玩家周围的区块（含其他 mod 的方块/方块实体/实体）导出为
单个 `.cport` 文件，再一键导入到本地新建的创造存档（或已有存档），用于建筑
设计与蓝图。**支持版本：Minecraft 1.7.10 – 1.21.1 与 26.3**，覆盖 Forge、
NeoForge、Fabric（每个目标一个薄加载器模块）；1.20.1 Forge 是参考实现（有完整
游戏内回归证据），其余目标完成构建/单测与离线证明，游戏内回归按目标登记为暂缓
（原因见[兼容矩阵](docs/compat-matrix.md)）。MIT 协议。

支持矩阵：

| Minecraft | Forge | NeoForge | Fabric |
|---|---|---|---|
| 1.20.1 | ✅ | — | ✅ |
| 1.18.2 / 1.19.2 | ✅ | — | ✅ |
| 1.20.2 | ✅ | ⏸ 暂缓（镜像缺元数据） | ✅ |
| 1.20.4 / 1.20.6 / 1.21.1 | ✅ | ✅ | ✅ |
| 26.3 | ✅ | ✅ | ✅ |
| 1.17.1 / 1.16.5 | ✅ | — | ✅ |
| 1.14.4 / 1.15.2 / 1.12.2 / 1.7.10 | ✅（各自年代构建链） | — | — |

Fabric 目标需要 **Fabric API**；Forge/NeoForge 无必需运行时依赖。带内其余小版本
（1.19.4、1.21.4、1.21.11 等）可按需追加。**不支持 1.13.x**（Forge 25 烂尾、
Rift 已死、无生态）。完整判定与暂缓原因见 `docs/compat-matrix.md`。

### 两种模式与保真度

| 能力 | 纯客户端模式（任意服务器，服务端无需装 mod） | 服务端增强模式（服务端装同一 jar，需 OP 2 级） |
|---|---|---|
| 方块 / 方块状态 / 生物群系 / heightmaps | ✅ 由服务器发来的区块包记录 | ✅ 直读存档 |
| 容器内容（方块实体里的 `Items`） | ⚠️ 仅限你实际打开过的容器（已同步）；未打开的会在预检清单里列出 | ✅ 完整 |
| 其他方块实体 NBT | ⚠️ 服务器同步给客户端的部分 | ✅ 完整 |
| 实体 | ⚠️ 尽力而为，仅实时捕获，逐字段边界见 `docs/fidelity.md` | ✅ 完整（含未加载区块里的实体） |
| 计划刻 / 结构引用等持久化字段 | 来自区块包 | ✅ 完整（`ChunkSerializer`） |
| 范围 | 记录缓存内任意范围（含历史会话缓存的区块） | 上限 `maxExportChunks`（默认 4096 区块 = 64×64） |

客户端模式的限制由协议物理决定（客户端看不到服务器从未发来的数据），
完整说明见 [`docs/fidelity.md`](docs/fidelity.md)。

### 安装

1. 安装 Minecraft 1.20.1 的 Forge 47.3.0+（客户端；服务端增强模式另需服务端）。
2. 把 `chunkporter-<version>.jar` 放进客户端的 `mods/` 目录；服务端增强模式把
   **同一个 jar** 放进服务端的 `mods/` 目录，无需其他依赖。
3. 启动游戏即可使用。

### 常用命令

- `/chunkporter export --radius 8` — 以你为中心导出半径 8 区块（`--rect x1 z1 x2 z2`
  为方块坐标矩形，自动向外取整到完整区块；`--strict` 在存在未同步容器时拒绝导出）
- `/chunkporter preflight --radius 8` — 列出未同步容器坐标
- `/chunkporter info <文件>` — 查看 `.cport` 头信息
- `/chunkporter cache info` / `cache clear` — 查看/清空记录缓存
- `/chunkporter import <文件>` — 保存退出当前世界 → 新建创造世界
  （命名 `chunk_porter <来源> <x>,<z> <yyyyMMdd-HHmm>`）→ 写入区块 → 自动进入；
  暂停菜单底部变为双按钮：右半「保存并退出游戏」、左半「回到服务器或存档」
- `/chunkporter import <文件> --into-current [--at x z | --to-origin]` — 导入当前
  单机存档；被覆盖的 region/entities 自动备份到 `<世界>/region-backup-<时间>/`，
  备份校验失败则整体中止
- 服务端（OP 2 级）：`/chunkporter export radius <r>` / `export rect <x1> <z1> <x2> <z2>`（区块坐标），
  完成后分帧流式推送给请求的客户端并校验 SHA-256

以上客户端命令全部本地处理，服务器日志中不会出现该命令。

### 配置

首次启动生成 `config/chunkporter-client.toml`（`worldGenerator` 默认
`minecraft:flat`，可选 `the_void`/`normal`；`cacheDirectory`；`lowDiskThresholdMiB`
默认 1024；`preflightStrictDefault`）与 `config/chunkporter-server.toml`
（`maxExportChunks` 默认 4096；`streamWindowFrames` 默认 8；`frameSizeKiB` 默认 32）。

### 各年代限制

- **1.14.4 / 1.15.2**：旧版捕获线格式解析已由单元测试覆盖（F6：掩码选段 + 跨块
  打包 + 群系尾部），但实机客户端捕获未验证，实时回归暂缓（见 `docs/compat-matrix.md` §3.3）。
- **1.12.2**：数字方块 ID 与扁平化前物品 NBT 通过源/目标实例的实时注册表转换
  （导出做完整 `IBlockState` 展开，导入按目标注册表重编码）；物品保留版本化旧
  NBT（`cport_legacy_item`，含 `raw_id`、解析出的 `id`、`Damage`、`Count`、
  `Slot`、`tag`）；任何无法解析的方块状态/物品都会以一条列出全部缺失 id 的错误
  中止，不静默丢弃或改名（`docs/era-1.12.md`）。
- **1.7.10**：没有 `IBlockState` 体系；无法展开的元数据以 `cport_legacy_meta`
  （原始 0–15 元数据值）保留在调色板条目里，保证往返精确；方块实体保留原始无命名
  空间短 id（`Chest`、`Trap` 等），由加载器胶水在导入时映射，未知/mod 短 id
  归入缺失 id 错误；物品同样走 `cport_legacy_item`（`docs/era-1.7.10.md`）。
- **1.16.5 – 1.17.1**：旧版掩码捕获解析已由单元测试覆盖（F7：每段单容器 + 独立
  群系数组 + 16 段窗口），实时回归暂缓。
- **1.20.2 – 1.20.6 / 1.21.1 / 26.3**：构建/单测门通过，实时回归暂缓（26.3 使用
  固定长度 section 线格式、26.1+ `dimensions/` 世界布局与支持 LZ4 的 region 读取）。
- 其余通用限制（纯客户端模式的物理上限等）见 `docs/fidelity.md`。

### 安装（多版本）

1. 按版本安装加载器：Forge（全部 Forge 目标）、NeoForge（1.20.4+）、Fabric
   Loader + Fabric API（Fabric 目标）；1.12.2 / 1.7.10 用各自的独立构建链。
2. 把对应 jar 放进 `mods/`；服务端增强模式把**同一个 jar** 放进服务端 `mods/`，
   Forge/NeoForge 无需其他依赖，Fabric 两端都需 Fabric API。
3. 启动即可；纯客户端模式适用于任意服务器（含原版无 mod 服务器）。

### 明确不做

不回写（本地→服务器）；不做跨整合包导入（mod 指纹仅警告）；不做配置/主菜单
GUI（唯一例外是上述暂停菜单双按钮）；不绕过服务器视距；不支持 1.13.x；
绝不静默覆盖已有世界数据；绝不静默丢数据。
