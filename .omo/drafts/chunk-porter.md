# Draft: chunk-porter（Chunk Porter 计划草稿）

## 状态
- status: plan-written（计划已完成：.omo/plans/chunk-porter.md，39 实现 todo + F1~F4；已过 Metis 差距分析并修复；附录 A 已填入 26.x 研究报告；结构自检通过。Phase 4 交付问题已向用户提出，等待"开工 or 高精度复审"的选择）
- intent: clear（/grilling 面试模式 ON）
- review_required: false（用户未要求高精度复审——Phase 4 已把"先跑高精度复审再开工"作为选项提供）
- plan_path: .omo/plans/chunk-porter.md

## 计划阶段记录
- Metis 差距分析（bg_df750f03）：15 条发现（5 BLOCKER + 10 NOTE），全部按最小修复并入计划：
  1. 版本矩阵静默缩水 → Scope 增加目标版本枚举表 + 新增 T39（1.20.2~1.20.6 带，含批量区块包路径）
  2. T28/T33 旧格式事实错误 → 修正（1.14~1.17 本就有 per-section 调色板；1.12.2 模组环境必含 Add 数组，golden 样本强制）
  3. --to-origin 无实现 → T13/T14 补齐验收与互斥实测
  4. core Java 8 兼容决策后置 → 前移至 T1（core 自始 --release 8 编译）
  5. F3 手工 QA 矛盾 → 重定义为 agent 执行（mcp + nbtdiff），用户目视冒烟降为可选
  6~15（NOTE）：T8 排除玩家实体、T6 预检谓词"宁可多列不漏列"+快照跨会话持久化、IS-1/T4 补单机场景、T5 cache clear 验收、fidelity.md 归属 T8 + T20 双查审计、发布上传标注为用户步骤（凭据）、T33 构建隔离（独立 Gradle）、T17/T18 mcp 托管实例回退、T10 strict 措辞修正、T26 锁定 26.3 稳定带 + JDK 25 前置安装。
