# Chunk Porter 兼容矩阵（T37）

目标 × 构建/单测门 × 离线导出导入证明 × 游戏内回归 × 判定。
本表只写已在仓库中可复现的证据；**未跑的游戏内回归一律标"暂缓"，不标 PASS**。

判定口径：

- **PASS**：该项证据已在本机跑通并落盘（`qa/` 下可查）。
- **暂缓**：未跑或无法在本机跑，原因写在"说明"列，禁止当作 PASS 使用。
- **不适用/不支持**：明确不交付。

## 1. 已交付目标（29 个 loader 目标 + 1 个暂缓）

| 版本 | 加载器 | 构建/单测门 | 离线导出导入证明 | 游戏内回归 | 判定 | 证据 |
|---|---|---|---|---|---|---|
| 1.20.1 | Forge | PASS（全模块 build 绿，29 tests） | PASS（T13 nbtdiff、T14 备份回滚） | **PASS**（T17 8 主题 / T18 367 mod / F3 run2 13/13+nbtdiff 277↔277） | **PASS** | `qa/T17/verdict-PASS`、`qa/T18/farmtales-report.md`、`qa/F3/REPORT.md` |
| 1.20.1 | Fabric | PASS（全模块 build 绿） | PASS（共享 core 离线测试） | 暂缓（T17 harness 跑在 Forge SRG 运行时；Fabric 客户端未起） | 构建 PASS / 回归暂缓 | `qa/T21/*`、`qa/T21/DEFERRED-live-qa.txt` |
| 1.18.2 | Forge | PASS（29 tests） | PASS（T13/T14 离线） | 暂缓（本机无 1.18.2 启动器；沿用 T17 批处理政策） | 构建 PASS / 回归暂缓 | `qa/T22/build.log`、`qa/T22/DEFERRED-STATUS.md` |
| 1.18.2 | Fabric | PASS | PASS（共享 core） | 暂缓（同上） | 构建 PASS / 回归暂缓 | `qa/T22/build.log` |
| 1.19.2 | Forge | PASS（10 tests） | PASS（T13/T14 离线） | 暂缓（无 1.19.2 启动器） | 构建 PASS / 回归暂缓 | `qa/T23/build.log`、`qa/T23/DEFERRED-STATUS.md` |
| 1.19.2 | Fabric | PASS | PASS（共享 core） | 暂缓（同上） | 构建 PASS / 回归暂缓 | `qa/T23/build.log` |
| 1.20.2 | Forge | PASS | PASS（批量包记录路径复用 T24） | 暂缓（无 1.20.2 启动器） | 构建 PASS / 回归暂缓 | `qa/T39/forge-1.20.2-build.log`、`qa/T39/verdict-PASS.md` |
| 1.20.2 | Fabric | PASS | PASS | 暂缓（同上） | 构建 PASS / 回归暂缓 | `qa/T39/fabric-1.20.2-build.log` |
| 1.20.2 | NeoForge | **暂缓**（镜像缺 NeoForge 20.2.93 module metadata，非代码问题） | — | — | **暂缓**（由 neoforge-1.20.4 覆盖同带机制） | `qa/T39/neoforge-1.20.2/dependency-resolution.log`、`qa/T39/DEFERRED-STATUS.md` §2 |
| 1.20.4 | Forge / NeoForge / Fabric | PASS（三目标 build 绿） | PASS（T13/T14 离线） | 暂缓（无启动器） | 构建 PASS / 回归暂缓 | `qa/T39/*-1.20.4-build.log` |
| 1.20.6 | Forge / NeoForge / Fabric | PASS（三目标 build 绿；fabric 需 JDK 21 跑 Gradle） | PASS（T13/T14 离线） | 暂缓（无启动器） | 构建 PASS / 回归暂缓 | `qa/T39/*-1.20.6-build.log` |
| 1.21.1 | NeoForge | PASS（29 tests；MDG JUnit 真实启动，mod 构造器加载） | PASS（T13/T14 离线） | 暂缓（无客户端启动） | 构建 PASS / 回归暂缓 | `qa/T24/DEFERRED-STATUS.md` |
| 1.21.1 | Forge / Fabric | PASS（29 tests / Fabric 绿） | PASS（T13/T14 离线） | 暂缓（同上） | 构建 PASS / 回归暂缓 | `qa/T25/DEFERRED-STATUS.md` |
| 26.3 | NeoForge | PASS（JDK 25 + MDG，build 绿） | PASS（26.3 固定长度调色板 codec 单测） | 暂缓（无 26.x 客户端启动器） | 构建 PASS / 回归暂缓 | `qa/T26/verdict-PASS`、`qa/T26/DEFERRED-STATUS.md` |
| 26.3 | Forge / Fabric | PASS（29 tests / 7 tests，JDK 25 独立构建） | PASS（同上） | 暂缓（同上） | 构建 PASS / 回归暂缓 | `qa/T27/matrix.txt`、`qa/T27/verdict-*-PASS` |
| 1.17.1 | Forge | PASS（30 tests，JDK 16 MCP 管线） | PASS（T13/T14 离线） | 暂缓（MCP 启动器不能跑 1.17.1）；F7 已修复（§3.3） | 构建 PASS / 回归暂缓 | `qa/T32/verdict-build.txt`、`qa/T32/DEFERRED-STATUS.md`、`qa/F7/verdict.txt` |
| 1.17.1 | Fabric | PASS | PASS（共享 core） | 暂缓（同上）；F7 已修复（§3.3） | 构建 PASS / 回归暂缓 | `qa/T32/fabric-build.log`、`qa/F7/verdict.txt` |
| 1.16.5 | Forge | PASS（29 tests） | PASS（T13/T14 离线） | 暂缓（无 1.16.5 启动器；mixin 运行时挂载未验证）；F7 已修复（§3.3） | 构建 PASS / 回归暂缓 | `qa/T31/verdict-PASS-forge`、`qa/T31/DEFERRED-STATUS.md`、`qa/F7/verdict.txt` |
| 1.16.5 | Fabric | PASS | PASS（共享 core） | 暂缓（同上）；F7 已修复（§3.3） | 构建 PASS / 回归暂缓 | `qa/T31/verdict-PASS-fabric`、`qa/F7/verdict.txt` |
| 1.15.2 | Forge | PASS（30 tests） | PASS（T13/T14 离线） | 暂缓（无启动器）；F6 已修复（§3.3） | 构建 PASS / 回归暂缓 | `qa/T30/build.log`、`qa/T30/DEFERRED-STATUS.md`、`qa/F6/verdict.txt` |
| 1.14.4 | Forge | PASS（29 tests） | PASS（T13/T14 离线） | 暂缓（无启动器）；F6 已修复（§3.3） | 构建 PASS / 回归暂缓 | `qa/T29/build.log`、`qa/T29/DEFERRED-STATUS.md`、`qa/F6/verdict.txt` |
| 1.12.2 | Forge（独立构建） | PASS（JDK 8 / ForgeGradle 2.3） | PASS（T34 离线全流程：wire→replay→cport→level.dat→region→read-back，JDK 8 运行时） | 暂缓（无 1.12.2 启动器） | 构建/离线 PASS / 回归暂缓 | `qa/T34/verdict-PASS`、`qa/T34/DEFERRED-STATUS.md` |
| 1.7.10 | Forge（独立构建） | PASS（JDK 8 / ForgeGradle 1.2；478 core tests） | PASS（T35/T36 离线 roundtrip + 导入管线） | 暂缓（1.7.10 客户端启动重、SRG 注入不可用） | 构建/离线 PASS / 回归暂缓 | `qa/T36/verdict-PASS`、`qa/T35/roundtrip-PASS`、`qa/T36/DEFERRED-STATUS.md` |
| 1.13.x | — | — | — | — | **不支持**（Forge 25 烂尾 + Rift 已死 + 无生态，见 FAQ） | `README.md` FAQ |

