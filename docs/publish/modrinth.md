# Modrinth listing copy — Chunk Porter (bilingual)

Version to publish: `1.0.0+1.20.1-forge`
Game version: `1.20.1` · Loader: `Forge` · License: `MIT`
Required dependencies: none (Forge only)
File to upload: `chunkporter-1.0.0+1.20.1-forge.jar`

---

## Summary (EN)

Export the chunks around you to a single portable `.cport` file and import them
into a new creative world — blocks, block entities, biomes and entities — on
any Minecraft 1.20.1 Forge server, or with 100% fidelity when the server also
runs the mod.

## Description (EN)

Chunk Porter is a client-first chunk transport mod for Minecraft 1.20.1 (Forge).

- **Client-only mode** works on any server, including vanilla servers with no
  mods installed. While you play it records the chunk packets the server sends
  into a persistent, per-server/per-dimension cache; `/chunkporter export` turns
  any recorded range into a `.cport` file. Containers you opened are captured
  with their items; the preflight lists the ones you did not open yet
  (`--strict` refuses until you do).
- **Server-enhanced mode** — install the same jar on the server — adds an
  operator command (`/chunkporter export radius <r>` / `export rect <x1> <z1> <x2> <z2>`,
  OP level 2) that reads the save directly for 100% fidelity and streams the
  file to the requesting client.
- **One-click import**: `/chunkporter import <file>` saves and quits, creates a
  new creative flat world named `chunk_porter <source> <x>,<z> <yyyyMMdd-HHmm>`,
  writes the chunks offline, relights and enters it. The pause menu then offers
  two buttons: **Save and Quit to Title** and **Return to Server or World**.
  `--into-current` imports into the open save after an automatic verified backup.
- Range syntax: radius around you, or a block-coordinate rectangle (rounded out
  to full chunks). `--to-origin` places the range at the origin.

### Fidelity — what you actually get

| | Client-only | Server-enhanced |
|---|---|---|
| Blocks / block states / biomes / heightmaps | 100% | 100% |
| Container contents | only containers opened since the latest baseline | 100% |
| Other block-entity NBT | what the server syncs to the client | 100% |
| Entities | live-only, best effort (players never exported) | 100% |

The complete per-field entity table and explicit boundaries are in the
project's `docs/fidelity.md`. Client-only mode cannot keep what the server never
sends to the client; it never claims otherwise.

### Not in this mod

No write-back to servers, no cross-modpack import (a fingerprint warns, Minecraft's
missing-registry prompt is the backstop), no settings GUI, no spoofing server
view distance, no 1.13.x.

---

## 中文简介

**Chunk Porter** 把玩家周围的区块导出为单个可携带的 `.cport` 文件，再一键导入
到新建的创造世界——方块、方块实体、生物群系与实体，适用于任意 1.20.1 Forge
服务器；服务端也安装本 mod 时可获得 100% 保真。

## 中文详情

- **纯客户端模式**：服务器无需装任何东西（含原版服务器）。游玩时后台把服务器
  发来的区块包记录到按「服务器+维度」分桶的持久缓存；`/chunkporter export`
  把任意已记录范围导出为 `.cport`。打开过的容器会捕获物品；预检会列出未同步
  的容器，`--strict` 在打开前拒绝导出。
- **服务端增强模式**：服务端装同一个 jar 后新增 OP 2 级命令
  `/chunkporter export radius <r>` / `export rect <x1> <z1> <x2> <z2>`
  （矩形为区块坐标），直读存档 100% 保真，并把文件分帧流式推送给请求的客户端。
- **一键导入**：`/chunkporter import <文件>` 自动保存退出、新建创造超平坦世界
  （命名 `chunk_porter <来源> <x>,<z> <yyyyMMdd-HHmm>`）、离线写入区块并进入；
  暂停菜单变为双按钮：右半「保存并退出游戏」、左半「回到服务器或存档」。
  `--into-current` 导入当前单机存档，覆盖前自动校验备份 region/entities。
- 范围语法：半径或方块坐标矩形（自动向外取整到完整区块）；`--to-origin`
  可把范围平移到原点附近。

### 保真度分级

| | 纯客户端 | 服务端增强 |
|---|---|---|
| 方块 / 方块状态 / 生物群系 / heightmaps | 100% | 100% |
| 容器内容 | 仅最新基线之后实际打开过的容器 | 100% |
| 其他方块实体 NBT | 服务器同步给客户端的部分 | 100% |
| 实体 | 仅实时、尽力而为（绝不导出玩家） | 100% |

逐字段实体表与边界声明见仓库 `docs/fidelity.md`；客户端模式不保留服务器从未
发送的数据，发布页如实声明。

### 明确不做

不回写服务器；不做跨整合包导入；不做配置/主菜单 GUI；不绕过服务器视距；
不支持 1.13.x。

---

## Links

- Source / issues: repository URL (fill in when publishing)
- Docs: `README.md`, `docs/commands.md`, `docs/fidelity.md`
