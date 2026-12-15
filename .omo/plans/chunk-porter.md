# chunk-porter - Work Plan

## TL;DR (For humans)

Chunk Porter：一个 Minecraft Java 版模组，用指令把玩家周围的区块（含其他 mod 的方块/实体）一比一导出为 `.cport` 文件，再一键导入到本地新建的创造存档，用于建筑设计/蓝图。两种模式：**纯客户端模式**（服务器无需装任何东西，靠记录模式缓存服务器发来的区块）与**服务端增强模式**（装上后可直读硬盘导出任意范围，100% 保真）。按用户裁决，本计划**一次性详细规划全部版本矩阵**：1.20.1（P1，立即服务你现有的整合包）→ 现代核心横向（1.18~1.20.1 双加载器、1.20.2~1.20.6 与 1.21.x/26.x 三加载器）→ 1.14~1.17.1 → 1.12.2 → 1.7.10；唯一例外 1.13.x（无活加载器、无生态，已向用户论证并确认放弃）。执行按里程碑顺序推进，P1 先行。

- **你将得到**：40 个实现任务 + 4 项最终验证，覆盖从空仓库到全部年代轨道发布件的完整路径。
- **为什么是这个方案**：canonical 中间格式（1.18 风格区块 NBT）+ 各年代适配器，是让"全版本"从 4 套独立 mod 变成 1 个核心 + N 个薄适配层的唯一架构。
- **不做什么**：回写（本地→服务器）、跨整合包导入、GUI、1.13.x、任何绕过服务器视距的欺骗手段、运行时依赖其他玩法类 mod（Fabric 目标仅声明 Fabric API 标准库）。
- **规模**：XL（多会话、架构级工作；40 个实现 todo，其中 1 个 ultrabrain、9 个 deep）。
- **风险**：程序化新建世界（Mojang 无公开 API）与老年代构建链是两大硬骨头；纯客户端模式对方块实体/实体的保真度受协议物理限制（已与用户达成"尽力而为 + 预检引导"的共识）。
- **关键决策**：全部来自三轮用户拷问（见 .omo/drafts/chunk-porter.md 决策账本），无一暗设。

## Scope

### Affected user and ideal state

受影响用户：
1. **玩家/建筑师（主要用户 = 开发者本人 + 发布后的社区用户）**：在服务器/单机游玩时希望把周边建筑搬进本地创造存档做设计。今天无任何工具（空仓库）；之后用 `/chunkporter` 完成导出→导入全流程。
2. **服主（服务端增强场景）**：装上同一 jar 后可以 OP 权限给玩家导出大范围、100% 保真的区块。

理想状态（IS 行，验收与 QA 见 `## Success criteria`）：

- IS-1 纯客户端模式在**任意未安装 mod 的服务器或单机会话**可用：客户端本地命令，服务器完全无感知（单机 = 集成服务端同样发区块包，被同一记录层捕获）。
- IS-2 记录模式：后台缓存服务器发来的区块数据，跨会话持久、按"服务器地址+维度"分桶、新版本覆盖旧版本、可手动清空——玩家跑图后可导出远大于单次视距的范围。
- IS-3 保真度引导：导出前预检，列出"可能含内容但本次会话未同步"的容器类方块实体坐标；玩家手动打开后重新导出即捕获内容；`--strict` 模式拒绝导出直至打开。
- IS-4 保真度分级诚实可用：方块本体客户端模式 100%；方块实体/实体客户端模式尽力而为（同步可达部分），服务端增强 100%；发布页如实注明。
- IS-5 导入一键完成：自动新建创造模式平坦世界（生成器可配置），统一命名 `chunk_porter <来源> <x>,<z> <yyyyMMdd-HHmm>`（`--name` 可覆盖），原坐标摆放（归零可选），出生点在范围中心最高方块上方。
- IS-6 同整合包的 mod 方块/实体完整搬运（Create 机器、抽屉内容、车万女仆等实测通过）。
- IS-7 范围语法：半径 + 矩形对角（方块坐标，向外取整到区块），服务端模式默认 64×64 区块上限可配置。
- IS-8 导入已有世界时，被覆盖 region 文件自动备份，绝不静默丢数据。
- IS-9 服务端增强：OP2 权限、直读硬盘任意范围、流式推送到玩家客户端落盘为同一 `.cport`。
- IS-10 全版本发布件：1.7.10→最新（除 1.13.x）全加载器，MIT、zh_cn+en_us、Modrinth+CurseForge、零玩法类运行时依赖（仅 Fabric 目标声明 Fabric API 标准库依赖并如实标注）。
- IS-11 导入完成进入新存档后，ESC 暂停菜单底部变为双按钮：右半 = 半宽"保存并退出游戏"（行为与原版一致），左半 = 新增"回到服务器或存档"（回跳到导出前所在的服务器或原存档）；无来源标记的世界（正常新建/打开）暂停界面与原版完全一致。

差距（GAP 行）：今天仓库为空（仅 .git/.codegraph），上述 IS-1~IS-11 全部不存在。差距按任务逐一关闭：IS-1←T4/T9/T10、IS-2←T5、IS-3←T6/T10、IS-4←T7/T8/T15/T20、IS-5←T12/T13、IS-6←T17/T18、IS-7←T3/T10/T15、IS-8←T14、IS-9←T15/T16、IS-10←T19~T39、IS-11←T12/T40。

### Must have

- 纯客户端核心：记录缓存层、圈选导出（半径/矩形）、保真度预检、`.cport` 导出。
- 导入引擎：自动新建创造平坦世界（可配置 void/原版生成器）、原坐标默认 + `--to-origin` 可选、已有世界导入 + region 自动备份。
- 服务端增强（同一 jar）：OP2 导出命令、64×64 默认上限（可配置）、流式传输、100% 保真。
- 暂停菜单双按钮（D20 用户追加）：import 进入的新世界 ESC 界面，"保存并退出游戏"半宽靠右 + 新增"回到服务器或存档"靠左；来源标记持久化于 level.dat，可回跳原服务器或原存档；无标记世界界面保持原版。
- canonical 中间格式 `.cport`（gzip NBT 容器）+ 各年代适配器（详见 Verification/Todos）。
- 版本矩阵（**目标版本枚举表**——"全版本覆盖"的落地定义：全部年代带默认交付、带内代表版本先行；带内其余小版本 = 同带构建配置追加目标，在 T37 兼容矩阵列为"按需扩展"，**不静默缺席**）：
  - P1：1.20.1（Forge）
  - P2a：1.18.2、1.19.2（Forge+Fabric）
  - P2b：1.20.2、1.20.4、1.20.6（Forge+NeoForge+Fabric，NeoForge 自 1.20.2 分家；T39）
  - P2c：1.21.1（Forge+NeoForge+Fabric）+ 26.x（26.2/26.3 稳定带，26.4 依附录 A 判定）
  - P3：1.14.4、1.15.2（Forge）、1.16.5、1.17.1（Forge+Fabric）
  - P4：1.12.2（Forge）
  - P5：1.7.10（Forge）
  - 带内其余小版本（1.19.4、1.21.4、1.21.11 等）：同带构建配置追加，机制在 T37 矩阵备好，默认不逐一发布——理由：带内区块格式与 API 面相同，代表版本覆盖带内全部机制；用户点名任一小版本时可低成本追加。
- 工程：MIT LICENSE、zh_cn+en_us、GitHub Actions、Modrinth+CurseForge 发布、零玩法类运行时依赖（Fabric 目标在 fabric.mod.json 与发布页声明 Fabric API 必需依赖）、Forge TOML 配置（客户端+服务端）。
- 测试：minecraft-mod-mcp 本地起服+客户端自动回归；最小合成包（5~10 mod）+ FarmingTales ForgeⅡ（367 mod 高压实测）。

### Must NOT have

- 不做回写（本地→服务器搬运）——用户明确拒绝。
- 不做跨整合包导入——只导入当前整合包实例；mod 列表指纹仅作警告（MC 原生缺失注册表提示兜底）。
- 不做配置/主界面 GUI——v1 仅命令行交互（**唯一例外**：D20 用户追加的暂停菜单双按钮，见 T40；不因此扩展任何设置界面）。
- 不做任何绕过服务器视距的欺骗手段（假移动包/资源包探测等）——纯客户端模式只记录服务器主动发送的数据。
- 不依赖任何**玩法/内容类**运行时 mod（WorldEdit/Create 等）；唯一豁免 = Fabric API（Fabric 生态的准官方标准库，客户端命令/网络注册必需）——Fabric 目标必须在 fabric.mod.json 与发布页如实声明该依赖。
- 不支持 1.13.x（Forge 25 烂尾 + Rift 已死 + 无生态，已向用户论证）。
- 绝不静默覆盖已有世界数据——必须先备份 region。
- 绝不静默丢数据——预检发现未同步容器必须显式告知玩家。
- P1（1.20.1）不引入 NeoForge/Fabric 代码——避免范围蔓延，P2 再横向铺开。

## Verification strategy

测试策略：核心纯 Java 模块（编解码/几何/ID 映射）**测试先行**（JUnit）；Minecraft 集成面**测试后置 + agent 执行的 QA**（游戏内自动化回归），每个 todo 都有 happy + failure 两路 QA，全部零人工介入。

- 单元层：`gradlew :core:test`——.cport 编解码 roundtrip、损坏文件拒绝、几何边界（负坐标/跨象限/零半径）、数字 ID↔名称映射。
- 集成层（P1 及各年代首个目标必须，其余目标抽检）：
  1. minecraft-mod-mcp `launch_server`（vanilla 或 forge）+ `launch_minecraft`（客户端带本 mod + 测试整合包）自动起环境；
  2. 游戏内用 `minecraft-mod-mcp_execute_command` 放置测试方块/实体（Create 机器、箱子+物品、女仆等）；
  3. 执行 `/chunkporter export` → 校验 `.cport` 落盘 → 新建客户端实例执行 `/chunkporter import` → `screenshot` + NBT 比对；
  4. 证据路径：`qa/<todo编号>/`（截图、导出文件、golden NBT diff 报告、日志摘录）。
