# Chunk Porter

Portable chunk and structure data for Minecraft Java Edition: export the chunks
around you to a single `.cport` file and import them into a new creative world
(or an existing save) — for blueprints and architecture design.

**Target of this release:** Minecraft **1.20.1**, Forge **47.3.0+** (Fabric
1.20.1 glue lives in `fabric-1.20.1/`). MIT licensed.

中文说明见下方「中文说明」章节。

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

## Install

1. Install Forge 47.3.0+ for Minecraft 1.20.1 (client and, for server-enhanced
   mode, the server).
2. Drop `chunkporter-<version>.jar` into the instance's `mods/` folder on the
   client. For server-enhanced mode, put the **same jar** in the server's
   `mods/` folder — no extra dependency is required.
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
- [`docs/porting-notes.md`](docs/porting-notes.md) — per-version API drift notes
- [`RELEASE_CHECKLIST.md`](RELEASE_CHECKLIST.md) — release procedure

## 中文说明

**Chunk Porter** 把玩家周围的区块（含其他 mod 的方块/方块实体/实体）导出为
单个 `.cport` 文件，再一键导入到本地新建的创造存档（或已有存档），用于建筑
设计与蓝图。本发布目标：**Minecraft 1.20.1 + Forge 47.3.0+**，MIT 协议。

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

### 明确不做

不回写（本地→服务器）；不做跨整合包导入（mod 指纹仅警告）；不做配置/主菜单
GUI（唯一例外是上述暂停菜单双按钮）；不绕过服务器视距；不支持 1.13.x；
绝不静默覆盖已有世界数据；绝不静默丢数据。
