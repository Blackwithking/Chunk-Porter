# F1 计划合规审计（master e843c37，2026-12-22）

审计者：F1 子任务。方法：解析 `.omo/plans/chunk-porter.md` 全部 QA 路径，逐一 `find qa/` 对照；
Must-NOT-Have 逐条 grep 代码/docs/测试。未运行任何构建/测试。**未修改计划文件。**

## 1. 逐任务核对表（T1–T40, F1–F6）

图例：✅=计划命名证据存在；🔁=存在但改名/换位置（给出实际文件）；⚠️=部分缺失，缺口列出；
DEF=live 证据已延期（见 §3）；实际文件均为 `qa/` 下相对路径。

| ID | 勾选 | 证据状态 | 实际证据 / 缺口 |
|----|------|---------|----------------|
| T1 | [x] | ✅ | build.log, failure.log, core-pure.txt, jar-contents.txt, jar-load.log, title-screen.png（超出计划要求） |
| T2 | [x] | 🔁 | 计划 `test-report.html` → 实际 `test-report/`（JUnit 目录）+ corruption-test-output.txt + corrupt-sample.cport |
| T3 | [x] | 🔁 | 计划 `test-report.html` → `test-report/`；failure 输出 `invalid-args-test-output.txt` |
| T4 | [x] | ✅ | cache-tree.txt, online.png, singleplayer.txt, reconnect.log, mixin-log.txt, inspect-capture.txt |
| T5 | [x] | ✅ | info.txt, mtime.txt, readonly.log, clear.txt, persist.txt, session1-tree.txt, live-method.txt |
| T6 | [x] | ⚠️ DEF | `nbtdiff-opened.txt` 缺；live 部分由 T17 containers（`qa/T17/containers/` 12/12 HARNESS-PASS）覆盖；generation-invalidate.txt 存在；`sign.log` 缺（无只读 BE 场景证据）；DEFERRED-live-qa.txt |
| T7 | [x] | ⚠️ | parser-roundtrip.txt, malformed.txt 存在；**`biome-delta.txt`（/fillbiome 场景）缺失**，未见替代文件 |
| T8 | [x] | ⚠️ DEF | 计划 `entities.png`/`maid.log` 缺；live 由 T17 entities（7/7 HARNESS-PASS，`qa/T17/entities/`）+ F3 覆盖；DEFERRED-live-qa.txt |
| T9 | [x] | ⚠️ DEF | `usage.png` 缺；server-log-absence 由 `qa/T17/server-log-absence/`（10/10）live 覆盖；interception-wiring.txt 存在；DEFERRED-live-qa.txt |
| T10 | [x] | ✅ | export-summary.png, empty.txt, strict.txt, strict-refused.png, 产物 .cport, header.txt, live-qa.txt |
| T11 | [x] | 🔁 DEF | 计划 `info.png`/`corrupt.png` → info.txt, corrupt.txt；live 由 T17 info（8/8）覆盖；DEFERRED-live-qa.txt |
| T12 | [x] | ⚠️ DEF | 计划 `create-flow/` 缺；live 由 F3（f3-01~04 截图序列 + REPORT.md）覆盖；naming-clash.txt（name-clash）存在；DEFERRED-live-qa.txt |
| T13 | [x] | ⚠️ DEF | nbtdiff.txt, missing-biome.txt, spawn.txt 存在；**`imported.png`/`relight.txt` 缺**（relight 收敛日志无离线等价物，是真实缺口）；live 由 F3 覆盖；DEFERRED-live-qa.txt |
| T14 | [x] | ⚠️ DEF | backup-tree.txt, rollback.txt（改名自 rollback.png）, flag-conflict.txt 存在；**`disk-full.txt` 缺**，backup-abort.txt 覆盖备份失败中止路径（非磁盘满场景本身）；live 由 T17/T23/T29 等 into-current 子集覆盖；DEFERRED-live-qa.txt |
| T15 | [x] | ⚠️ DEF | 计划 `server-export.cport`/`denied.png`/`cap.txt` 缺；实际 `qa/T17/server-export/server-export.cport` + non-op-and-cap.txt（3/3 HARNESS-PASS）；permissions.txt, test-summary.txt；DEFERRED-live-qa.txt |
| T16 | [x] | ⚠️ DEF | hash-match.txt 存在；`no-partial.png` → no-partial.txt（重启清理场景为 harness 断言）；live 由 T17 streaming（7/7）覆盖；DEFERRED-live-qa.txt |
| T17 | [x] | ✅ | verdict-PASS + 8 主题 live HARNESS-PASS（full-report/ 等）；**modded 测试包（Create 等）断言 (a) 仍延期**（见 DEFERRED-STATUS.md §Still deferred）；`mcp-capability.txt` 缺，回退结论记录于 verdict 本身 |
| T18 | [x] | ✅ | farmtales-report.md + evidence/ 截图集 + nbtdiff.txt + mods-sha256.txt（367 mod 实测 run10） |
| T19 | [x] | ⚠️ | lang-parity.txt（改名自 lang-switch.png）, invalid-config.txt 存在；**配置生效日志（上限 32 拒绝）由 T17 server-export cap 断言覆盖**；DEFERRED-live-qa.txt |
| T20 | [x] | ⚠️ | ci-release.log, doc-audit.txt, doc-audit-failure.txt, jar-check.txt 存在；上传为用户步骤（DEFERRED-STATUS.md 明示，合规） |
| T21 | [x] | ⚠️ DEF | build.log, jar-contents.txt 存在；**verdict-PASS 缺**（Fabric 客户端未起，live 回归暂缓，见矩阵）；sodium.log 缺（Sodium 冲突场景未测）；DEFERRED-live-qa.txt |
| T22 | [x] | ⚠️ DEF | compile-error.txt 存在；verdict-PASS 缺 → 离线 T13/T14 子集证据（qa/T22/t13/, t14/, t19/）+ DEFERRED-STATUS.md；live 回归暂缓 |
| T23 | [x] | ⚠️ DEF | build.log, compile-error-1.19.2-drift.txt（改名自 porting-notes-diff.txt 也另存）, porting-notes-diff.txt, forge-1.19.2-tests/ 离线子集；verdict-PASS 缺 → DEFERRED-STATUS.md |
| T24 | [x] | ⚠️ DEF | batch-edge.txt, javap/ 全套核实记录, neoforge-tests/ 离线子集, docs/era-1.21.md 存在；verdict-PASS 缺 → DEFERRED-STATUS.md（无客户端启动） |
| T25 | [x] | ⚠️ DEF | build.log, forge-javap.txt, notes-amend.txt, forge-tests/ 离线子集；verdict-PASS 缺 → DEFERRED-STATUS.md |
| T26 | [x] | ✅ | verdict-PASS, docs/era-26x.md, jdk25.txt, research/ 生态核实全套；live 客户端启动暂缓（DEFERRED-STATUS.md） |
| T27 | [x] | ✅(部分) | matrix.txt + verdict-forge-26.3-PASS + verdict-fabric-26.3-PASS + 构建日志；failures/ 缺（无失败，合理）；NeoForge 26.3 与 live 启动暂缓（DEFERRED-STATUS.md） |
| T28 | [x] | ✅ | roundtrip-1.14.4/1.16.5/1.17.1.txt（=roundtrip-*）, direct-palette.txt, jdk8.txt；live 启动暂缓（DEFERRED-STATUS.md） |
| T29 | [x] | ⚠️ DEF | java8.txt, build.log, t13/t14/t19 离线子集；verdict-PASS 缺 → DEFERRED-STATUS.md |
| T30 | [x] | ⚠️ DEF | diff-notes.txt, neoforge-1.20.2-issue.txt, 离线子集；verdict-PASS 缺 → DEFERRED-STATUS.md |
| T31 | [x] | ⚠️ DEF | verdict-PASS-fabric + verdict-PASS-forge（=×2）, fabric-api-diff.txt, jar-inspect/；live 启动暂缓 |
| T32 | [x] | ⚠️ DEF | verdict-build.txt（合并替代 ×2）, java16.txt, srg-notes.txt, 离线子集；live 启动暂缓 |
| T33 | [x] | ✅ | roundtrip-PASS, missing-id.txt, 构建日志；live 暂缓 |
| T34 | [x] | ✅ | verdict-PASS, level-dat.txt, flow-sample.cport；live 暂缓 |
| T35 | [x] | ✅ | roundtrip-PASS + roundtrip-1.7.10.txt, nbt-diff.txt；live 暂缓 |
| T36 | [x] | ✅ | verdict-PASS, anvil-legacy.txt；live 暂缓 |
| T37 | [x] | ✅ | docs/compat-matrix.md（29 目标，全部 PASS 或附原因暂缓）+ qa/T37/verdict.txt |
| T38 | [x] | ✅ | qa/T38/doc-audit.txt + audit.mjs；上传为用户步骤 |
| T39 | [x] | ⚠️ DEF | verdict-PASS.md（改名自 verdict-PASS，仅构建门）, batch-gap.txt, 9 目标构建日志；**neoforge-1.20.2 暂缓**（镜像缺 metadata，由 1.20.4 覆盖，settings.gradle 有 opt-in 开关）；live 全部 DEFERRED |
| T40 | [x] | ⚠️ DEF | 计划 4 张 png（pause-dual/return-server/return-save/vanilla-untouched）+ return-missing.txt 全缺；实际 `qa/T17/pause-buttons/`（10/10 HARNESS-PASS，含 t17-pause-imported-world.png）覆盖双按钮与无标记一致路径；**多人重连回跳、单机回原存档、失败恢复场景无 live 证据**；DEFERRED-live-qa.txt |
| F1 | [ ] | — | 本审计（执行后可勾选） |
| F2 | [ ] | — | 未执行（代码质量审查未做） |
| F3 | [x] | ✅ | qa/F3/REPORT.md + run2 nbtdiff 13/13 + 截图 + .cport 产物 |
| F4 | [ ] | — | 未执行（IS-1~IS-11 逐条核对未做；部分缺口已按 F4 规则登记为 F5/F6） |
| F5 | [x] | ✅ | qa/F5/verdict.txt（结构性修复 + 全模块 build 绿）+ sequence-race.txt |
| F6 | [ ] | — | 未执行；1.14.4/1.15.2 捕获解析缺陷在 compat-matrix §3.3 已如实登记为已知缺口 |