- NBT 比对：`tools/nbtdiff`（本仓库自带的小型比对工具，见 T17）对"源区块 NBT vs 导入后区块 NBT"做语义 diff（忽略光照/时间戳字段），方块实体与实体逐字段比对。
- 每个 todo 的验收标准全部 agent 可执行；证据必须落到 `qa/` 目录，不许以"跑过了"口述交差。

## Execution strategy

按波次执行（ulw-execute 的 phase 粒度 = Wave；每个 phase 独立 worktree）：

- **Wave 0（地基）**：T1 仓库脚手架 → T2 .cport 规范+编解码 → T3 几何模块。串行依赖：T1→T2/T3（T2、T3 可并行）。
- **Wave 1（记录层）**：T4 区块包捕获（整包+增量 hook）→ T5 磁盘缓存、T7 字节→canonical 解析器（依赖 T2/T4）；T6 容器内容捕获（依赖 T1/T4 的 mixin 基建）；T8 实体快照（独立可并行）。
- **Wave 2（导出命令）**：T9 客户端命令框架 → T10 导出流水线（依赖 T2/T3/T5/T6/T7）；T11 info/cache 子命令（依赖 T9）。
- **Wave 3（导入）**：T12 程序化新建世界【ultrabrain，最难单点】；T13 导入引擎（依赖 T2/T7/T12）；T14 into-current 导入（依赖 T13）；T40 暂停菜单双按钮（依赖 T12 的来源标记与回跳路径）。
- **Wave 4（服务端增强）**：T15 服务端导出（依赖 T2/T3）；T16 流式传输（依赖 T9/T10/T15）。
- **Wave 5（P1 质量与发布）**：T17 自动回归工具链（依赖 T10/T13）→ T18 FarmingTales 高压实测 → T19 i18n+配置 → T20 发布工程。**P1 里程碑：`v1.0.0+1.20.1-forge` 发版。**
- **Wave 6（P2 现代横向）**：T21 Fabric 1.20.1 → T22 1.18.2 带 → T23 1.19.2 带 → T24 1.21 带研究与首个目标【deep，含批量区块包记录路径的实现】→ T25 1.21.1 铺开 → T26 26.x 带研究与首个目标【deep，依据附录 A 研究报告】→ T27 26.x 铺开 → T39 1.20.2~1.20.6 带（本波最后，复用 T24 批量包路径）。
- **Wave 7（P3 旧扁平化时代）**：T28 旧格式适配层【deep】→ T29~T32 逐版本铺开（1.14.4 → 1.15.2 → 1.16.5 → 1.17.1）。
- **Wave 8（P4 1.12.2）**：T33 适配层+构建链【deep】→ T34 导入侧【deep】。
- **Wave 9（P5 1.7.10）**：T35 适配层+构建链【deep】→ T36 导入侧【deep】。
- **Wave 10（全期收尾）**：T37 跨年代回归矩阵 → T38 文档与发布页 → F 波次。

并行规则：同一 Wave 内无共享文件/无读写依赖的 todo 可并行派发（如 Wave 0 的 T2∥T3、Wave 1 的 T5∥T6∥T8）；共享同一模块（core/adapter）的 todo 串行。年代带内的"铺开"todo 都是薄适配层——第一个目标（deep）承担全部发现成本，铺开项是机械移植（quick/unspecified-low）。

## Todos

### Wave 0 — 地基

- [ ] 1. 仓库脚手架与 1.20.1 Forge 构建链
  - References: 复用基线 `F:\vibecode事情\MC模组\哆啦A的道具\gradle.properties`（minecraft_version=1.20.1、forge_version=47.3.0、official mappings、JDK 17、chinaMirrors=true）；Gradle 多项目结构：`core/`（纯 Java，零 MC 依赖）、`forge-1.20.1/`（加载器胶水）、`tools/`（QA 工具）；`build.gradle` + `settings.gradle` + `gradle.properties` + `src/main/resources/META-INF/mods.toml`（modid=chunkporter，name=Chunk Porter，MIT）；`.gitignore`；`LICENSE`（MIT，作者与旧项目一致）；GitHub Actions `.github/workflows/build.yml`（gradlew build，JDK 17）。
  - Acceptance: `gradlew build` 成功并产出 `forge-1.20.1/build/libs/chunkporter-<ver>.jar`；jar 可被 PCL/官方启动器的 1.20.1 Forge 实例加载（mods 目录放入后游戏启动无崩溃）；core 模块不 import 任何 net.minecraft 类（用 grep 验证 `grep -r "net.minecraft" core/src` 零命中）；**core 模块自始以 `--release 8` 编译**（Java 8 字节码 + 纯标准库——P3~P5 的 Java 8 运行时可直接复用 core，Java 25 运行时亦向后兼容，避免 P3 阶段返工；此决策由差距分析前移至此）。
  - QA (happy): 全新克隆后 `gradlew build` 通过，日志存 `qa/T1/build.log`；QA (failure): 故意在 mods.toml 写错 modid → 构建或加载失败被 CI/启动日志捕获，证据 `qa/T1/failure.log`。
  - Commit: `chore: scaffold multi-project repo with 1.20.1 forge build chain`
  - Recommended task executor category: unspecified-high — 多文件工程结构，一次性搭好。

- [ ] 2. .cport 规范与 canonical 区块格式编解码器（core 模块）
  - References: 规范文档 `docs/cport-format.md`（本任务产出并评审）；容器结构（gzip NBT，root compound "CPort"）：`FormatVersion:int=1`、`SourceMC`、`SourceLoader`、`ModFingerprint`（排序 modid@version 列表的 SHA-256）、`Dim`、`RangeMode:radius|rect`、范围整型字段、`CoordMode:original|origin`、`Chunks:list<Compound>` 每项 `{X:int, Z:int, Data:Compound}`。canonical 区块格式 = **1.18 风格 Anvil 区块 NBT**：`sections[{Y, block_states:{palette:[{Name,Properties}], data:[]}, biomes:{palette:[namespaced string]}}]`、`block_entities`、`Entities`（统一实体列表，1.17+ 目标由导入端拆写到实体分区）、`Heightmaps`、`Status`（统一写 `minecraft:full`）、**`DataVersion` 与方块刻/流体刻/结构引用等全部持久化字段按"保留清单"透传——只剥离光照等明确可重算项**（服务端 100% 保真的前提）；生物群系在 canonical 内一律为 namespaced 字符串调色板（消除数字 ID 注册表顺序陷阱），**biome 容器粒度与字段集带 `FormatVersion` 协商**（4×4×4 单元为默认，为 26.4 逐方块粒度等未来格式预留扩展位），光照字段一律剥离（目标世界重算）。
  - Acceptance: core 模块 `CPortWriter/CPortReader` 完成；JUnit：roundtrip（构造含 3 个区块、2 种生物群系、1 个方块实体的容器→写→读→逐字段相等）；损坏文件（截断 gzip、错误 FormatVersion、chunks 列表缺失）读取时抛 `CPortFormatException` 而非半途返回；`gradlew :core:test` 全绿。
  - QA (happy): `qa/T2/test-report.html`（JUnit 报告）；QA (failure): 损坏样本 `qa/T2/corrupt-sample.cport` 被拒绝的测试输出。
  - Commit: `feat(core): cport container codec and canonical chunk format`
  - Recommended task executor category: unspecified-high — 独立序列化设计+实现+测试。
  - Depends: 1

- [ ] 3. 范围几何与解析模块（core 模块）
  - References: `core/src/.../geometry/`：`RadiusSpec(centerChunkX, centerChunkZ, r)`（正方形边长 2r+1 区块）；`RectSpec(x1,z1,x2,z2)`（方块坐标对角，**向外取整**到完整区块：min=floor(min/16), max=floor(max/16)，含边界）；`RangeSpec.enumChunks()` → 有序 `ChunkPos` 集合；`RangeSpec.missingChunks(loadedSet)` 差集表示。
  - Acceptance: JUnit 覆盖：零半径（1 区块）、r=8（17×17=289 区块）、负坐标矩形、跨象限矩形、对角点顺序无关（(x1>x2 或 z1>z2) 自动归一化）、边界方块坐标恰好落在区块边界（包含该区块）。`gradlew :core:test` 全绿。
  - QA (happy): `qa/T3/test-report.html`；QA (failure): 非法参数（负半径、反转后仍非法的坐标）抛 `IllegalArgumentException` 的测试输出。
  - Commit: `feat(core): range geometry and parsing`
  - Recommended task executor category: unspecified-low — 单模块纯逻辑+测试。
  - Depends: 1

### Wave 1 — 记录层（1.20.1 客户端）

- [ ] 4. 区块包拦截 mixin（Forge 1.20.1）
  - References: mixin `@Inject(method="handleLevelChunkWithLight", at=@At("HEAD"))` 于 `net.minecraft.client.multiplayer.ClientPacketListener`——1.20.1 常规整区块数据经 **`ClientboundLevelChunkWithLightPacket`** 进入客户端（`handleLevelChunk`/`ClientboundLevelChunkPacket` 不承载该路径，禁止用错入口），捕获外层全部字段：ChunkPos、`ClientboundLevelChunkPacketData` 原始缓冲字节、heightmaps NBT、方块实体 NBT 列表，连同**收包时刻的方块状态/biome 数字 ID→名称注册表快照**（跨会话解码上下文，交 T5 持久化）；**增量 hook**：同样旁路记录 `handleBlockUpdate`（`ClientboundBlockUpdatePacket`）、`handleSectionBlocksUpdate`（`ClientboundSectionBlocksUpdatePacket`）、`handleBlockEntityData`（`ClientboundBlockEntityDataPacket`）、`handleChunksBiomes`（`ClientboundChunksBiomesPacket`——1.20.1 `/fillbiome` 等会在不发新整包的情况下改已记录区块的生物群系，不捕获则导出旧 biome），按到达顺序作为该区块的增量日志（整包基线 + 有序增量，防止导出旧状态）。禁止修改任何原方法行为（纯旁路记录）。mixin json 注册于 `forge-1.20.1/src/main/resources/`；各年代区块包入口类名漂移记录入 `docs/porting-notes.md`。
  - Acceptance: 加入 FarmingTales ForgeⅡ 客户端后连接任意服务器，缓存目录出现按"服务器+维度"分桶的区块条目；原版行为零变化（游戏正常渲染/交互）；`run/logs/latest.log` 无 mixin 失败记录。
  - QA (happy): mcp 起服（minecraft-mod-mcp_launch_server）+ 客户端进服走动 30 秒，`qa/T4/cache-tree.txt`（目录树）+ 截图 `qa/T4/online.png`；**单机会话场景**（mcp 起纯客户端开单机世界，集成服务端发包路径同样被记录）`qa/T4/singleplayer.txt`；QA (failure): 服务器无该 mod、客户端断线重连场景下缓存不崩溃（`qa/T4/reconnect.log`）。
  - Commit: `feat(recording): chunk packet capture mixin`
  - Recommended task executor category: unspecified-high — mixin+字节捕获的集成件。
  - Depends: 1

