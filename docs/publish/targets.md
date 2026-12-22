# Chunk Porter 发布物料清单（每个目标一个版本条目）

本清单是 Modrinth / CurseForge 发布物料的事实源：每个目标对应一条发布条目，
列出模块、实际构建 jar、上传用文件名（符合规范 `chunkporter-<mcver>-<loader>-<modver>.jar`）、
游戏版本、加载器、依赖与证据。上传本身是**用户步骤**（需平台账号凭据）。

- 发布文案（双语共用）：`docs/publish/modrinth.md`、`docs/publish/curseforge.md`
- 兼容矩阵（判定口径）：`docs/compat-matrix.md`
- 进度与暂缓：`qa/T38/doc-audit.txt`

## 1. 目标表（29 个条目）

说明：
- "实际构建 jar" 是各模块 `build/libs/` 的产物名（`<modver>` 含 `+<mcver>-<loader>` 构建元数据）。
- "上传文件名" 按规范 `chunkporter-<mcver>-<loader>-<modver>.jar` 在上传时重命名；`modver` 取基版本
  （现代目标 `1.0.0`，1.12.2 / 1.7.10 `1.0.0-alpha.1`）。
- 依赖：Fabric 条目声明 **Fabric API 必需**；Forge/NeoForge 无必需依赖。
- 判定列与 `docs/compat-matrix.md` 一致（构建 PASS / 回归暂缓）。