## 2. Must-NOT-Have 核对

| 规则 | 判定 | 证据 |
|------|------|------|
| 不做回写（本地→服务器） | **PASS** | 全仓 grep 无向服务器上传区块/写回逻辑；fabric ClientCommandHandler 仅注释引用 ServerboundChatCommandPacket；T17 server-log-absence live 10/10（服务器日志无命令痕迹）；docs/publish 两页均列为不支持 |
| 不做跨整合包导入 | **PASS** | InfoExecutor 指纹不一致仅 `fingerprint_mismatch` 警告（warning），不阻止；qa/T11/info.txt、T17 info 断言；发布页如实声明由 MC 原生提示兜底 |
| 不做配置/主界面 GUI（唯一例外 T40 暂停菜单） | **PASS** | `grep "extends Screen|extends AbstractContainerScreen"` 全仓零命中；无配置 Screen；唯一界面改动 = forge-1.20.1 client/pause/PauseScreenButtons+ReturnToSource（事件改造，lang 键 gui.chunkporter.return_to_source 双语齐备）；各代 ImportExecutor 仅 setScreen(TitleScreen) 导航 |
| 不做绕过视距的欺骗手段 | **PASS** | grep MovePlayer/fake movement 零命中；捕获层全部为服务器主动下发包的旁路记录（T4 mixin 设计 + mixin-log.txt） |
| 不依赖玩法类 mod（豁免 Fabric API） | **PASS** | fabric-1.20.1 fabric.mod.json depends 仅 fabricloader/fabric-api/minecraft/java；各代同模式；发布页如实声明 |
| 不支持 1.13.x | **PASS** | settings.gradle 无 1.13 模块；compat-matrix 标"不支持"；README FAQ + 发布页声明；era 笔记按 DataVersion 拒绝 1.13（era-1.14-1.17.md） |
| 绝不静默覆盖已有世界数据 | **PASS** | IntoCurrentImporter 强制备份 region/entities，备份失败整体拒绝（T14 backup-abort.txt）；新建世界重名自动 -2 后缀（T12 naming-clash.txt） |
| 绝不静默丢数据（预检显式告知） | **PASS** | 未同步容器预检清单 + --strict 拒绝导出（T10 strict.txt/strict-refused.png + T17 containers 断言未开箱列入清单）；宁可多列不漏列谓词有单测 |
| P1 不引入 NeoForge/Fabric | **PASS** | 1.20.1 Forge 独立交付后再横向（git 历史/T21 起）；forge-1.20.1 模块无跨加载器引用 |