- [ ] 5. 磁盘缓存仓库（core 模块 + Forge 端桥）
  - References: 缓存根目录默认 `.minecraft/chunkporter/cache/`（TOML 可配置）；分桶键 = **来源标识+维度**（多人 = 服务器地址；单机 = 该存档目录名——不同单机存档绝不混桶）；目录与文件名用 **Windows 安全编码**（`:` 等非法字符替换 + `manifest.json` 记录原始键↔编码键映射，双向可查）；条目 = 每 ChunkPos 一个 gzip 小文件，内容为**版本化缓存 envelope**：整包基线外层全字段（区块数据字节/heightmaps/方块实体 NBT）+ **收包时刻的方块状态/biome ID→名称注册表快照**（旧缓存不依赖"当前会话"注册表即可正确解码）+ 有序增量日志（T4 的 block/section/BE/biome 增量按序追加，含序号）+ 来源信息 + 时间戳；同位置收到新整包 = 新基线并清空该区块旧增量；跨会话持久；磁盘剩余 <1GB 时聊天栏警告；`/chunkporter cache clear` 与 `cache info` 由 T9 命令框架接线。
  - Acceptance: 重复收到同区块（重新进入区域）时文件被覆盖且时间戳更新；重启游戏后缓存仍在；`cache info` 输出桶数/条目数/占用空间；`cache clear` 执行后缓存目录清空且 `info` 显示 0 条目。
  - QA (happy): `qa/T5/info.txt` + 前后两次 `mtime` 对比；QA (failure): 缓存目录设为只读 → mod 降级为"仅本次会话内存缓存"并在日志警告，游戏不崩溃（`qa/T5/readonly.log`）。
  - Commit: `feat(recording): disk cache repository`
  - Recommended task executor category: unspecified-high
  - Depends: 4

- [ ] 6. 容器内容捕获与"已同步"标记（保真度引导数据源）
  - References: mixin `ClientPacketListener#handleContainerContent`（`ClientboundContainerSetContentPacket`）与 `handleContainerSetSlot`；**containerId→方块实体坐标映射用客户端交互关联**（`ClientboundOpenScreenPacket` 不携带坐标——以玩家最近一次右键/交互命中的方块位置（客户端本地 hit result 可得）关联随后打开的菜单；关联不上的菜单标记"位置未知"，绝不猜测合并）；物品快照只取**属于目标方块实体的槽位**（按 Slot 容器归属过滤，玩家背包槽排除）；按 BE 坐标缓存"该容器已同步完整内容"标记与物品快照，**标记与快照随 T5 缓存落盘持久化**（同"来源+维度+坐标"键），但**绑定基线代（generation）**：仅在对应整包基线代内有效——重连/新会话、同位置收到新整包基线、该坐标方块被增量更新替换、**或同坐标收到可能改变容器内容的 BE 增量（`handleBlockEntityData`）**时，旧标记与快照**立即失效**回到"未同步"；`--strict` 只接受"最新基线之后实际打开获得"的快照，失效历史快照仅在非 strict 模式作带时间戳参考提示，绝不冒充当前内容；快照供 T10 导出时合并进 canonical 的 `block_entities` NBT（对有 `Items` 字段的 BE）。**预检判定谓词：宁可多列不漏列**——凡"类型注册了菜单（MenuProvider）或其更新 NBT 携带物品类字段"的未同步 BE 全部列入预检清单；位置未知或内容不可验证的 modded BE 同样列入并标注"不可验证"（`--strict` 对其拒绝导出）；无菜单且无同步数据的 modded BE（内容本来不可达）不列入，边界记录于 `docs/fidelity.md`。
  - Acceptance: 打开一个含物品的箱子后导出，canonical NBT 中该箱子 `Items` 与实际一致；未打开的箱子在预检清单中出现且导出 NBT 无 `Items`（或为空）。
  - QA (happy): 测试服放 2 箱子（一开一不开）→ 导出 → `qa/T6/nbtdiff-opened.txt` 显示已开箱 `Items` 完整；QA (failure): 只读 BE（如告示牌）触发同路径不得崩溃（`qa/T6/sign.log`）；重连/新基线后旧快照失效 → 预检重新列出该容器且 strict 拒绝（`qa/T6/generation-invalidate.txt`）；开箱后同坐标收到较新 BE 数据增量 → 快照失效、strict 拒绝直至重开（同一证据文件内第二场景）。
  - Commit: `feat(recording): container content capture and preflight marks`
  - Recommended task executor category: unspecified-high
  - Depends: 4

- [ ] 7. 区块包字节 → canonical 解析器（core 模块）
  - References: 输入 = T5 缓存 envelope（基线字节 + 注册表快照 + 有序增量日志）；解析 1.20.1 区块包线格式：每 section 的 block states（调色板+位打包数据）、biomes 调色板、heightmaps NBT、block_entities NBT；生物群系与方块状态数字 ID 经 **envelope 内嵌的收包时刻注册表快照**（非"当前会话"注册表——跨会话/换服缓存仍正确解码）归一化为 namespaced 字符串与 {Name,Properties}；增量日志在解析后**按序重放**（block/section/BE/biome 更新应用到中间态——`ClientboundChunksBiomesPacket` 的整区块生物群系容器替换按序应用）得到最终区块状态；输出 = T2 的 canonical `Data` Compound。
  - Acceptance: 对已知固定种子生成的测试区块，解析出的 block_states 调色板与 Anvil 磁盘 NBT（用 NBT Explorer 式工具导出的 golden 样本）语义一致；golden 样本入 `core/src/test/resources/golden/`。
  - QA (happy): `qa/T7/parser-roundtrip.txt`（golden diff 为空）+ **仅 `/fillbiome` 改生物群系、不发新整包**的场景 → 导出 biome 为新值（`qa/T7/biome-delta.txt`）；QA (failure): 伪造缺 section 的字节流 → 抛 `CPortFormatException`，不产出半截 canonical（`qa/T7/malformed.txt`）。
  - Commit: `feat(core): packet-bytes to canonical chunk parser`
  - Recommended task executor category: deep — 位打包线格式解析，正确性靠不变量推理。
  - Depends: 2, 4

- [ ] 8. 客户端实体快照重建器
  - References: 导出时枚举 `ClientLevel` 内处于范围内的实体，**排除全部玩家实体（`instanceof Player`，含导出者本人与其他在线玩家）**；尽力重建保存 NBT：类型（Registry 名）、位置/朝向/速度、已同步 EntityData（血量、装备、自定义名、栓绳、鞍等可达字段）、载具内乘客关系（Passengers 字段按所见重建）；不可达字段接受默认值。
  - Acceptance: 导入后实体出现在原位、类型/朝向/名称正确；玩家实体绝不出现在导出与导入世界；**`docs/fidelity.md` 为本 todo 交付物**：逐类列出可达/不可达字段，并写明"历史会话记录区域的实体不会被导出（实体仅实时捕获）"与预检不覆盖实体的边界。
  - QA (happy): 测试服放置盔甲架+命名猪+拴绳羊（并安排一个在线玩家站在范围内）→ 导出导入 → 截图 `qa/T8/entities.png` + NBT 比对（**断言玩家实体缺失**）；QA (failure): mod 实体（车万女仆）字段大量不可达时导出不崩溃，仅缺字段（`qa/T8/maid.log`）。
  - Commit: `feat(recording): client entity snapshot reconstruction`
  - Recommended task executor category: deep — 保真度边界判断与 NBT 重建策略。
  - Depends: 2

### Wave 2 — 导出命令（1.20.1 客户端）

- [ ] 9. 客户端本地命令框架（Forge 1.20.1 无原生 client command）
  - References: 监听 Forge `ClientChatEvent`（`forge-1.20.1` 事件总线的客户端侧事件），拦截 `/chunkporter` 前缀并取消上行（服务器零感知）；内置参数解析器（子命令：export/cache/info/import/preflight 路由到各实现类）；usage 文案 zh_cn/en_us；不实现 Tab 补全（v1 文档化）。
  - Acceptance: 在无 mod 服务器输入 `/chunkporter cache info` 仅本地生效，服务器日志无该命令记录；未知子命令回 usage。
  - QA (happy): `qa/T9/server-log-absence.log`（服务端 latest.log 无该命令痕迹）；QA (failure): 空 `/chunkporter` 回 usage 截图 `qa/T9/usage.png`。
  - Commit: `feat(client): local command framework`
  - Recommended task executor category: unspecified-low
  - Depends: 1