| # | MC | 加载器 | 模块 | 实际构建 jar | 上传文件名 | 必需依赖 | 判定 |
|---|---|---|---|---|---|---|---|
| 1 | 1.20.1 | Forge | `forge-1.20.1` | `chunkporter-1.0.0+1.20.1-forge.jar` | `chunkporter-1.20.1-forge-1.0.0.jar` | 无 | PASS（含游戏内回归） |
| 2 | 1.20.1 | Fabric | `fabric-1.20.1` | `chunkporter-1.0.0+1.20.1-fabric.jar` | `chunkporter-1.20.1-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓 |
| 3 | 1.18.2 | Forge | `forge-1.18.2` | `chunkporter-1.0.0+1.18.2-forge.jar` | `chunkporter-1.18.2-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓 |
| 4 | 1.18.2 | Fabric | `fabric-1.18.2` | `chunkporter-1.0.0+1.18.2-fabric.jar` | `chunkporter-1.18.2-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓 |
| 5 | 1.19.2 | Forge | `forge-1.19.2` | `chunkporter-1.0.0+1.19.2-forge.jar` | `chunkporter-1.19.2-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓 |
| 6 | 1.19.2 | Fabric | `fabric-1.19.2` | `chunkporter-1.0.0+1.19.2-fabric.jar` | `chunkporter-1.19.2-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓 |
| 7 | 1.20.2 | Forge | `forge-1.20.2` | `chunkporter-1.0.0+1.20.2-forge.jar` | `chunkporter-1.20.2-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓 |
| 8 | 1.20.2 | NeoForge | `neoforge-1.20.2` | —（暂缓：镜像缺 NeoForge 20.2.93 元数据） | — | NeoForge | 暂缓，不发布 |
| 9 | 1.20.2 | Fabric | `fabric-1.20.2` | `chunkporter-1.0.0+1.20.2-fabric.jar` | `chunkporter-1.20.2-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓 |
| 10 | 1.20.4 | Forge | `forge-1.20.4` | `chunkporter-1.0.0+1.20.4-forge.jar` | `chunkporter-1.20.4-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓 |
| 11 | 1.20.4 | NeoForge | `neoforge-1.20.4` | `chunkporter-1.0.0+1.20.4-neoforge.jar` | `chunkporter-1.20.4-neoforge-1.0.0.jar` | NeoForge | 构建 PASS / 回归暂缓 |
| 12 | 1.20.4 | Fabric | `fabric-1.20.4` | `chunkporter-1.0.0+1.20.4-fabric.jar` | `chunkporter-1.20.4-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓 |
| 13 | 1.20.6 | Forge | `forge-1.20.6` | `chunkporter-1.0.0+1.20.6-forge.jar` | `chunkporter-1.20.6-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓 |
| 14 | 1.20.6 | NeoForge | `neoforge-1.20.6` | `chunkporter-1.0.0+1.20.6-neoforge.jar` | `chunkporter-1.20.6-neoforge-1.0.0.jar` | NeoForge | 构建 PASS / 回归暂缓 |
| 15 | 1.20.6 | Fabric | `fabric-1.20.6` | `chunkporter-1.0.0+1.20.6-fabric.jar` | `chunkporter-1.20.6-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓 |
| 16 | 1.21.1 | Forge | `forge-1.21.1` | `chunkporter-1.0.0+1.21.1-forge.jar` | `chunkporter-1.21.1-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓 |
| 17 | 1.21.1 | NeoForge | `neoforge-1.21.1` | `chunkporter-1.0.0+1.21.1-neoforge.jar` | `chunkporter-1.21.1-neoforge-1.0.0.jar` | NeoForge | 构建 PASS / 回归暂缓 |
| 18 | 1.21.1 | Fabric | `fabric-1.21.1` | `chunkporter-1.0.0+1.21.1-fabric.jar` | `chunkporter-1.21.1-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓 |
| 19 | 26.3 | Forge | `forge-26.3` | `chunkporter-1.0.0+26.3-forge.jar` | `chunkporter-26.3-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓 |
| 20 | 26.3 | NeoForge | `neoforge-26.3` | `chunkporter-1.0.0+26.3-neoforge.jar` | `chunkporter-26.3-neoforge-1.0.0.jar` | NeoForge | 构建 PASS / 回归暂缓 |
| 21 | 26.3 | Fabric | `fabric-26.3` | `chunkporter-1.0.0+26.3-fabric.jar` | `chunkporter-26.3-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓 |
| 22 | 1.17.1 | Forge | `forge-1.17.1` | `chunkporter-1.0.0+1.17.1-forge.jar` | `chunkporter-1.17.1-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓；F7 已修复 |
| 23 | 1.17.1 | Fabric | `fabric-1.17.1` | `chunkporter-1.0.0+1.17.1-fabric.jar` | `chunkporter-1.17.1-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓；F7 已修复 |
| 24 | 1.16.5 | Forge | `forge-1.16.5` | `chunkporter-1.0.0+1.16.5-forge.jar` | `chunkporter-1.16.5-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓；F7 已修复 |
| 25 | 1.16.5 | Fabric | `fabric-1.16.5` | `chunkporter-1.0.0+1.16.5-fabric.jar` | `chunkporter-1.16.5-fabric-1.0.0.jar` | Fabric API | 构建 PASS / 回归暂缓；F7 已修复 |
| 26 | 1.15.2 | Forge | `forge-1.15.2` | `chunkporter-1.0.0+1.15.2-forge.jar` | `chunkporter-1.15.2-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓；F6 已修复 |
| 27 | 1.14.4 | Forge | `forge-1.14.4` | `chunkporter-1.0.0+1.14.4-forge.jar` | `chunkporter-1.14.4-forge-1.0.0.jar` | 无 | 构建 PASS / 回归暂缓；F6 已修复 |
| 28 | 1.12.2 | Forge | `legacy-1.12.2` | `chunkporter-1.12.2-forge-1.0.0-alpha.1.jar` | `chunkporter-1.12.2-forge-1.0.0-alpha.1.jar` | 无 | 构建/离线 PASS / 回归暂缓 |
| 29 | 1.7.10 | Forge | `legacy-1.7.10` | `chunkporter-1.7.10-forge-1.0.0-alpha.1.jar` | `chunkporter-1.7.10-forge-1.0.0-alpha.1.jar` | 无 | 构建/离线 PASS / 回归暂缓 |

## 2. 发布规则

- 一个目标一个平台版本条目；条目文本用 `modrinth.md` / `curseforge.md` 的共用正文，
  标题附加 `<mcver> <loader>`（如 "Chunk Porter — Export & Import Chunks (1.15.2 Forge)"）。
- 上传文件名一律用表内"上传文件名"列（规范 `chunkporter-<mcver>-<loader>-<modver>.jar`）。
- 依赖字段：Fabric 条目勾选 Fabric API 必需；Forge/NeoForge 不勾任何必需依赖。
- 目标 8（neoforge-1.20.2）**不发布**：镜像缺 NeoForge 20.2.93 元数据，同带由
  neoforge-1.20.4 覆盖。
- 标注"回归暂缓"的目标，条目正文必须保留"live regression deferred"说明（正文模板已含），
  不得写成全量实测。
- 1.12.2 / 1.7.10 条目必须附"数字 ID / 元数据转换边界"说明（正文模板已含）。
- **GitHub Release（v1.0.0，2026-12-22）**：用户指示先在 GitHub 发布（Modrinth / CurseForge
  暂不发）。Release 资产使用上表"上传文件名"列的规范名，正文见
  `docs/publish/release-v1.0.0.md`；1.20.1 Forge 为参考实现，其余目标按矩阵标注暂缓。
- Modrinth / CurseForge 上传与打 tag 仍为用户步骤/同意项（本次 GitHub 发布为用户明确指示）。