## 3. live 证据延期清单（与 docs/compat-matrix.md 口径一致）

- `qa/*/DEFERRED-live-qa.txt`（16 份）：T6, T8, T9, T11, T12, T13, T14, T15, T16, T21, T40
  （注：其中 T6/T8/T9/T11/T15/T16/T40 的 live 验证已由 T17 harness 2026-12-20 实机覆盖，
  T12/T13 由 F3 run2 实机覆盖——DEFERRED 文件本身未撤回，属记录滞后而非缺口。）
- `qa/*/DEFERRED-STATUS.md`（18 份）：T17（仅 modded 测试包断言仍延期）, T20（上传=用户步骤）,
  T22, T23, T24, T25, T26, T27, T28, T29, T30, T31, T32, T33, T34, T35, T36, T39
  —— 即除 1.20.1 Forge 外全部年代的**游戏内回归暂缓**，构建/单测门与离线导出导入证明均 PASS。
- neoforge-1.20.2：环境性暂缓（镜像缺 NeoForge 20.2.93 metadata），由 neoforge-1.20.4 覆盖带内机制。
- 矩阵与 DEFERRED 文件口径一致：未跑的游戏内回归一律标"暂缓"，未冒充 PASS。✔

## 4. 总体判定

**WITH GAPS（有缺口通过）。**