- [ ] 10. 导出流水线（export 子命令）
  - References: 流程 = T3 解析范围 → 从 T5 缓存取范围内区块（缺块清单列出到聊天栏并计入摘要）→ T7 解析为 canonical（**基线+增量重放至最终状态**）→ T6 容器内容合并（已同步者写 `Items`；位置未知者按预检提示跳过合并）→ T8 实体合并进 `Entities` → mod 列表指纹写入 → T2 写 `.cport` 至 `.minecraft/chunkporter/exports/`（默认名 `cport-<dim 编码后>-<yyyyMMdd-HHmmss>.cport`——**dim 含冒号需 Windows 安全编码**，`--name` 可改）；预检 = 未同步容器坐标清单（聊天栏逐条 + 总数），`--strict` 时任一未同步即拒绝导出；导出完成摘要（区块数/缺块数/未同步容器数/文件路径/大小）。
  - Acceptance: 半径/矩形两种语法各导出一次成功；`--strict` 在有未同步容器时**拒绝导出：不产出 .cport 且聊天栏出现可被日志检索的拒绝消息**，打开容器后重导成功；缺块场景列清单；当范围∩历史会话缓存非空时，导出摘要必须包含"范围含历史会话记录区域：实体将不包含"的提示。
  - QA (happy): `qa/T10/export-summary.png` + 产物文件入 `qa/T10/`；QA (failure): 空缓存直接导出 → 明确报"无已记录区块"而非产出空文件（`qa/T10/empty.txt`）。
  - Commit: `feat(client): export pipeline with preflight`
  - Recommended task executor category: unspecified-high
  - Depends: 2, 3, 5, 6, 7, 8, 9

- [ ] 11. info 子命令与文件校验工具
  - References: `/chunkporter info <file>`：读 `.cport` 头，显示来源 MC 版本/加载器/维度/范围/区块数/指纹；指纹与当前实例 mod 列表比对不一致时**聊天栏黄色警告**（不阻止——跨整合包由 MC 原生提示兜底，用户已裁决）；损坏文件给出明确错误。
  - Acceptance: 对 T10 产物 info 输出全部字段；手工截断的文件报 `CPortFormatException`。
  - QA (happy): `qa/T11/info.png`；QA (failure): `qa/T11/corrupt.png`。
  - Commit: `feat(client): info subcommand`
  - Recommended task executor category: quick
  - Depends: 9, 10

### Wave 3 — 导入（1.20.1 单机）

- [ ] 12. 程序化新建世界（本计划最难单点）
  - References: Forge 1.20.1 无公开"创建世界"API，走内部路径（官方映射下可直接引用），**四阶段生命周期**：①关闭来源会话（多人断开/单机保存退出）→ ②**复用原版创建链**（`WorldLoader` + `PackRepository` + `WorldStem`/`PrimaryLevelData` 构造——**不手搓 level.dat**；`LevelSettings` = 创造模式 + 世界名按统一命名规则 **`chunk_porter <来源> <x>,<z> <yyyyMMdd-HHmm>`**——D21：前缀 = mod id，语言中立；来源 = D20 已捕获的服务器名或源存档名；x,z = 范围中心方块坐标（原坐标模式下标明该区域在源世界的位置）；Windows 非法字符 `\/:*?"<>|` 替换为 `_`；`/chunkporter import <file> --name <名>` 可整体覆盖；`WorldGenSettings` 默认 `minecraft:flat` 超平坦，TOML 可配置 `the_void`/`normal`，随机种子）**创建目标世界目录但保持未加载** → ③T13 在未加载状态下写 region/entities → ④`Minecraft#doWorldLoad` 启动集成服务端加载世界——**客户端玩家进入前**先为全部导入区块保持加载票据、等待 light engine 完成重算（策略见 T13），再放行进入。访问受限成员用 Access Transformer（`accesstransformer.cfg`），禁止 mixin 破坏逻辑，仅开放可见性。**来源标记捕获（D20 用户追加）**：断开/退出当前会话之前，捕获回跳目标——多人 = `Minecraft#getCurrentServer()` 的名称与地址，单机 = 当前存档目录名——写入新世界 `level.dat` 的 ForgeData（mod 命名空间，供 T40）。
  - Acceptance: 从一个已打开的单机世界执行 `/chunkporter import <file>` → 自动保存退出 → 过渡期间无崩溃 → 新世界自动进入，游戏模式为创造、超平坦、世界名正确；崩溃为零。
  - QA (happy): mcp 客户端录屏/截图序列 `qa/T12/create-flow/`；QA (failure): 目标世界名已存在 → 自动加 `-2` 后缀而非覆盖（`qa/T12/name-clash.txt`）。
  - Commit: `feat(import): programmatic world creation`
  - Recommended task executor category: ultrabrain — 一个必须整体解决的硬问题（内部 API 探路+回退路径设计）。
  - Depends: 2

- [ ] 13. 导入引擎（canonical → 目标世界 region 落盘）
  - References: 世界未加载时（T12 四阶段之 ③）离线写 region：`net.minecraft.world.level.chunk.storage.RegionFile` 按 canonical 重建 1.20.1 Anvil 区块 NBT（sections 调色板重建、**生物群系直接写 namespaced 字符串调色板——目标注册表仅用于解析校验，不写数字 ID**、`Status=minecraft:full`、DataVersion 写目标版本值、Heightmaps/方块刻/流体刻/结构引用等按 T2 保留清单透传、光照字段剥离）；**实体不进区块 NBT——1.17+ 实体存于独立 `entities/` region，canonical 的统一 `Entities` 列表在此拆写为对应实体分区条目**；写完设置世界出生点 = 范围中心柱最高非空气方块上方（`LevelData#setSpawn`）；`--to-origin` 参数：把范围中心整体平移到新世界原点附近（平移量 = 使范围中心区块 ≈ (0,0)，`CoordMode` 写 `origin`；区块 X/Z、方块实体坐标、实体 Pos、计划刻坐标随平移），出生点随平移；光照策略：离线写入时统一置 `isLightOn=false`（光照字段剥离）；**光照引擎依赖已加载的 ServerLevel/ChunkMap，不能在离线阶段运行**——由 T12 之 ④ 在集成服务端启动后、玩家进入前，为全部导入区块保持加载票据并等待 light engine 重算收敛（`isLightOn` 全部翻真），再放行进入；失败明确报错不进入。
  - Acceptance: 导入后进入世界：范围内方块/生物群系/方块实体与源一致（`tools/nbtdiff` 语义 diff 为空或仅白名单字段差异）；进入游戏前光照重算已完成（放行时 `isLightOn` 全部翻真）；出生点位置正确；`--to-origin` 导入一次：区块中心位于原点附近且相对坐标 nbtdiff 语义全等。
  - QA (happy): `qa/T13/nbtdiff.txt` + 截图 `qa/T13/imported.png` + 放行前 `isLightOn` 全部翻真的日志断言（`qa/T13/relight.txt`）；QA (failure): 目标注册表缺失某生物群系（构造缺失场景）→ 明确报错列出缺失名称，不产出损坏区块（`qa/T13/missing-biome.txt`）。
  - Commit: `feat(import): canonical to region writer`
  - Recommended task executor category: unspecified-high
  - Depends: 7, 12

- [ ] 14. into-current 导入与 region 自动备份
  - References: `/chunkporter import <file> --into-current [--at <x> <z>]`（`--at` 与 `--to-origin` 互斥规则文档化并实测：同时给出时明确报错）；**事务流程（绝不在活动 ChunkMap 下旁路改写——卸载区块不等于 I/O 已完成）**：保存并退出当前世界 → 等待区块 I/O 完全落盘（关闭存档访问）→ 备份将被覆盖的 `region/` 与 `entities/` 相关文件到 `<world>/region-backup-<yyyyMMdd-HHmmss>/`（备份失败则整体拒绝导入）→ 离线改写（区块与实体分区分别处理，同 T13）→ 重新打开世界；回滚 = 把备份目录复制回去（方块与实体分别可回滚）。
  - Acceptance: 在已有世界上导入后原建筑保留区无损坏；备份目录含覆盖前的 region 与 entities 副本且可用（复制回去即回滚）。
  - QA (happy): `qa/T14/backup-tree.txt` + 回滚验证 `qa/T14/rollback.png`；QA (failure): 磁盘满导致备份失败 → 导入中止且无 region 被改动（`qa/T14/disk-full.txt`）；`--at` 与 `--to-origin` 同时给出 → 明确报错（`qa/T14/flag-conflict.txt`）。
  - Commit: `feat(import): into-current with mandatory region backup`
  - Recommended task executor category: unspecified-high
  - Depends: 13

- [ ] 40. 导入完成后的暂停菜单"回到服务器或存档"双按钮（D20 用户追加）
  - References: Forge 1.20.1 客户端 `ScreenEvent.Init.Post`（**Forge 游戏事件总线 `MinecraftForge.EVENT_BUS`**——该界面事件不在 mod 总线，按错误总线注册会完全不触发）过滤 `net.minecraft.client.gui.screens.PauseScreen`：当世界 level.dat ForgeData 携带 T12 写入的来源标记时，移除原"保存并退出"按钮（`event#removeWidget`），以**原按钮矩形为基准左右均分**——右半 = 半宽"保存并退出游戏"（行为与原版完全一致：保存并退回主菜单），左半 = 新按钮 lang 键 `gui.chunkporter.return_to_source`（zh_cn"回到服务器或存档"，en_us "Return to Server or World"）。无标记世界不触碰界面（与原版逐像素一致）。回跳执行（**先保存并完全关闭当前导入世界**——绝不带活动集成服务器直接换连接）：服务器标记 → 保存退出 → `ConnectScreen.connect`（1.20.1 签名按官方映射核对）重建 ServerData 发起连接；单机标记 → 保存退出 → 复用 T12 的程序化世界加载路径打开原存档；**失败恢复**：回跳失败时明确报错，并用同一加载路径重新打开刚保存的导入世界，禁止停留在半连接状态。lang 键并入 T19 双语文案。
  - Acceptance: import 进入新世界后 ESC：两个等宽按钮精确填满原退出按钮矩形，右半文案/行为与原版一致；点左半——多人场景返回原服务器（重连后位置为断开时位置），单机场景重新打开原存档；两种回跳前当前导入世界均被保存并完全关闭；无标记世界暂停界面与原版完全一致。
  - QA (happy): `qa/T40/pause-dual.png`（双按钮截图）+ `qa/T40/return-server.png`（回跳成功）+ `qa/T40/return-save.png`（单机回原存档）+ `qa/T40/vanilla-untouched.png`（无标记世界原版对比）；QA (failure): 标记指向已删除/不可达的存档或服务器 → 明确报错并**重新打开刚保存的导入世界**（无半连接、无崩溃；并断言连接/加载尝试前旧集成服务端已完全关闭）（`qa/T40/return-missing.txt`）。
  - Commit: `feat(client): pause screen return-to-source dual buttons`
  - Recommended task executor category: unspecified-high — GUI 事件改造 + 双回跳路径（服务器重连/单机重载）。
  - Depends: 12, 13

