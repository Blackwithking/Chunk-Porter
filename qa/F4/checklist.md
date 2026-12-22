# F4 理想状态保真核对（IS-1 ~ IS-11）

日期：2026-12-22。基线：master e843c37。只读核对：plan/`docs/compat-matrix.md`/`docs/fidelity.md`/`qa/`。
判定口径：PROVEN = 证据已落盘且为实机或单测实证；DEFERRED = 按 `docs/compat-matrix.md` 的暂缓口径登记（原因与证据路径在列）；GAP = 既无证据也无已登记暂缓。
注意：部分计划中列出的证据文件名与实际落盘文件名不一致（实际文件存在，见"证据路径"列）；计划文件未改动。

## 逐条核对表

| IS | 证明项 | 计划列的证据 | 实际证据路径 | 判定 | 备注 |
|---|---|---|---|---|---|
| IS-1 纯客户端无 mod 服务器可用 | 连 vanilla 服记录+导出，服务端日志无命令痕迹 | `qa/T9/server-log-absence.log`、`qa/T4/cache-tree.txt` | `qa/T17/server-log-absence/{client-summary.txt,client-latest.log,server-latest.log}`（HARNESS-PASS 10/10，服务端日志无命令痕迹）、`qa/T4/cache-tree.txt`、`qa/T4/singleplayer.txt`、`qa/T9/interception-wiring.txt` | **PROVEN** | T9 计划路径文件不存在，实机证据由 T17 主题脚本落盘（1.20.1 Forge live） |
| IS-2 记录模式持久缓存 | 跨会话缓存存活、新盖旧、cache info/clear | `qa/T5/info.txt` | `qa/T5/{info.txt,persist.txt,mtime.txt,clear.txt,readonly.log,session1-tree.txt}`、`qa/F3/client-summary.txt`（cache info 实机输出） | **PROVEN** | 只读降级、跨会话、新盖旧均落盘 |
| IS-3 保真度引导（预检+strict） | 开箱前后导出 NBT 对比 + strict 拒绝 | `qa/T6/nbtdiff-opened.txt`、`qa/T10/export-summary.png` | `qa/T10/{strict.txt,strict-refused.png,empty.txt}`、`qa/T6/generation-invalidate.txt`（基线代失效两场景）、`qa/T17/containers/`（HARNESS-PASS 12/12，live 开箱前后） | **PROVEN** | 计划路径 `T6/nbtdiff-opened.txt` 不存在；T6 live 证据按 `qa/T6/DEFERRED-live-qa.txt` 后移，由 T17 containers 主题 live 覆盖 |
| IS-4 保真度分级诚实 | nbtdiff 各环节 + README 分级表审核 | `qa/T13/nbtdiff.txt`、`qa/T20/doc-audit.txt` | `qa/T13/nbtdiff.txt`、`qa/T20/doc-audit.txt`（保真度表逐行 PASS）、`docs/fidelity.md`（逐类边界）、`qa/F3/nbtdiff.txt` | **PROVEN** | 实体"仅实时捕获/玩家永不导出/预检不覆盖实体"三条边界均已文档化并被 doc-audit 核对 |
| IS-5 一键新建世界导入 | 创建流程截图序列 + 语义 diff | `qa/T12/create-flow/`、`qa/T13/nbtdiff.txt` | `qa/F3/REPORT.md` + `qa/F3/{f3-01..04-*.png,nbtdiff.txt,client-summary.txt}`（run2 一条命令离开会话→新建世界→导入→重导 diff，277↔277 区块全等）、`qa/T12/naming-clash.txt`、`qa/T13/nbtdiff.txt`、`qa/T13/spawn.txt` | **PROVEN** | 计划路径 `T12/create-flow/` 不存在（T12 live 延期，`qa/T12/DEFERRED-live-qa.txt`）；F3 run2 实机覆盖同一流程。nbtdiff 差异全部为活世界 tick 运行态字段，区块集合全等 |
| IS-6 mod 方块/实体完整搬运 | Create/抽屉/女仆合成包 + 367 mod 高压回归 | `qa/T17/full-report/`、`qa/T18/farmtales-report.md` | `qa/T17/verdict-PASS`（8 主题 live PASS）、`qa/T17/full-report/`、`qa/T18/farmtales-report.md`、`qa/F3/nbtdiff.txt`（Create 机器 BE 字段在导入世界存活并 ticking） | **PROVEN** | T17 modded 预检断言 (a) 由 core `PreflightRules` 单测 + T18 覆盖（见 T17/DEFERRED-STATUS §1） |
| IS-7 范围语法与上限 | 几何单测 + 服务端上限拒绝 | `qa/T3/test-report.html`、`qa/T15/cap.txt` | `qa/T3/test-report/html,xml`、`qa/T15/test-summary.txt`（含 `ExportCapTest`）、`qa/T17/server-export/non-op-and-cap.txt`（live：非 OP 拒绝 + 101×101 超默认 4096 上限拒绝，PASS） | **PROVEN** | 计划路径 `T3/test-report.html`、`qa/T15/cap.txt` 不存在；实测文件为 `test-report/` 目录与 T17/server-export 下 live 记录 |
| IS-8 覆盖前自动备份 | 备份树 + 回滚验证 + 磁盘满中止 | `qa/T14/backup-tree.txt`、`qa/T14/rollback.png` | `qa/T14/{backup-tree.txt,rollback.txt,backup-abort.txt,flag-conflict.txt,placement.txt}` | **PROVEN** | 计划路径 `rollback.png`、`disk-full.txt` 不存在；实际回滚验证为 `rollback.txt`，备份失败中止为 `backup-abort.txt` |
| IS-9 服务端增强 | OP2 权限 + 大范围导出 + 流式哈希一致 | `qa/T15/server-export.cport`、`qa/T16/hash-match.txt` | `qa/T17/server-export/{server-summary.txt,server-export.cport,non-op-and-cap.txt}`（live：OP 导出未加载区块、权限拒绝、超上限）、`qa/T16/{hash-match.txt,no-partial.txt}`、`qa/T17/streaming/`（HARNESS-PASS 7/7） | **PROVEN** | 计划路径 `qa/T15/server-export.cport`、`qa/T15/denied.png`、`qa/T16/no-partial.png` 不存在；实机证据在 `qa/T17/server-export/` 与 `qa/T16/no-partial.txt` |
| IS-10 全版本发布件 | 兼容矩阵 + 发布页审计 | `docs/compat-matrix.md`、`qa/T37/` | `docs/compat-matrix.md`、`qa/T37/verdict.txt`、`qa/T38/doc-audit.txt`、各带 `qa/T2x/verdict*`/`DEFERRED-STATUS.md` | **DEFERRED** | 29 目标中 28 个游戏内回归按矩阵 §3.1 暂缓（仅 1.20.1 Forge live PASS）；neoforge-1.20.2 构建暂缓（镜像缺 metadata）；1.14.4/1.15.2 有开放缺口 **F6**（修复中）；实际上传发布为用户步骤（T38）。构建门与离线导出导入证明全绿 |
| IS-11 暂停菜单回到来源 | 双按钮截图 + 多人/单机双场景回跳 + 无标记原版一致 | `qa/T40/pause-dual.png`、`qa/T40/return-server.png` | `qa/T17/pause-buttons/`（HARNESS-PASS 10/10：双按钮布局+导入世界截图 live）、`qa/T40/{plan.txt,DEFERRED-live-qa.txt}` + `qa/T40/test-report`（布局/回跳路径单测） | **DEFERRED** | 按钮布局与双按钮替换已 live 证明；**点击"回到服务器或存档"后的实际回跳（多人/单机）与失败恢复、无标记世界原版对比截图未实机执行**——完整序列已在 `qa/T40/DEFERRED-live-qa.txt` 登记待跑。T17 DEFERRED-STATUS §2 同口径 |