已达成的核心：40 个实现 todo 全部勾选且每个都有可复现的落盘证据（部分为改名文件，逐条映射见 §1）；
Must-NOT-Have 9 条全部 PASS 无一违反；T17/T18/F3 提供 1.20.1 Forge 实机全流程 PASS；
T37 兼容矩阵对 29 个目标诚实标注构建 PASS / live 暂缓。

真实缺口（不掩盖）：
1. **F2、F4、F6 未执行**（F1 之外的最终验证项）：代码质量审查、IS-1~IS-11 逐条核对、
   1.14.4/1.15.2 捕获解析修复均未完成。
2. **除 1.20.1 Forge 外，28 个 loader 目标的游戏内回归全部暂缓**（本机无对应年代启动器；
   原因均已落盘，但"全版本实机验证"的目标未达成）。
3. T40 的多人回跳/单机回存档/失败恢复三个场景、T21 的 Sodium 冲突场景、
   T7 的 /fillbiome 场景、T6 的只读 BE（sign）场景、T14 的磁盘满场景、
   T13 的 relight 收敛日志 —— 计划命名但实际缺失，且无等价替代证据。
4. T17 的 modded 测试包（Create/女仆等）预检断言仅离线覆盖，367 mod 高压实测已由 T18 补上。

建议：缺口 3 按 F4 规则逐条转新 todo 或并入 F3 后续实机批次；缺口 2 维持暂缓记录并随启动器可得性补证。


## 5. 时效补记（2026-12-22 同批次）

本审计与 F2/F4/F6 并行执行，审计时三者的产出尚未落盘（见 §4 缺口 1）。同一批次随后完成：F2（qa/F2/report.md，四项检查全 PASS）、F4（qa/F4/checklist.md，IS-1~IS-9 PROVEN / IS-10~IS-11 DEFERRED / GAP 0）、F6（1.14.4/1.15.2 legacy 线格式修复，qa/F6/ 与 docs/compat-matrix.md §3.3 已更新）。缺口 1 关闭；缺口 2/3/4 维持原样登记。