### Wave 4 — 服务端增强（1.20.1 Forge）

- [ ] 15. 服务端导出命令（OP2、直读硬盘、100% 保真）
  - References: 注册到服务端命令树 `/chunkporter export radius <r>` 与 `rect ...`（`requires(src -> src.hasPermission(2))`）；范围上限读 server TOML（默认 64×64 区块，超限明确报错提示当前上限与配置键名）；对范围内区块用 `ServerLevel` 强制加载并 `ChunkSerializer.write`（1.20.1 官方类——方块/方块实体/计划刻全量 NBT）；**实体不在其中——1.17+ 实体存于独立分区，须从 `EntitySectionStorage`（`entities/` region）读取范围内全部实体（含未加载区块的实体）合并进 canonical 的统一 `Entities` 列表**；canonical 化（生物群系归一化同 T7）后走 T2 写文件。100% 保真 = 区块 NBT + 实体分区两者齐全。
  - Acceptance: 未加载区块（远离玩家）也可导出且内容完整；非 OP 玩家执行提示无权限；超上限报错文案正确。
  - QA (happy): mcp 起服（`launch_server` forge）+ OP 执行导出 → `qa/T15/server-export.cport`；QA (failure): 非 OP 执行 `qa/T15/denied.png`；超限 `qa/T15/cap.txt`。
  - Commit: `feat(server): op2 disk-export command`
  - Recommended task executor category: unspecified-high
  - Depends: 2, 3

- [ ] 16. 服务端→客户端流式传输通道
  - References: Forge 1.20.1 `SimpleChannel` 自定义 payload；文件分帧（每帧 ≤32KB 原始字节，gzip 由外层格式统一处理）；协议 = header 帧（文件名/总帧数/SHA-256）→ data 帧 → end 帧；客户端帧写入**带传输 ID 的 `.part` 临时文件**（exports 下 tmp 子目录），收齐且 SHA-256 校验通过后**原子改名**为最终 `.cport`；**客户端启动时清理遗留 `.part`**（进程被 kill 后无人清理的兜底）；窗口式流控（8 帧在途，ack 后续发）；中断/校验失败 → 删除 `.part` 并提示重试（v1 不做断点续传，文档化）；完成后聊天栏提示可直接 `import`。
  - Acceptance: 100MB 级 .cport 在本地回环与真实联机（mcp 起服）下完整传输，SHA-256 一致；玩家中途断线 → 无半成品残留。
  - QA (happy): `qa/T16/hash-match.txt`；QA (failure): 传输中途 kill 客户端 → **重启后** `qa/T16/no-partial.png`（启动清理生效，exports 目录无 `.part` 残留与半文件）。
  - Commit: `feat(server): chunked streaming to client`
  - Recommended task executor category: unspecified-high
  - Depends: 9, 10, 15

### Wave 5 — P1 质量与发布（1.20.1 Forge 里程碑）

- [ ] 17. 最小合成包自动回归工具链
  - References: `tools/nbtdiff`（Java 小工具：两个 .cport / 两个 region NBT 的语义 diff，白名单字段：光照、随机 display 时间类）；`qa/harness/`：mcp 脚本序列 = 起服（forge 1.20.1 + 测试 mod 集：Create、StorageDrawers、车万女仆、waystones、vanilla）→ 客户端进服 → 放置：Create 机器+在制品、抽屉+物品、女仆、命名生物、物品展示框 → `/chunkporter export radius 4` → 断开 → `/chunkporter import` → nbtdiff 比对源/目标。脚本输出 PASS/FAIL 判定文件。**附加断言**：(a) 未打开过的 Create 机器必须出现在预检清单（"有菜单"谓词命中，验证 modded BE 不漏列）；(b) 先探测 mcp 驱动自定义实例目录的能力，若 mcp 仅支持其托管实例，则把测试 mod 集复制进 mcp 托管实例执行（此回退策略同时供 T18 使用，结论记录 `qa/T17/mcp-capability.txt`）。
  - Acceptance: 全链路脚本一次运行产出 `qa/T17/verdict-PASS`，比对报告方块实体 `Items`、实体类型/位置全等；预检断言 (a) 通过。
  - QA (happy): `qa/T17/full-report/`；QA (failure): 人为在导出前移动一个方块 → diff 正确捕获差异（验证比对器灵敏度，`qa/T17/diff-detect.txt`）。
  - Commit: `test: automated export/import regression harness`
  - Recommended task executor category: unspecified-high
  - Depends: 10, 13

- [ ] 18. FarmingTales ForgeⅡ 高压实测（367 mod 真实环境）
  - References: 测试对象 `F:\vibecode事情\农场物语私活\.minecraft\versions\FarmingTales_ForgeⅡ v1.5.2fix2`（复制为隔离测试实例，禁止直接污染原存档）；流程 = 备份该实例 mods/config 到新实例 → 加入本 mod → 单机存档 test1 复制为 QA 存档 → 对 test1 中真实建筑区域导出半径 8 → import → nbtdiff + 截图比对（KubeJS/CustomSkinLoader 等兼容性观察项写入报告）；**执行通道回退**：若 mcp 无法启动该实例路径，则把 FarmingTales 的 mods/config 整体复制进 mcp 托管实例（367 个 jar 可整体复制）驱动同一流程，二选一通道均可作为证据。
  - Acceptance: 在 367 mod 环境下全流程无崩溃；Create/女仆/抽屉等核心 mod 方块实体在导入世界正常渲染与打开；崩溃日志零新增。
  - QA (happy): `qa/T18/farmtales-report.md` + 截图集；QA (failure): 发现崩溃 → 最小复现 + 归因记录（`qa/T18/crash/`），修复后复测通过才关闭本条。
  - Commit: `test: high-pressure farmtales QA pass`
  - Recommended task executor category: unspecified-high
  - Depends: 17

- [ ] 19. i18n、TOML 配置与 mods.toml 完善
  - References: `assets/chunkporter/lang/zh_cn.json` + `en_us.json`（全部命令文案/警告/摘要）；ForgeConfigSpec：client（缓存目录、最低磁盘余量阈值 1GB、默认世界生成器 flat、preflight 默认非 strict）、common/server（范围上限 64、流控窗口 8、帧大小 32KB）；mods.toml 描述/作者/协议链接/logo 占位。
  - Acceptance: 中英语言切换后所有文案正确；改配置后行为跟随（上限改 32 → 服务端导出按 32 拒绝）。
  - QA (happy): `qa/T19/lang-switch.png` + 配置生效日志；QA (failure): 配置值非法（负数）→ 启动时回退默认并警告（`qa/T19/invalid-config.txt`）。
  - Commit: `feat: i18n, toml config, metadata`
  - Recommended task executor category: quick
  - Depends: 10, 15, 16

- [ ] 20. P1 发布工程
  - References: `README.md`（含**保真度分级表**：纯客户端 vs 服务端增强，逐列诚实声明，引用 `docs/fidelity.md`）；`RELEASE_CHECKLIST.md`（沿用旧项目 `F:\vibecode事情\MC模组\哆啦A的道具\RELEASE_CHECKLIST.md` 模式）；GitHub Actions release workflow（tag 触发，双 jar 附件：client 通用 jar 即同一 jar）；Modrinth + CurseForge 条目文案（双语）与版本范围声明 `1.20.1`；版本号 `1.0.0+1.20.1-forge`。
  - Acceptance: CI 在 tag 上产出 release 资产；清单每项可勾选执行；README 与实际行为一致（预检文案、命令列表核对）。
  - QA (happy): `qa/T20/ci-release.log` + 清单副本；QA (failure): doc-audit 核对步为两查——(1) 命令拼写；(2) **保真度分级表逐行对照 `docs/fidelity.md` 与对应 QA 证据文件**；任一不符被捕获（`qa/T20/doc-audit.txt`）。
  - Commit: `docs: release engineering for P1 milestone`
  - Recommended task executor category: unspecified-low
  - Depends: 18, 19

### Wave 6 — P2 现代核心横向（1.18.2~26.x，双/三加载器）

- [ ] 21. Fabric 1.20.1 模块（首个 Fabric 目标）
  - References: `fabric-1.20.1/` Gradle 子项目（Fabric Loom + official mappings）；mixin hook 与 Forge 侧相同目标类（`ClientPacketListener.handleLevelChunkWithLight`，同 T4 的整包+增量 hook 集）但走 Fabric mixin 配置；客户端命令用 Fabric API `ClientCommandManager` 注册（替换 T9 的 chat 拦截实现——core 命令路由复用）；服务端命令/网络用 `ServerPlayNetworking` + Fabric networking API；T15/T16 的 Forge SimpleChannel 在 Fabric 侧等价实现。核心逻辑全部来自 core 模块，本任务只写加载器胶水。**`fabric.mod.json` 声明 Fabric API 为必需依赖，发布页同步声明**（Fabric API = Fabric 生态准官方标准库，按 Must-NOT-Have 豁免条款处理，不是玩法类 mod 依赖）。
  - Acceptance: Fabric 1.20.1 客户端 + Fabric 服务端（mcp 起 fabric 服）全流程回归通过（复用 T17 harness，目标改为 fabric 实例）；纯客户端模式连 vanilla 服同样通过。
  - QA (happy): `qa/T21/verdict-PASS`；QA (failure): Fabric mixin 与 mod 冲突样本（加 Sodium 复测不崩溃，`qa/T21/sodium.log`）。
  - Commit: `feat(fabric-1.20.1): loader glue`
  - Recommended task executor category: unspecified-high
  - Depends: 17