## 2. 带内其余小版本（按需扩展）

1.19.4、1.21.4、1.21.11、26.2/26.4 等与表内代表版本共享同一区块格式与 API 面：
机制已由代表版本的构建配置覆盖，默认不逐一发布；点名任一版本时按同带配置追加
（`settings.gradle` include + 该版本 `mixin-mappings.tsrg`，逐 hook `javap` 核实）。
26.4 需先核实其磁盘 biome 粒度（附录 A.8 未验证清单）再决定是否铺开。

## 3. 已知缺口与暂缓原因汇总

1. **游戏内回归暂缓（全局）**：本机 MCP 启动器只能驱动 1.20.1 Forge SRG 运行时；
   1.17.1 及以下、1.18 + 各现代带、26.x 的客户端/服务端无法在此环境启动。
   所有 live 证据按 T17/T37 批处理政策登记为暂缓，未标注 PASS。
2. **neoforge-1.20.2 暂缓**：可达镜像缺 NeoForge 20.2.93 的 Gradle module metadata /
   moddev-bundle 能力声明（非代码缺陷）；由 neoforge-1.20.4 覆盖同带机制。
3. **F6 / F7（已修复，2026-12-22）：1.14.4 – 1.17.1 客户端捕获解析**。
   - F6（1.14.4 / 1.15.2）：core 新增 legacy 线格式解码（`LegacyWireChunkCodec` +
     `PalettedContainerCodec.readBlocksLegacyStraddling/unpackStraddling`：1.14/1.15
     每段仅 1 个 block 容器、索引跨 long 连续打包、全 chunk 包只写 `availableSections`
     掩码命中的非空段）；`forge-1.14.4` / `forge-1.15.2` 的 `ExportPipeline` 固定
     `DimensionWindow.STANDARD`（0/16）并改走 `CanonicalChunkParser.toCanonicalLegacy`
     （1.14.4 = 尾随 256 个 per-column biome id；1.15.2 = 捕获层追加的 1024 个
     BiomeContainer id）；两代 `CaptureManager` 前置 4 字节大端掩码并忽略 partial
     （`!isFullChunk`）包。证据：`qa/F6/`。
   - F7（1.16.5 / 1.17.1）：同一机制扩展到两版——`LegacyWireChunkCodec.SectionFormat.VARINT_1_16`
     （每段 1 个 block 容器，1.16+ 非跨块线格式，无 bits==0 单值编码）+ 掩码前缀 +
     1024 个 biome id 尾部（`CELL_1024`）；1.16.5 捕获加 `!isFullChunk` 守卫，1.17.1
     把 `BitSet` availableSections 转成 4 字节掩码；两代 `CaptureManager` 追加
     `packet.getBiomes()`，`ExportPipeline` 改走 `toCanonicalLegacy(..., CELL_1024,
     VARINT_1_16)`。证据：`qa/F7/`。
   - 共用捕获约定：`rawSectionBytes = [4 字节大端掩码][段体...][可选 biome id 尾部]`；
     旧格式缓存（无掩码前缀）会被严格拒绝并跳过。实机回归仍按 §3.1 暂缓
     （本机无 1.14–1.17 启动器）。
4. **F5（已修复）**：delta 序列并发乱序导致缓存丢弃单条更新，已在 27 个
   `CaptureManager` 统一修复（同锁取号+投递），全模块 build 绿；
   实机确认并入后续 1.20.1 live 批次。见 `qa/F5/verdict.txt`。

## 4. 复现

- 全量构建：`gradlew.bat --no-daemon --console=plain clean build`
  （JDK 17；`neoforge-1.20.2` 默认排除，见 `settings.gradle` 注释）。
- 26.3 独立构建：见 `qa/T27/matrix.txt` 的命令段（JDK 25 + 独立 wrapper）。
- 1.12.2 / 1.7.10 独立构建：见 `qa/T33/build-1122.log`、`qa/T35/build.log`（JDK 8）。
- 游戏内回归：`qa/harness/`（1.20.1 Forge SRG 运行时）与 `qa/T17/DEFERRED-STATUS.md`。