- 26.x 研究（bg_543f086e，5m07s）：报告全文要点已写入计划附录 A（版本方案/加载器/去混淆映射/区块格式变更/格局/API/unverified 清单）。
- 结构自检：39 条实现行全部 `- [ ] N.` 顶格 + 各含 Recommended task executor category（39/39）；F1~F4 在 Final verification wave 顶格；TL;DR 为首个 `##` 标题；模板标头顺序保持。
- 高精度双审：**用户已要求（2026-12-15），round 1 已发车**。
  - round_id: hr1-chunk-porter-20261215；plan_path: .omo/plans/chunk-porter.md（40 实现 todo + F1~F4）
  - lanes: momus（launch hr1-momus-01）+ 独立 Oracle（launch hr1-oracle-01），并行后台
  - **偏差声明**: 本规划会话无 shell 工具，无法执行 artifact_hash_check（SHA-256）——按契约的 digest 绑定不可计算，改为"字面路径 + round_id + launch_id + 会话回执"绑定，该偏差已如实告知两名审查员并记录于此；契约其余条款（first_action 精确读、禁止替代文件、回执、收敛上限）全部照常执行。
  - 用户要求：最终报告通俗易懂数、不夹黑话。
  - 状态: **round 2 完成 → 修复已应用 → round 3 已发车**
  - **Round 1 收敛台账**（blocker 账本已冻结，round 2 只验证修复与回归）：
    - 判决：Momus = CHANGES_REQUESTED（2 BLOCKER + 7 NOTE）；Oracle = CHANGES_REQUESTED（12 BLOCKER）。
    - BLOCKER 修复记录（14 项，全部以最小编辑落入计划）：
      1. Fabric API vs 零依赖 → Must-NOT-Have/IS-10/Must-have 豁免条款 + T21 fabric.mod.json 声明依赖。
      2. F4 漏 IS-11 → 改为 IS-1~IS-11。
      3. T4 区块包入口错误 → handleLevelChunkWithLight + ClientboundLevelChunkWithLightPacket + 增量 hook（BlockUpdate/SectionBlocksUpdate/BlockEntityData）。
      4. 缓存缺解码上下文/Windows 冒号/单机混桶 → 版本化 envelope（外层全字段+注册表快照+有序增量日志）+ Windows 安全编码 + manifest + 单机按存档名分桶。
      5. 仅记整包会导出旧状态 → 基线+有序增量，T7 重放至最终状态。
      6. T6 containerId 映射不可能 → 客户端交互关联 + 槽位归属过滤 + 位置未知标记 + strict 拒绝。
      7. T14 运行时改写 region 危险 → 保存退出→等 I/O→备份→离线改写→重开事务流程。
      8. 实体分区三端错误 → T15 读 EntitySectionStorage；T13 拆写 entities/ region；T14 备份 region+entities。
      9. canonical 字段不足 → DataVersion/刻/结构引用保留清单 + FormatVersion 协商 + biome 粒度扩展位。
      10. biome 数字回写错误 + relight 假设 → 字符串调色板直写 + 显式全量重算（isLightOn=false + 收敛完成条件）。
      11. T12 创建链不完整/生命周期矛盾 → WorldLoader/PackRepository/WorldStem 复用原版链 + 四阶段生命周期（创建后保持未加载）。
      12. T33/T35 元数据语义缺失 → ID+Add+Data→{Name,Properties} 经 IBlockState 展开 + legacy 物品可逆表示 + 1.7.10 年代专属映射 + golden 覆盖方向/子类型/耐久。
      13. T24/T39 批量包循环依赖 → T24 自行实现批量包路径，T39 复用。
      14. T16 kill 后半成品不可达 → .part 临时文件 + 原子改名 + 启动清理。
    - NOTE 修复记录（9 项）：T39 三处覆盖缺口（执行策略/验收表/GAP/T37 依赖补 23/25/39）；1.20.2 NeoForge mcp 回退；JDK 8 前置安装（本机仅 JRE 8）；T40 补 Depends 13；T19 补 Depends 16；执行策略 T7 依赖行补 T2；T3 笔误 (x1>z2)→(x1>x2 或 z1>z2)；铺开任务 failure QA 补实（T23/T30/T31/T32/T35/T36）；T12 软时序"≤2 秒"删除。
  - 状态: **✅ 双审收敛完成（round 4 双 APPROVE，共 4 轮，未触上限）**
  - **Round 4 结果**：Momus = **APPROVE**（4 项修复全 CLOSED、无回归、无新发现，session ses_d85c22f9effeTaxhoE31y7UT1I，launch hr4-momus-01）；Oracle = **APPROVE**（#3/N4/N5/relight 全 CLOSED、无回归、无新 blocker，session ses_d85c21ec1ffe1XeLJHfhRcBQ1l，launch hr4-oracle-01，仅 1 条明确标注"不构成修改理由"的可选建议）。
  - **双审总账**：4 轮共修复 22 个硬伤（R1:14 → R2:5 → R3:3 → R4 收敛）+ 全部 NOTE；两位审查员最终无条件批准；回执齐全（双方 echo/round/launch/session 记录在案）。唯一偏差：本会话无 shell 工具，全程以"字面路径 + 轮次 + 启动号 + 会话回执"替代 SHA-256 文件指纹绑定（每轮 intake 契约中均已披露）。
  - **计划定稿**：.omo/plans/chunk-porter.md（40 实现 todo + F1~F4），已可交付执行。
  - **Round 3 → 4 修复记录**（4 处最小编辑）：
    1. [Oracle #3 + Momus NOTE] biome 增量端到端链路补齐：T5 枚举 → "block/section/BE/biome"；T7 重放枚举同补 + 明确 ChunksBiomes 容器替换按序应用；T7 QA 新增"仅 /fillbiome 无新整包"场景（`qa/T7/biome-delta.txt`）。
    2. [Oracle N4] T40 failure QA 与新生命周期对齐：失败 → 明确报错并**重新打开刚保存的导入世界**，断言连接/加载前旧集成服务端已完全关闭。
    3. [Oracle N5] T6 generation 失效条件补第四触发：同坐标收到可能改变容器内容的 BE 增量（handleBlockEntityData）→ 快照失效；QA 补"开箱后收到较新 BE 增量"第二场景。
    4. [Momus NOTE] T13 QA 补放行前 isLightOn 全部翻真的日志断言（`qa/T13/relight.txt`）。
  - Round 4：round_id=hr4-chunk-porter-20261215；lanes: momus（launch hr4-momus-01）+ oracle（launch hr4-oracle-01）；验证范围 = 上述 4 项修复 + 回归；历史账本全部冻结。
  - **Round 2 → 3 修复记录**（全部最小编辑）：
    1. [Oracle #3] T4 增量 hook 补 `handleChunksBiomes`（`ClientboundChunksBiomesPacket`——/fillbiome 不发新整包改 biome）。
    2. [Oracle #8 + Momus 措辞 NOTE] 光照生命周期重写：离线置 `isLightOn=false`；光照引擎不能离线运行——T12 之 ④ 集成服务端启动后、玩家进入前持票据等待重算收敛（`isLightOn` 全部翻真）再放行；T13 验收改为"放行时全部翻真"。
    3. [Oracle N1] T6 容器快照绑定基线代（generation）：重连/新基线/方块增量替换即失效，strict 只认最新基线后的打开快照，历史快照降为带时间戳参考；新增失效 QA。
    4. [Oracle N2] T40 事件总线改正：`MinecraftForge.EVENT_BUS`（非 mod 总线）。
    5. [Oracle N3] T40 回跳先保存并完全关闭当前导入世界再连接/换档；失败恢复 = 明确报错 + 重新打开刚保存的导入世界。
    6. [Momus NOTE] JDK 8 安装前移至 T28（Wave 7 首个 Java 8 目标），T33/T35 改为引用。
  - Round 3：round_id=hr3-chunk-porter-20261215；lanes: momus（launch hr3-momus-01）+ oracle（launch hr3-oracle-01）；验证范围 = 上述 6 项修复 + 回归；旧账本维持冻结闭合状态。
- slug: chunk-porter
- 工作目录: F:\vibecode事情\MC模组\Chunk Porter（空仓库，绿地项目）
- 注: 本会话无 shell 工具，无法运行 scaffold-plan.mjs，按其模板手工维护本草稿。

## 项目一句话
MC Java 版模组「Chunk Porter」：用指令把指定范围的区块一比一复制导出到本地新建创造存档，用于建筑设计/蓝图。支持其他 mod 方块/实体搬运。目标：全版本（1.7.10→最新）全加载器覆盖，一次性详细规划，分期执行。

## 已定决策（全部轮次汇总）

### 形态与部署
- D1 纯客户端为核心模式（服务端非必须）；服务端增强 = 任意范围直读硬盘 + 流式推送（+v2 同seed生成）。
- D3 双模式殊途同归到同一 `.cport` 文件与同一导入流程；客户端增强与客户端功能同一 jar 按侧激活。
- D12 权限: 服务端导出命令 OP2；纯客户端命令无权限门槛（注册为客户端本地命令，服务器无感知）。

### 导出（纯客户端）
- D9 圈选导出 + 记录模式都要: 记录层拦截区块包，磁盘写穿缓存，按"服务器地址+维度"分桶，跨会话持久，新版本覆盖旧版本，可手动清空。
- D14 **保真度引导（用户提出）**: 导出前预检——检测"可能含内容但本次会话未同步"的容器类方块实体（箱子/桶/机器等），聊天栏列出坐标（warn 默认，`--strict` 模式拒绝导出直至打开）；玩家手动打开后重新导出，容器内容从开包数据合并进缓存。实体无"打开"等价物，保持尽力重建 + 文档说明。
- D11 实体全带除玩家；可配置过滤器 v2。
- 范围语法 D7: 半径 + 矩形对角（方块坐标，向外取整到区块）；只导当前维度。

### 导出（服务端增强）
- 64×64 区块默认上限可配置；数据 100% 保真。

### 导入
- D5 默认自动新建创造+平坦世界（生成器可配置）+ 导入当前世界入口；覆盖前自动备份 region。
- D6 默认原坐标，归零可选；出生点=范围中心最高方块上方。
- D4 只导入当前整合包实例，不做跨整合包；mod 列表指纹仅作警告。

### 版本矩阵
- D2 **全版本覆盖 1.7.10→最新**（用户 Round 3 坚持 (b)：一次性出全版本详细计划，不切分期计划文档）。
- 执行/里程碑顺序仍为 P1 1.20.1 Forge → P2 现代核心(1.18~1.20.1 双加载器 + 1.20.2+/1.21.x/26.x 三加载器) → P3 1.14~1.17.1 → P4 1.12.2 → P5 1.7.10；1.13.x 放弃。
- 年代技术要点: 1.7.10~1.12.2 仅 Forge/Java8/MCP/数字ID+FML注册表(客户端持 ID↔名称映射，导出转换)；1.14~1.17 字符串ID/旧高度/Forge+Fabric；1.18~1.20.1 新区块格式；1.20.2+ 三加载器/Java21。

### 模型演进
- v1: 纯客户端核心（圈选+记录+保真引导）+ 服务端增强（大范围导出）。
- v2: 同seed生成（种子+生成参数→客户端重建自然地形→只传被修改区块，服务端做"重新生成对比"哈希）+ 实体过滤器配置。
- 回写（本地→服务器）: 用户明确**不需要**，不做。

### 分发与工程
- D8/D13: MIT；Modrinth + CurseForge；zh_cn + en_us；GitHub；mod id `chunkporter`，名 Chunk Porter；零运行时依赖。
- D19 测试: minecraft-mod-mcp 本地起服+客户端自动回归；样本 = FarmingTales ForgeⅡ（367 mod 高压实测）+ 5~10 mod 最小合成包。
- `.cport` = gzip NBT 自定义容器（格式版本、来源 MC 版本、mod 指纹、范围元数据 + 逐区块数据）。
- **D20（2026-12-15 用户追加）**: import 进入新存档后，ESC 暂停菜单底部"保存并退出游戏"按钮宽度减半放右半，左半新增"回到服务器或存档"——点击返回导出前的服务器或原存档。实现为 T40；来源标记（服务器地址/原存档名）由 T12 在断开前捕获、持久化于新世界 level.dat，无标记世界界面保持原版。
- **D21（2026-12-15 用户追加，两轮候选后定案）**: import 新建存档统一命名，不叫原版"新的世界"。最终规则：**`chunk_porter <来源> <x>,<z> <yyyyMMdd-HHmm>`**（前缀 = mod id，语言中立；来源复用 D20 标记；x,z=范围中心方块坐标；非法字符替换 `_`；`--name` 可覆盖；重名 → `-2` 后缀）。命名讨论候选池（沙盘/临摹/切片/写生/取景/测绘/复刻/搬运/CP蓝图）已弃。已写入 T12 与 IS-5。

## 1.13.x 放弃依据（用户质询，已详细答复）
- 时间线: 2018-07 1.13 发布（史上最大内部重构·扁平化）→ Forge 移植拖延至 2019 才出 beta（Forge 25.0），官方弃疗直接跳 1.14，1.13.2-forge-25.0.223 从未脱离 beta → 第三方加载器 Rift（asiekabeta 作）短暂撑起小生态，随 Fabric（1.14 起）崛起于 2019 年死亡，作者弃坑社区解散 → Fabric 从 1.14 才开始，无 1.13 版本。
- 生态: 1.12.2（黄金版本）与 1.14.4（复兴）之间，几乎所有 mod 作者集体跳过 1.13；1.13 的 mod 数量只有邻版本零头；无任何成规模整合包。
- 对本 mod 的含义: 无可用加载器（Rift 死、Forge beta 崩）、无真实用户、无真实整合包可验证"mod 方块完整搬运"核心需求；且 1.13 处于旧→新区块格式过渡期，调试成本最高。
- 结论: 生态上无意义、技术上可日后补（形态近 1.14 年代，前提是先有能用的 1.13 加载器——不存在）。放弃范围仅 1.13/1.13.1/1.13.2，不影响 1.12.2 与 1.14 覆盖。

## 待计划阶段研究的点
- 26.x（新版本号方案）的 NeoForge/Forge/Fabric 现状与 API 稳定性。
- 各年代的映射/构建链（MCP stable、ForgeGradle 老/新、Fabric Loom、NeoGradle/ModDevGradle）版本锁定。
- 1.7.10/1.12.2 客户端拦截区块包与 ID 映射捕获的具体 hook 点。

## 面试记录
- Round 1: Q1–Q8 答（纯客户端核心/全版本/同实例/a+b/原坐标/半径+矩形/发布MIT）。
- Round 2: Q9 全覆盖坚持 / Q10 双模式 / Q11 双传输 / Q12 同seed含义确认 / Q13 推荐 / Q14 同意 / Q15 默认全同意。
- Round 3 (2026-12-15): Q16 保真度引导（用户改进方案）/ Q17 **b：一次性全版本详细计划** / Q18 不需要回写 / Q19 同意。
- frontier 已空 → 共识总结已呈报，等待确认与批准。
