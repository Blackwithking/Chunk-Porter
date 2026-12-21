# F3 真实环境全流程 QA（FarmingTales Forge 1.20.1 隔离副本）

按计划 F3：mcp 驱动 FarmingTales ForgeⅡ 复制实例（回退策略同 T18）完整跑一遍用户故事。**这是本轮新跑的一次实机运行（2026-12-21 16:15–16:19），不是 T18 证据的复用**。

## 1. 环境与做法

- 实例：`F:/t18-farmtales`（T18 用 `qa/T18/prepare-instance.mjs` 从原版 FarmTales 实例复制的 367-mod 隔离副本；**未触碰用户原实例**）。运行前把 `saves/test1` 恢复为原实例的原始备份（`level.dat` sha256 `c55fd38d…`），删除旧的 `qa-farmtales-import`、`chunkporter/` 缓存与导出目录。
- 模组 jar：本仓库 master `fe38229` 现场编译的 `forge-1.20.1`（`chunkporter-1.0.0+1.20.1-forge.jar`）与 `forge-qa-harness`（`chunkporterqa-1.0.0-qa.jar`），拷入实例 `mods/` 为 `chunkporter-f3.jar` / `chunkporterqa-f3.jar`，移除 T18 旧 jar。
- 启动：`qa/F3/launch-client.py` → `launch-t18.bat`（`--quickPlaySingleplayer test1`，JDK 17，`-Xmx6G`，`-Dchunkporter.qa.script=…/f3-client.script`）。
- 脚本 `qa/F3/f3-client.script`（13 个断言，全 PASS）：
  1. 载入源世界 `test1`，`screenshot f3-01-source`，`chunkporter cache info`；
  2. `chunkporter export --radius 8 --name f3-source.cport`（玩家区块 (53,48) 为圆心，17×17 区块范围）；
  3. `chunkporter import f3-source.cport --name qa-f3-import`：一条命令离开当前会话、新建世界并导入（“一键新建世界导入”）；
  4. `wait-singleplayer` 进入导入世界，`tp @s 856 143 776` 对齐到范围中心（= 导入世界出生点，区块 (53,48)），`screenshot f3-03-imported`；
  5. `chunkporter export --radius 8 --name f3-target.cport` 再导出，`screenshot f3-04-imported-reexported`，停机。

## 2. 运行结果（run2，`qa/F3/client-summary.txt`）

| 步骤 | 结果 |
|---|---|
| harness 汇总 | `SUMMARY passed=13 failed=0 info=14` → `HARNESS-PASS` |
| 运行时长/退出 | 229.5 s，退出码 0（`launcher-console.log`、`launcher-exit.txt`） |
| 源导出 | `export wrote 277 chunks (12 missing, 0 merged containers, 351 unsynced)`，2.31 MB |
| 一键新建世界导入 | `Chunk Porter created world 'qa-f3-import' (minecraft:flat)`；`RegionWriterImpl: spawn set to BlockPos{x=856, y=143, z=776}`；`wrote 277 chunk(s) … (shift 0,0 chunks)`；`RelightWaiter` 后 `wait-singleplayer` PASS |
| 再导出 | `export wrote 277 chunks (12 missing, 0 merged containers, 351 unsynced)`，2.31 MB |
| 崩溃 | 0（`launcher-output.log` 无 crash report；`client-latest.log` 无 Chunk Porter 异常） |
| 缓存写入失败 | 0（run1 曾出现 1 次，见 §5） |

截图（`qa/F3/`）：`f3-01-source.png`、`f3-02-exported.png`、`f3-03-imported.png`、`f3-04-imported-reexported.png`。

## 3. nbtdiff（`qa/F3/nbtdiff.txt`，源导出 vs 导入后再导出）

`chunks: 277 vs 277`，`FAIL: 41 semantic difference(s)`。**区块集合完全一致（无区块级缺失）**，差异全部是“活世界在 tick”的运行态变化（源导出 16:18:10 → 目标导出 16:19:17，间隔约 67 秒）：