- [ ] 22. 1.18.2 带（Forge + Fabric）
  - References: `forge-1.18.2/`、`fabric-1.18.2/` 子项目；1.18.2 与 1.20.1 同为 1.18+ 区块格式（canonical 无需改）；差异点 = 构建链（Forge 40.3.x / Loom 对应版本、Java 17）与 API 漂移（事件/网络注册签名）；回归复用 T17 harness 换目标版本。
  - Acceptance: 双加载器 1.18.2 各跑一次全流程回归 PASS。
  - QA (happy): `qa/T22/verdict-PASS`；QA (failure): 版本漂移导致的事件签名不匹配在编译期被捕获的记录（`qa/T22/compile-error.txt`）。
  - Commit: `feat(1.18.2): forge+fabric targets`
  - Recommended task executor category: unspecified-low — 机械移植，第一个版本带已由 T21 验证模式。
  - Depends: 21

- [ ] 23. 1.19.2 带（Forge + Fabric）
  - References: 同 T22 模式；Forge 43.5.0（本机 mcp 已支持 `1.19.2-Forge43.5.0`）；差异点 = 1.19 命令树/网络 API 漂移记录入 `docs/porting-notes.md`。
  - Acceptance: 双加载器 1.19.2 全流程回归 PASS。
  - QA (happy): `qa/T23/verdict-PASS`；QA (failure): 人为注入 1.19.2 API 签名漂移（写错命令注册调用）→ 编译期捕获并记入 porting-notes（`qa/T23/porting-notes-diff.txt`）。
  - Commit: `feat(1.19.2): forge+fabric targets`
  - Recommended task executor category: unspecified-low
  - Depends: 22

- [ ] 24. 1.21 带适配研究与首个目标（1.21.1 NeoForge）
  - References: 探明 1.21.x 相对 1.20.1 的全部破坏面：批量区块包 `ClientboundChunksPacket`（1.20.2 引入，**本任务内自行实现其记录路径**——T39 后续复用本实现做 1.20.x 带内移植）、网络 API（NeoForge payload 系统）、客户端命令 API、`ChunkSerializer`→`SerializableChunkData` 类名漂移、Java 21；产出 `docs/era-1.21.md` 适配笔记；实现 `neoforge-1.21.1/` 子项目（ModDevGradle/NeoGradle + official mappings）；canonical 格式是否需要扩展字段一并记录（原则上 canonical 不变，仅适配层变）。
  - Acceptance: NeoForge 1.21.1 全流程回归 PASS（mcp 支持 `1.21.1-Forge52.1.20` 起服验证 forge 侧另计 T25）；适配笔记完整覆盖差异清单。
  - QA (happy): `qa/T24/verdict-PASS` + `docs/era-1.21.md`；QA (failure): 批量区块包解析缺帧场景被 harness 捕获（`qa/T24/batch-edge.txt`）。
  - Commit: `feat(1.21.1-neoforge): era research and first target`
  - Recommended task executor category: deep — 该带的全部发现成本集中于此。
  - Depends: 21

- [ ] 25. 1.21.1 Forge + Fabric 铺开
  - References: `forge-1.21.1/`、`fabric-1.21.1/` 子项目，严格按 T24 适配笔记移植；Forge 1.21.1 与 NeoForge 的差异在 payload/事件系统。
  - Acceptance: 双加载器 1.21.1 回归 PASS。
  - QA (happy): `qa/T25/verdict-PASS`；QA (failure): 笔记遗漏点被发现后**先补笔记再修复**（`qa/T25/notes-amend.txt`）。
  - Commit: `feat(1.21.1): forge+fabric targets`
  - Recommended task executor category: unspecified-low
  - Depends: 24

- [ ] 26. 26.x 带适配研究与首个目标（依据附录 A 研究报告执行）
  - References: **附录 A（26.x 生态研究报告，librarian 产出）为事实来源**：版本号方案含义（26.1.2/26.2/26.3 与 Java 25 要求）、各加载器最新版与构建插件（Forge/NeoForge/Fabric 三加载器在 26.2/26.3 的可用性以报告为准）、区块格式/注册表相对 1.21.x 的变更、客户端命令与网络 API 现状；产出 `docs/era-26x.md`；实现首个目标（依据附录 A 判定 = **26.3 稳定带**——26.4 上 NeoForge 仅 beta、Forge 无 recommended；本机 mcp 已支持 26.2/26.3 的 install/launch）；**本机现有 JDK 最高 22，26.x 需 Java 25——安装 JDK 25（Temurin/Oracle）列入本 todo 前置步骤**。若报告判定某加载器在 26.x 不可用，记录为"暂缓"并在 T38 兼容矩阵注明，不算失败。
  - Acceptance: 首个 26.x 目标全流程回归 PASS；适配笔记覆盖报告全部要点并与实现互相印证。
  - QA (happy): `qa/T26/verdict-PASS` + `docs/era-26x.md`；QA (failure): 26.x 工具链尚不稳定导致无法起服 → 记录 BLOCKED 证据（命令输出、日志），在兼容矩阵标"待生态稳定"，转 T38 说明。
  - Commit: `feat(26.x): era research and first target`
  - Recommended task executor category: deep — 新版本带，报告事实需逐条对表。
  - Depends: 24（现代适配模式已建立），及附录 A。

- [ ] 27. 26.x 其余加载器铺开
  - References: 按 `docs/era-26x.md` 铺开报告判定可用的其余加载器 × 版本（预期 Forge/Fabric 的 26.2/26.3 组合）；每个目标复用 T17 harness 换目标回归。
  - Acceptance: 每个可用目标回归 PASS；不可用目标在兼容矩阵有"暂缓"记录与原因。
  - QA (happy): `qa/T27/matrix.txt`（目标×判定结果汇总）；QA (failure): 任一目标失败 → 最小归因笔记（`qa/T27/failures/`）。
  - Commit: `feat(26.x): remaining loader targets`
  - Recommended task executor category: unspecified-low
  - Depends: 26

- [ ] 39. 1.20.2~1.20.6 带（Forge+NeoForge+Fabric；低优先追加目标，本波内最后执行）
  - References: 三个小版本 1.20.2/1.20.4/1.20.6；NeoForge 自 1.20.2 分家（20.2.x 起）；**批量区块包 `ClientboundChunksPacket` 于 1.20.2 引入**——复用 T24 已实现的批量包记录路径（本带只做 1.20.x 版本适配，不重复实现）；**1.20.2 的 NeoForge 组合本机 mcp 无法起服**（mcp 支持列表 1.20.2 仅 forge+fabric）——该组合以构建产物冒烟测试 + 1.20.4 NeoForge 带内回归覆盖，或按 T26/T27 的"暂缓"模式记录；构建链 = ForgeGradle 6 + NeoForge 侧 ModDevGradle 1.x + Loom 对应版本；回归复用 T17 harness 换目标。
  - Acceptance: 三版本 × 各可用加载器回归 PASS；批量包路径下记录缓存条目完整（跨 tick 分帧不缺块）。
  - QA (happy): `qa/T39/verdict-PASS`（逐目标）；QA (failure): 批量包分帧场景缺块被 harness 捕获（`qa/T39/batch-gap.txt`）。
  - Commit: `feat(1.20.2-1.20.6): batched chunk packet band`
  - Recommended task executor category: unspecified-high — 批量区块包是新记录路径，首个版本承担发现成本。
  - Depends: 24

### Wave 7 — P3 旧扁平化时代（1.14.4~1.17.1，Forge；1.16.5/1.17.1 加 Fabric）

- [ ] 28. 旧格式适配层（1.14~1.17 → canonical）
  - References: 差异（**以 wiki Chunk format 与 golden 样本核对为准**）= 固定高度 256/16 sections、`Level`/`Sections` 老命名、生物群系为数字 ID（1.15 起 int 数组，归一化策略同 T7）、区块包类名漂移（1.14 `ClientboundChunkPacket` → 1.16 `ClientboundLevelChunkPacket`）；**1.14~1.17 已是 per-section 调色板**（1.13 扁平化引入，与 1.18 同形态，差异在容器命名、高度与 heightmaps 布局）——不存在"全局位打包无调色板"，也不存在 Add 数组（那是 ≤1.12.2 的形态，由 T33 处理）；core 新增 `LegacySectionCodec`（1.14~1.17 section 布局 ↔ canonical）；构建链 = ForgeGradle 5/6 + Java 8~17 按目标；**前置安装 JDK 8**（本机现仅 JRE 8 无 javac，Wave 7~9 老构建链的首个 Java 8 目标即需完整 JDK 8——T33/T35 复用此安装）；产出 `docs/era-1.14-1.17.md`。
  - Acceptance: 1.16.5 golden 样本（固定种子测试世界）经 适配层→canonical→写回 1.16.5 region 全程语义无损（nbtdiff PASS）；1.14.4 与 1.17.1 各抽样一个区块同样通过。
  - QA (happy): `qa/T28/roundtrip-*` 三份 PASS；QA (failure): 直接调色板（bits-per-entry 达上限）边界样本解析正确、缺失 section 的区块明确报错（`qa/T28/direct-palette.txt`）。
  - Commit: `feat(core): legacy 1.14-1.17 section adapter`
  - Recommended task executor category: deep — 老格式语义保真靠不变量与 golden 验证。
  - Depends: 17

- [ ] 29. 1.14.4 Forge 目标
  - References: `forge-1.14.4/`（Forge 28.2.x，Java 8；本机 mcp 支持 `1.14.4-forge-28.2.28`）；命令层/网络按该版本 API；mixin 目标类按 MCP 映射核对；回归 harness 目标改 1.14.4。
  - Acceptance: 全流程回归 PASS。
  - QA (happy): `qa/T29/verdict-PASS`；QA (failure): core（`--release 8` 字节码，决策已在 T1 前移定案）在 Java 8 运行时的加载与运行验证记录（此处仅验证，`qa/T29/java8.txt`）。
  - Commit: `feat(1.14.4-forge): target`
  - Recommended task executor category: unspecified-high — Java 8 工具链调整集中在此首个旧版目标。
  - Depends: 28