## 汇总

- PROVEN：9（IS-1、2、3、4、5、6、7、8、9）
- DEFERRED：2（IS-10、IS-11）
- GAP：0（无未登记的功能性缺口）

## 已知开放项（非 F4 新发现，均有登记）

1. **F6（开放/修复中）**：1.14.4/1.15.2 捕获解析缺口（维度窗口 + 跨 long 线格式）。`docs/compat-matrix.md` §3、计划 F6 条目。IS-10 判定的组成部分；修复前这两个目标的实时导出不得标 PASS。
2. **F5（已修复，commit d258f0b，`qa/F5/verdict.txt`）**：delta 并发乱序已结构性修复，实机确认并入 T37 后续 1.20.1 live 批次。
3. **游戏内回归全局暂缓（IS-10）**：本机 MCP 仅驱动 1.20.1 Forge SRG 运行时，其余 28 目标按矩阵 §3.1 登记。

## Deferred evidence ledger（暂缓证据台账）

| 暂缓项 | 影响的 IS | 登记位置 | 备注 |
|---|---|---|---|
| 28 个非 1.20.1-Forge 目标游戏内回归 | IS-10 | `docs/compat-matrix.md` §3.1、各带 `qa/Txx/DEFERRED-STATUS.md` | 构建门与离线证明均 PASS |
| neoforge-1.20.2 构建 | IS-10 | `qa/T39/DEFERRED-STATUS.md` §2 | 镜像缺 module metadata，由 neoforge-1.20.4 覆盖同带机制 |
| 1.14.4/1.15.2 实时捕获解析 | IS-10 | `docs/compat-matrix.md` §3.3、计划 F6（修复中） | 修复前不得标实时导出可用 |
| T40 回跳实机（多人/单机点击、失败恢复、无标记对照截图） | IS-11 | `qa/T40/DEFERRED-live-qa.txt`、`qa/T17/DEFERRED-STATUS.md` §2 | 序列已写好待 MCP 空闲 |
| F5 修复的实机复跑 | （IS-2/IS-10 质量） | `qa/F5/verdict.txt` | 结构性修复 + 全模块 build 绿；live 确认并入 T37 批次 |
| T18 modded live 预检断言 (a) | IS-6 | `qa/T17/DEFERRED-STATUS.md` §1 | 由 core PreflightRules 单测 + T18 367-mod 回归覆盖 |
| 实际 Modrinth/CurseForge 上传 | IS-10 | `qa/T38/doc-audit.txt`、计划 T38 | 用户凭据步骤，物料已审计 |

## New gap candidates（仅列未被 F1/F2/F4/F6 覆盖的候选）

1. **证据文件名与计划清单漂移（低严重度，流程性问题）**：约 10 个计划列出的证据路径不存在，但对应内容均以不同文件名落盘（`T6/nbtdiff-opened.txt`→T17/containers、`T12/create-flow/`→F3 截图序列、`T14/rollback.png`→rollback.txt、`T14/disk-full.txt`→backup-abort.txt、`T15/cap.txt`/`server-export.cport`→T17/server-export/、`T3/test-report.html`→test-report/ 目录、`T16/no-partial.png`→no-partial.txt、`T9/server-log-absence.log`→T17/server-log-absence/）。建议 F1 合规审计时在台账中登记实际路径映射，不构成功能缺口。
2. **T17 pause-buttons 主题未覆盖点击回跳**（与 IS-11 暂缓同一登记，已在 T17/DEFERRED-STATUS §2 与 qa/T40/DEFERRED-live-qa.txt——列出仅为完整性，不重复登记）。
3. 其余无新发现：F3 nbtdiff 的 41 条语义差异全部归因为活世界 tick 运行态字段（Create 机器进度等），非保真缺口。