| 类别 | 数量 | 归因 |
|---|---|---|
| Create 机器方块实体运行态字段 `NeedsSpeedUpdate`×26、`progress`×2、`Waiting`×1、`ForgeData.FT_MountRpmTime`×1 | 30 | 导入世界里机器继续 ticking（`chunk[53,47]`、`[53,49]`、`[53,51]`、`[54,48]`、`[54,49]`） |
| 紫水晶芽生长：`chunk[54,40]` section 5 palette `medium_amethyst_bud` → `large_amethyst_bud`（palette 36→35） | 3 | random tick 生长 |
| 农作物生长/收获：`chunk[54,49]` sections 12/13（`carrots`/`potatoes` 与 `dirt` 互换 + `age`/Properties 变化） | 6 | random tick 生长 |
| 草丛/花生长：`chunk[53,49]` section 13（1）、`chunk[48,46]` section 12（1）的 `block_states.data` | 2 | random tick 生长 |

**未发现任何由导出/导入造成的结构性差异**：区块集合、方块实体数量/清单、实体、群系、区块根字段均无差异；所有 41 条差异都落在两处来源——(a) mod 机器自身的运行态 NBT 字段，(b) 随机刻造成的植物生长。与 T18 报告（`qa/T18/farmtales-report.md` §4）的归因同类。

## 4. 与 run1 的差异（`qa/F3/run1/`、`nbtdiff-run1.txt`）

run1（16:10–16:12）脚本把玩家 tp 到了 T18 记录里的旧坐标 (847.6, 781.9)（区块 (52,48)），而本存档源位置在区块 (53,48)，导致两次导出窗口整体错开一格（17 块只在源 + 17 块只在目标）。run2 改为对齐到范围中心 (856, 143, 776) 后区块集合完全一致。run1 的文件归档在 `qa/F3/run1/`。

## 5. 发现并记录的缺陷（新 todo，不在 F3 验收内）

run1 日志有 1 条（run2 无）：

```
[Netty Local Client IO #0/ERROR] [com.chunkporter.forge.capture.CaptureManager]: [chunkporter] cache write failed for delta log of 54,48 in test1%%minecraft:3Aoverworld
java.lang.IllegalArgumentException: delta sequence 1972 is not greater than the previous sequence 1973
  at com.chunkporter.core.capture.CapturedChunk.appendDelta(CapturedChunk.java:63)
  at com.chunkporter.core.cache.DiskCaptureRepository.onDelta(DiskCaptureRepository.java:173)
  at com.chunkporter.forge.capture.CaptureManager$4.run(CaptureManager.java:268)
  at net.minecraft.client.multiplayer.ClientPacketListener.handler$bhc000$chunkporter$captureBlockUpdate(ClientPacketListener.java:5076)
```

归因：`CaptureManager` 的全局 `AtomicLong sequence` 在调用 `target.onDelta(...)` 之前取号，而 `onBlockUpdate` 在整合服务器本地连接下由 Netty 线程执行、其它 delta 捕获点可能在不同线程（或 `startSession()` 的 `sequence.set(0)` 与仍存活的 `liveChunks` 组合）——并发下同一区块的 delta 可能乱序到达，`CapturedChunk.appendDelta` 的严格递增契约抛异常，`DiskCaptureRepository.onDelta` 记日志后**丢弃该条 delta**（缓存里少一条方块更新）。该事件发生在本次导出完成之后，未影响任何 .cport 文件；T18 的 run10 日志中没有出现。所有年代模块各有一份 `CaptureManager` 副本（forge/fabric 共 20+ 份），修复需统一改。已按 F4 规则登记为新 todo，不在 F3 里掩盖。

## 6. 文件清单（`qa/F3/`）

- `f3-client.script`、`launch-client.py`、`launcher-console.log`、`launcher-output.log`、`launcher-exit.txt`、`launcher-pid.txt`
- `client-summary.txt`（run2，HARNESS-PASS）、`client-summary-run1.txt`、`client-latest.log`（run2 完整客户端日志）
- `f3-source.cport`、`f3-target.cport`（run2）、`nbtdiff.txt`、`nbtdiff-run1.txt`
- `f3-01-source.png`、`f3-02-exported.png`、`f3-03-imported.png`、`f3-04-imported-reexported.png`（run2），`run1/`（run1 全部产物）