- [ ] 30. 1.15.2 Forge 目标
  - References: 同 T29 模式（Forge 31.2.60，本机 mcp 已列）；生物群系数字 ID 已由 T28 处理。
  - Acceptance: 回归 PASS。
  - QA (happy): `qa/T30/verdict-PASS`；QA (failure): 人为误用 1.16 类名于 1.15.2 构建 → 编译期捕获并记录（`qa/T30/diff-notes.txt`）。
  - Commit: `feat(1.15.2-forge): target`
  - Recommended task executor category: unspecified-low
  - Depends: 29

- [ ] 31. 1.16.5 Forge + Fabric 目标
  - References: Forge 36.2.42；Fabric 1.16.5（Loom 老版本）；Fabric 胶水复用 T21 模式按 1.16.5 API 调整。
  - Acceptance: 双加载器回归 PASS。
  - QA (happy): `qa/T31/verdict-PASS`×2；QA (failure): 声明错误版本的 Fabric API 依赖 → 构建期依赖解析失败捕获（`qa/T31/fabric-api-diff.txt`）。
  - Commit: `feat(1.16.5): forge+fabric targets`
  - Recommended task executor category: unspecified-low
  - Depends: 29

- [ ] 32. 1.17.1 Forge + Fabric 目标
  - References: Forge 37.1.1（Java 16/17）；Fabric 1.17.1；该版本网络/命令 API 变动记录入 porting-notes。
  - Acceptance: 双加载器回归 PASS。
  - QA (happy): `qa/T32/verdict-PASS`×2；QA (failure): 在 Java 8 目标上误用 Java 16 语法 → 编译失败捕获（`qa/T32/java16.txt`）。
  - Commit: `feat(1.17.1): forge+fabric targets`
  - Recommended task executor category: unspecified-low
  - Depends: 31

### Wave 8 — P4 1.12.2（Forge）

- [ ] 33. 1.12.2 适配层与构建链（数字 ID 时代开始）
  - References: 差异全景 = 区块为**数字方块 ID**（`Blocks` byte[4096] + `Data` nibble 元数据 + **`Add` nibble 数组——模组环境下方块 ID 常 >255，Add 段大量存在，转换器必须处理，此为硬性正确性要求**）+ `Level` 老 NBT 布局 + **物品 NBT 也是数字 ID + Damage**（方块实体/实体内的物品需一并转换）+ FML 注册表快照存在于运行内存（客户端同样持有 `GameData.getBlockRegistry()/getItemRegistry()` 的 ID↔名称映射，连接同整合包服务器时顺序一致）；转换策略 = 导出时经客户端注册表把**数字 ID+`Add`+`Data` 元数据**整体转换为 canonical 的 `{Name,Properties}`（经 1.12 的 IBlockState/BlockStateContainer 展开——不只是 ID→名称，否则朝向/子类型全丢）；**物品转换保留可逆语义**：旧 `id`+`Damage`+`tag`（Damage 可能是耐久或子类型）以 canonical 的版本化 legacy 物品表示保存，不做有损扁平化；导入时按**目标实例**注册表回填数字 ID 与元数据（`docs/era-1.12.md`：导入侧若目标注册表缺 ID → 与 T13 同样明确报错）；JDK 8 已于 T28 前置安装（本机原仅 JRE 8 无 javac，ForgeGradle 2.3 需完整 JDK 8）。构建链 = ForgeGradle 2.3 / MCP stable_39 / Java 8（本机 mcp 支持 `1.12.2-Forge14.23.5.2847`）；区块包 hook = `SPacketChunkData`；**构建隔离**：ForgeGradle 2.3 需老 Gradle + Java 8，无法并入主多项目——1.12.2/1.7.10 使用独立 Gradle 构建目录（自带 wrapper，产物 jar 进主仓库 releases 目录），方案记录 `docs/porting-notes.md`（T35 复用）。
  - Acceptance: 1.12.2 固定种子测试世界 golden 区块 roundtrip（1.12.2→canonical→1.12.2）语义无损，含含物品的箱子与 mod 方块（装 1.12.2 版 Create 类 mod 验证数字 ID 转换）；**golden 样本必须包含带 `Add` 数组的模组区块**（modded 世界生成或手工构造）；golden 必须覆盖**方向/子类型/耐久/mod 物品**的元数据与 Damage 语义（roundtrip 后 Properties 与 Damage 语义无损）。
  - QA (happy): `qa/T33/roundtrip-PASS`；QA (failure): 目标实例注册表缺 mod（构造场景）→ 报错列缺失 ID，不写损坏区块（`qa/T33/missing-id.txt`）。
  - Commit: `feat(1.12.2): legacy numeric-id adapter and build chain`
  - Recommended task executor category: deep — 数字 ID 转换引擎的正确性核心。
  - Depends: 28

- [ ] 34. 1.12.2 导入侧与全流程
  - References: canonical→1.12.2 region 回写（Level NBT 布局、方块数组重建、FML 注册表回填数字 ID）；程序化新建世界流程在 1.12.2 的等价实现（内部 API 路径差异记录 `docs/era-1.12.md`）；全流程 harness 目标 1.12.2。
  - Acceptance: 1.12.2 全流程回归 PASS（导出→新建世界→导入→nbtdiff）。
  - QA (happy): `qa/T34/verdict-PASS`；QA (failure): `qa/T34/level-dat.txt`（1.12.2 level.dat 写坏被启动拒绝的场景记录）。
  - Commit: `feat(1.12.2): import side and full flow`
  - Recommended task executor category: deep
  - Depends: 33

### Wave 9 — P5 1.7.10（Forge，最古老）

- [ ] 35. 1.7.10 适配层与构建链
  - References: **复用 T33 的可逆语义原则，但不盲目复用其实现**——1.7.10 无 IBlockState 体系（`Block`+metadata 直存），元数据→Properties 需年代专属映射（canonical 保留版本化 legacy 元数据字段，无法展开的 meta 原样保留不丢弃）；差异 = 1.7.10 NBT 细节（物品 NBT 数字 id+Damage 形态、方块实体 id 为短名如 "Chest"——记录映射策略）、`S21PacketChunkData` hook、FML 注册表 API（1.7.10 的 GameData）、区块包不含 heightmap（用生成器重算）；构建链 = ForgeGradle 1.2 / MCP 老映射 / Java 8（mcp 支持 `1.7.10-Forge10.13.4.1614-1.7.10`；JDK 8 已于 T28 前置安装）。
  - Acceptance: 1.7.10 固定种子 golden 区块 roundtrip 语义无损（含元数据可逆性验证）。
  - QA (happy): `qa/T35/roundtrip-PASS`；QA (failure): 注入损坏的 1.7.10 样本 NBT → 解析器明确报错、不产出半截数据（`qa/T35/nbt-diff.txt`）。
  - Commit: `feat(1.7.10): adapter and build chain`
  - Recommended task executor category: deep
  - Depends: 34

- [ ] 36. 1.7.10 导入侧与全流程
  - References: canonical→1.7.10 Anvil 回写（老 Level 布局）；程序化建世界在 1.7.10 的内部路径；全流程 harness 目标 1.7.10。
  - Acceptance: 1.7.10 全流程回归 PASS。
  - QA (happy): `qa/T36/verdict-PASS`；QA (failure): 回写后的 1.7.10 区块被原版启动拒绝 → 最小复现与归因（`qa/T36/anvil-legacy.txt`）。
  - Commit: `feat(1.7.10): import side and full flow`
  - Recommended task executor category: deep
  - Depends: 35

### Wave 10 — 全期收尾

- [ ] 37. 跨年代回归矩阵总表
  - References: 对全部已交付目标（预期 ≥15 个：1.20.1 双加载器、1.18.2/1.19.2 双、1.20.2~1.20.6 带、1.21.1 三、26.x 三、1.14.4~1.17.1、1.12.2、1.7.10）各跑一次 T17 harness（P1 目标全量，后续目标可抽 1 个半径场景 + 1 个矩形场景）；汇总 `docs/compat-matrix.md`：目标 ×（构建/导出/导入/回归）× 判定。
  - Acceptance: 矩阵全部 PASS 或"暂缓"（附原因）；无未解释失败。
  - QA (happy): `docs/compat-matrix.md` + `qa/T37/`；QA (failure): 任一目标回归失败 → 最小归因笔记并在矩阵标红。
  - Commit: `test: cross-era regression matrix`
  - Recommended task executor category: unspecified-high
  - Depends: 23, 25, 27, 32, 34, 36, 39

- [ ] 38. 全版本文档、兼容矩阵与发布页
  - References: `README.md` 扩展为全版本（命令参考、保真度分级表、各年代限制说明——如 1.12.2/1.7.10 物品数字 ID 转换边界）；`docs/compat-matrix.md` 链接入 README；Modrinth/CurseForge 每个目标单独版本条目（文件名规范 `chunkporter-<mcver>-<loader>-<modver>.jar`）；**实际上传发布为用户执行步骤**（需 Modrinth/CurseForge 账号凭据，agent 不持有）——计划交付发布物料，RELEASE_CHECKLIST 中"上传"项标注为用户步骤，上传后的页面核对留待用户勾选；1.13.x 不支持原因写入 FAQ。
  - Acceptance: 发布物料齐备且每条目与实际 jar 一一对应（计划内以物料清单审计为证）；README 命令参考与代码逐条核对通过。
  - QA (happy): `qa/T38/doc-audit.txt`；QA (failure): 抽查任一 README 命令于最新版本实测不符 → 修正后复检。
  - Commit: `docs: full-version compatibility matrix and publish pages`
  - Recommended task executor category: writing
  - Depends: 37

## Final verification wave

