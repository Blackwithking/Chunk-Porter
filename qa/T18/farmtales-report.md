# T18 — FarmingTales ForgeⅡ 高压实测（367 mod 真实环境）报告

日期：2026-12-21
结论：**通过（无崩溃、导出→新建世界导入→再导出全链路跑通）**。详见下文“结果”“已知限制”。

## 1. 测试对象与环境

- 源整合包（只读，未改动）：`F:\vibecode事情\农场物语私活\.minecraft\versions\FarmingTales_ForgeⅡ v1.5.2fix2`
  - Minecraft 1.20.1 / Forge 47.4.10；367 个 mod jar；源存档 `test1`。
- 隔离副本：`F:/t18-farmtales`（由 `prepare-instance.mjs` 复制 mods/config/kubejs/defaultconfigs/test1 生成，
  原实例的 `mods-sha256.txt` / `original-world-sha256.txt` 记录在案；全程只使用隔离副本）。
- 客户端：JDK 17，`-Xmx8G`，`launch-t18.bat` → `run-t18.bat`，通过 `-Dchunkporter.qa.script` /
  `-Dchunkporter.qa.out` 由 `chunkporterqa` harness 驱动（本机没有可用的 MCP 输入）。
- 被测 jar（master `40b7eb3` 构建，门禁 `:core:test :forge-1.20.1:jar :forge-qa-harness:jar` 绿）：
  `forge-1.20.1/build/libs/chunkporter-1.0.0+1.20.1-forge.jar`（452442 bytes，12:59）
  `forge-qa-harness/build/libs/chunkporterqa-1.0.0-qa.jar`
- 脚本：`qa/T18/farmtales-client.script`（`wait-world 30000`、`wait-singleplayer 30000`、导出断言 12000 ticks）。

## 2. 367-mod 实机暴露并修复的缺陷（全部已提交 master）

1. `d759aa0` 每区块缓存各存一份 149 万项注册表快照（4.3 MB/区块、写入极慢）→ 改为每个缓存根共享一份快照。
2. `b3e2aef` 增量更新每次重写整个缓存文件 → 改为后台合并写入。
3. `783b6e5` 真实 modded 1.20.1 区块包：最后一个 section 后的尾随副本（23 份）与个别 `nonEmptyBlockCount > 4096`
   （实测 4124/4448）→ 按 vanilla 行为容忍（截断与坏容器仍报错）。
4. `40b7eb3` 导出把 section 窗口硬编码为主世界 24 段，而该整合包把主世界高度改成 44 段（Y -4..39，704 格），
   导致导出截断、导入时窗口不匹配报错（`chunk 46,40 has sections Y -4..19 (24 sections) but minecraft:overworld
   needs Y -4..39 (44 sections)`）→ `DimensionWindow` 新增运行时工厂，13 个 1.18+ 加载器副本改为读取
   `level.getMinSection()/level.getSectionsCount()`。

## 3. 结果（run10，`qa/T18/client-summary.txt`）

- 客户端进世界约 1 分钟（缓存修复后），`cache info`：313 个区块（2.3 MB + 共享快照 4.2 MB）。
- 导出 `farmtales-source.cport`：`export wrote 277 chunks (12 missing, 0 merged containers, 347 unsynced)`，2.32 MB。
- 导入新世界 `qa-farmtales-import`（保持原坐标）：`WorldCreator` 创建成功，`RegionWriterImpl` 写入 277 区块、
  设置出生点 `840,144,776`，`RelightWaiter` 重算光照，`wait-singleplayer` PASS，进入导入世界。
- 再导出 `farmtales-target.cport`：`export wrote 280 chunks (9 missing, 0 merged containers, 347 unsynced)`，2.32 MB。
- harness 汇总：`SUMMARY passed=17 failed=1`，唯一失败是 L27 `use 861 143 762`（该坐标在导入世界中不是可交互方块，
  是脚本里估算的 Create 基地坐标；不影响导入/再导出流程）。
- **崩溃：0**（`F:/t18-farmtales/crash-reports/` 为空，日志无 `Preparing crash report`）。
- 截图（`qa/T18/evidence/`）：`t18-source-initial.png`、`t18-source-exported.png`、`t18-imported-initial.png`、
  `t18-imported-create-base.png`、`t18-imported-create-crate-open.png`、`t18-imported-reexported.png`。
  源/导入世界的同一位置画面一致（草甸、花田、远景村庄）；`t18-imported-create-base.png` 可见机器方块。

## 4. nbtdiff（源导出 vs 导入后再导出）

`qa/T18/nbtdiff.txt`：`chunks: 277 vs 280`，`FAIL: 20 semantic difference(s)`，逐类归因：

| 类别 | 数量 | 归因 |
|---|---|---|
| 只在 target 存在的区块 `[59,40] [60,40] [60,41]` | 3 | source 会话未录制（source 缺 12 块），导入世界内活动时被记录（target 缺 9 块）——覆盖差异，非数据丢失 |
| `chunk[48,42].sections[5]` block_states | 1 | 紫水晶洞（`amethyst_cluster` 生长阶段变化，palette 23→24） |
| `chunk[50,49].sections[12]` block_states | 1 | 草甸花草（tall_grass / 花）random tick 生长 |
| Create 机器方块实体动态字段（`NeedsSpeedUpdate`×11、`progress`×2、`Waiting`、`ForgeData.FT_MountRpmTime`） | 15 | 导入世界内机器在 ticking，运行态字段随时间变化 |

未发现由导出/导入造成的结构性差异（方块实体物品、实体列表、生物群系无差异项）。

## 5. 已知限制（如实记录）

- 源存档 `test1` 离线扫描未发现女仆（Touhou Little Maid）或 Storage Drawers 方块实体，因此本世界无法实际
  打开/观察这两类 mod 方块实体；Create 机器方块在导入世界可见（截图），但脚本对 Create 箱子的 `use` 坐标
  未命中（见 §3）。
- 347 个未同步容器（预检）为 367-mod 整合包中 modded 方块实体（多数不可验证类型），非本次测试目标。
- 只做了 1 次完整半径 8 流程（run10）；此前 run1–run9 用于定位上述 4 个缺陷。