- [ ] F1. 计划合规审计：逐条核对 40 个 todo 是否全部按验收标准完成、证据文件存在于 `qa/`、Must-NOT-Have 清单无一违反（回写/跨整合包/GUI/1.13.x/静默覆盖）。
- [ ] F2. 代码质量审查：core/adapter/loader 分层是否干净（core 零 net.minecraft import 于通用部分）、mixin 无行为修改、无防御性编程噪音、资源释放（region/文件句柄）正确。
- [ ] F3. 真实环境全流程 QA（agent 执行）：mcp 驱动 FarmingTales ForgeⅡ（或其复制实例，回退策略同 T18）完整跑一遍用户故事——服务器风格会话导出半径 8 → 断开 → 本地一键新建世界导入 → nbtdiff 语义全等 + 前后截图存档 `qa/F3/`；用户目视冒烟为可选附加项，不作为验收门槛。
- [ ] F4. 理想状态保真核对：逐条对照 IS-1~IS-11 与 `## Success criteria` 的证明项，任何缺口转为新 todo 而非备注。

## Commit strategy

- 每个 todo 一个原子 commit，conventional commits（`feat(core): ...` / `feat(1.18.2): ...` / `test: ...` / `docs: ...`）。
- 里程碑 tag：`v1.0.0+1.20.1-forge`（P1）、`v2.0.0`（P2 完成）、`v3.0.0`（P3）……各发布目标在 tag 上由 CI 出 release 资产。
- 不合并未过自身验收的 todo；QA 证据目录 `qa/` 随对应 commit 入库。
- 执行会话（ulw-execute）内由 worker 提交；未经用户明确同意不推送远端。

## Success criteria

| IS 行 | 交付 todo | 证明性 QA | 证据路径 |
|---|---|---|---|
| IS-1 无 mod 服务器可用 | T4, T9, T10 | 连 vanilla 服记录+导出，服务端日志无命令痕迹 | `qa/T9/server-log-absence.log`、`qa/T4/cache-tree.txt` |
| IS-2 记录模式持久缓存 | T5 | 跨会话缓存存活、新盖旧、cache info/clear | `qa/T5/info.txt` |
| IS-3 保真度引导 | T6, T10 | 开箱前后导出 NBT 对比 + strict 拒绝 | `qa/T6/nbtdiff-opened.txt`、`qa/T10/export-summary.png` |
| IS-4 保真度分级诚实 | T7, T8, T15, T20 | nbtdiff 各环节 + README 分级表审核 | `qa/T13/nbtdiff.txt`、`qa/T20/doc-audit.txt` |
| IS-5 一键新建世界导入 | T12, T13 | 创建流程截图序列 + 语义 diff | `qa/T12/create-flow/`、`qa/T13/nbtdiff.txt` |
| IS-6 mod 方块/实体完整搬运 | T17, T18 | Create/抽屉/女仆合成包与 367 mod 高压回归 | `qa/T17/full-report/`、`qa/T18/farmtales-report.md` |
| IS-7 范围语法与上限 | T3, T10, T15 | 几何单测 + 服务端上限拒绝 | `qa/T3/test-report.html`、`qa/T15/cap.txt` |
| IS-8 覆盖前自动备份 | T14 | 备份树 + 回滚验证 + 磁盘满中止 | `qa/T14/backup-tree.txt`、`qa/T14/rollback.png` |
| IS-9 服务端增强 | T15, T16 | OP2 权限 + 大范围导出 + 流式哈希一致 | `qa/T15/server-export.cport`、`qa/T16/hash-match.txt` |
| IS-10 全版本发布件 | T19~T27、T39（P2）、T28~T36（P3-P5）、T37, T38 | 兼容矩阵总表 + 发布页审计 | `docs/compat-matrix.md`、`qa/T37/` |
| IS-11 暂停菜单回到来源 | T12, T40 | 双按钮截图 + 多人/单机双场景回跳实测 + 无标记世界原版一致 | `qa/T40/pause-dual.png`、`qa/T40/return-server.png` |

## 附录 A — 26.x 生态研究报告（librarian 查证，2026-12-15；T26/T27 的事实来源）

### A.1 版本号方案
- Mojang 于 2025-12-02 官宣：2026 年起改用「年份.drop.热修号」（`YY.drop.hotfix`）；最后一个 1.x = **1.21.11**（2025-12-09）。快照改 `26.4-snapshot-1` 式命名。
- 2026 年 Java 版：26.1 Tiny Takeover（03-24，DataVersion 4786/protocol 775）、26.2 Chaos Cubed（06-16，4903）、26.3 Wilderness Bound（09-15，5023/777）、**26.4 Deep Freeze（12-08，5136/778，截至 2026-12-15 最新正式版）**；26.4.1 尚在 RC。
- **全部 26.x 要求 Java 25**（本机现有 JDK 最高 22 → T26 前置安装 JDK 25）。
- **loader 稳定带 = 26.3**（NeoForge 26.3 stable / Forge 26.3 有 recommended；26.4 上 NeoForge 仅 beta、Forge 无 recommended、Fabric 已 stable）→ T26 首目标锁定 26.3。

### A.2 加载器与构建工具（截至 2026-12-15）
| 加载器 | 26.3 稳定版 | 26.4 状态 | 构建 |
|---|---|---|---|
| NeoForge | 26.3.0.119 | 仅 beta（26.4.0.33-beta） | ModDevGradle 2.0.150 + Gradle 9.2.1（MDK-26.3-ModDevGradle） |
| Forge | recommended 66.1.9→66.1.12 | 67.0.x、无 recommended | ForgeGradle 7 + Gradle 9.7.1 |
| Fabric | Loader 0.20.1 stable | stable | Loom 1.19（插件 id `net.fabricmc.fabric-loom`）+ Fabric API 0.169.3+26.4 + Gradle 9.8.0 |

### A.3 映射
**26.1 起游戏 jar 完全去混淆**：无 Yarn（已停止维护）、无需 Mojang mappings 文件、无 Parchment 需求；Loom 构建须**删除 mappings 依赖行**（仍写 `officialMojangMappings()` 会报 `Failed to find official mojang mappings`）。

### A.4 区块格式变更（1.21.x → 26.x，本 mod 的操作要点）
- **26.1 世界目录重组**：所有维度移入 `dimensions/<ns>/<path>/`（`DIM-1`/`DIM1` 废弃），顶层 `data/` 按命名分文件夹，玩家数据 → `players/`，level.dat 大改 → 新世界创建与 region 定位均须按新布局。
- **区域压缩**：gzip(1)/zlib(2)/none(3)/**LZ4(4)**（1.20.5 起可配）→ region 读写须支持 LZ4。
- **26.3**：方块 palette 字段 `Name`/`Properties` → **`id`/`properties`**（palette 可为字符串列表）；`minecraft:noise|surface|carvers` 状态合并为 `minecraft:terrain`。
- **26.4**：**生物群系改逐方块存储**（section biome 容器 64→4096 项，protocol 778 线上已确认；**磁盘 NBT 是否同步改存在冲突信源——实现前以 26.4 正式 jar 反编译核实**）；`Status` → `status`。
- 区块包仍为 **`ClientboundLevelChunkWithLightPacket`**（record + StreamCodec，经 `handleLevelChunkWithLight` 处理）→ T4 mixin 的 26.x 变体目标；section 数据数组长度不再线上发送（由 bits 推导，1.21.5 起）→ T7 解析器适配。
- DataVersion 快速递增（1.21.11≈4671 → 26.4=5136）→ **禁止跨版本裸拷贝 region**，NBT 按 DataVersion 分支。
- 世界高度：多源仍为 384/24 sections（按 `dimension_type` 注册表读取；未见 26.x 变更报道）。

### A.5 加载器格局
26.x 上 **NeoForge 是 Forge 系主流**（26.4 发布 6 天后 top100 mod 更新率：Fabric 52% / NeoForge 52% / Forge 仅 13%）；Fabric 在 26.x Modrinth 收录数最多；Forge 未死但吸引力下降。本 mod 按用户裁决三加载器都做：NeoForge+Fabric 优先、Forge 跟进。

### A.6 命令与网络 API（26.x）
- NeoForge：`RegisterPayloadHandlersEvent` + `PayloadRegistrar` + `CustomPacketPayload`/`StreamCodec`；发送 `PacketDistributor`/`ClientPacketDistributor`；→client payload 上限 1 MiB（T16 帧大小在 26.x 侧可放大）；客户端命令 **`RegisterClientCommandsEvent`**；服务端 `RegisterCommandsEvent`。
- Fabric：客户端命令 **`ClientCommandRegistrationCallback` + `ClientCommands.literal`**（`ClientCommandManager` 已废弃）。
- 服务端区块钩子（NeoForge）：`ChunkDataEvent.Load/Save`、`ChunkWatchEvent`；客户端拦截无高层事件，仍走 mixin。

### A.7 对 T26/T27 的执行影响清单
1. 新世界创建按 26.x `dimensions/` 目录结构；2. region 读写支持 deflate+LZ4；3. NBT 按 DataVersion 分支（26.3 palette 字段名、26.4 biome 粒度）；4. 26.4 拦截时 biome 容器 4096（先以 jar 反编译核实磁盘侧）；5. 首目标 = 26.3 稳定带；6. 前置安装 JDK 25；7. 26.4 磁盘 biome 粒度核实后再定 T27 是否铺开 26.4。

### A.8 unverified 清单（实现前须核实，不可当作事实依赖）
26.4 磁盘 NBT biome 粒度（wiki 与 horizon PR 冲突）；26.3 "new chunk storage format" 完整规范（仅 Minutor 发布说明）；26.x 世界高度有无维度级变更（无报道≠无变更）；26.4.1 正式日期；Parchment 是否存在 26.x 构建（按"不需要"处理）。loader 构建号日更，落地前重核 Maven/官方 feed。

主要来源：minecraft.net（版本号公告/26.4 发布）、minecraft.wiki（版本历史/Data version/Chunk format/level format/26.1）、fabricmc.net（2026-12-08 26.4 博文）、docs.fabricmc.net（mappings 迁移/命令）、docs.neoforged.net（payload/命令）、neoforged.net/mvnrepository/GitHub（NeoForge 版本）、mvnrepository + Gradle Plugin Portal（ModDevGradle）、linenide.com（26.4 搭建/加载器对比）、docs.rs/ghast-protocol + JSPrismarine（protocol 778 biome 4096）、mcmodsready.com（top100 更新率）、minecrafthub（Modrinth 收录数）、minutor releases（LZ4/26.3 存储格式）。
