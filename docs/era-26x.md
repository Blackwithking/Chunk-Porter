# Era 26.x 适配笔记（26.3 稳定带，首个目标 NeoForge 26.3.0.119）

本文件是 T26 的产出，记录 26.x 相对 1.21.x 的全部已知破坏面、证据来源，以及
`neoforge-26.3/` 首个目标、core 26.3 wire/磁盘格式适配的实现依据。T27（26.x 其余
加载器铺开）与 T38（兼容矩阵）以本文件为起点；任何后续实现发现与本文不符时，
先修订本文再改代码。

## 1. 核实方法与证据

- 目标：Minecraft **26.3**（DataVersion **5023**，protocol **777**），NeoForge
  **26.3.0.119**（loader 12.0.17）。Java **25**（Temurin 25.0.5.1+2，见
  `qa/T26/jdk25.txt`）。
- 官方 jar：`version.json` 取自 Mojang 26.3 client jar（SHA-1
  `e877b6a07acd633fb3bb475002175cec036e7b87`，41,483,720 字节；
  manifest 条目 `time=2026-12-17T06:59:49+00:00`）：
  - `world_version=5023`、`protocol_version=777`、`pack_version`
    resource `97.1` / data `121.0`、`java_version=25`、`stable=true`。
- 源码核实：ModDevGradle 2.0.150 的 NeoFormRuntime（NFRT 2.0.31）流水线对 26.3
  client/server jar 解压并反编译，产出 decompiled 源（`patch` 后
  `transformSources`，NFRT 缓存 `transformSources_84ac79bd..._output.zip`）。
  本文所有类名/字段名/方法名均对照该 26.3 源与官方 client jar 的 `javap -p -c`
  核实；未使用记忆中的成员名。1.20.4/1.21.1 的旧缓存不计入 26.3 证据。
- 构建核实：独立 Gradle 9.2.1 构建 `neoforge-26.3/`（`settings.gradle` 复用
  `../core`），ModDevGradle 2.0.150；构建日志 `qa/T26/build.log`。
- 生态版本核实（2026-12-20，本机网络）：
  - NeoForge Maven metadata（BMCLAPI 镜像）：26.3 稳定线 26.3.0.80..**26.3.0.119**；
    26.4 线全部为 `26.4.x-beta`（最新 26.4.1.3-beta）。
  - Forge：`promotions_slim.json` 的 `26.3-latest` / `26.3-recommended` 均为
    **66.1.13**（BMCLAPI Maven metadata 当时只到 26.3-66.1.12，滞后）；26.4 只有
    67.0.x / 68.0.x，无 recommended。
  - Fabric：`meta.fabricmc.net/v2/versions/loader` 顶部为 **0.20.1 stable**；
    Fabric API 在 26.3 有 `0.169.4+26.3`、`0.170.0+26.3`；Loom 插件 1.19 线最新
    1.19.7（`maven.fabricmc.net`）。Fabric/Forge 26.3 已在 T27 实现（见 §11）。
- 已落盘证据（`qa/T26/`）：
  - `jdk25.txt` —— JDK 25 下载 URL、SHA-256、安装路径与 `java/javac` 验证输出。
  - `build.log` —— `neoforge-26.3` 最终构建（含测试）完整日志。
  - `verdict-PASS`（仅当构建门禁真实通过）与 `DEFERRED-STATUS.md`（需要真实游戏
    运行的延迟清单）。
  - `research/` —— 工具链 probe 日志、26.3 version.json、镜像/版本 metadata 摘录。

## 2. 版本、Java 与构建工具链

| 项 | 1.21.1（NeoForge 21.1.192） | 26.3（NeoForge 26.3.0.119） | 证据 |
|---|---|---|---|
| JVM | Java 21 | **Java 25**（`version.json java_version=25`；26.x 全部要求 25） | 26.3 client jar `version.json`；`neoforge-26.3/build.gradle` toolchain 25 |
| 打包格式 | resource 34 / data 48 | resource **97.1** / data **121.0** | 26.3 `version.json` |
| 协议号 | 767 | **777** | 26.3 `version.json` |
| DataVersion | 3700（1.21.1） | **5023** | 26.3 `version.json world_version` |
| 映射与运行时名 | 官方 official 名，无 SRG/refmap | 26.x 起游戏 jar **完全去混淆**：无 Yarn、无 Mojang mappings、无需 Parchment；NeoForge 运行时直接 official 名，无 refmap | 26.3 反编译源直接可读 official 名；`mixin-mappings`/refmap 不需要 |
| 构建插件 | ModDevGradle 2.0.99 + Gradle 8.14.3 | **ModDevGradle 2.0.150 + Gradle 9.2.1**（26.3 MDK 组合），NeoFormRuntime 2.0.31 | `qa/T26/toolchain-probe/`；`neoforge-26.3/build.gradle` |
| 独立构建 | 根工程子项目 | `neoforge-26.3/` 是**独立 Gradle 9.2.1 构建**（自带 wrapper），通过 `include 'core'; project(':core').projectDir = file('../core')` 复用 core；不并入根 Gradle 8.14.3，避免 ForgeGradle 6 与 Gradle 9 冲突 | `neoforge-26.3/settings.gradle`、`gradle-wrapper.properties` |
| 元数据 | `META-INF/neoforge.mods.toml`，`type="required"` | 同左（26.3 仍用 `neoforge.mods.toml` + `[[mixins]]`）；loader 范围 `[12,)`，Minecraft 范围 `[26.3,26.4)`，NeoForge `[26.3,)` | `neoforge-26.3/src/main/resources/META-INF/neoforge.mods.toml`、`build.gradle` |
| Java 语言级 | `JAVA_21` | **`JAVA_25`**（sponge-mixin 0.17.5+mixin.0.8.7 的 `CompatibilityLevel` 枚举含 `JAVA_23/24/25`，已 javap 核实） | `chunkporter.mixins.json` |

`core` 仍按 `options.release = 8` 编译，保持纯 Java 8、零 `net.minecraft` 依赖；
26.3 的语言特性只出现在 `neoforge-26.3/` glue 与（本任务新增的）core 测试。

### 2.1 国内网络下的 JDK 25 与 26.3 依赖解析（T26 实测）

- **JDK 25**：Adoptium API（`api.adoptium.net`）可达，但下载 302 到
  `github.com` 在本机不可达。改用 TUNA 的 Adoptium 镜像
  `https://mirrors.tuna.tsinghua.edu.cn/Adoptium/25/jdk/x64/windows/`，下载
  `OpenJDK25U-jdk_x64_windows_hotspot_25.0.5.1_2.zip`（141,295,462 字节），
  SHA-256 `849d380ab0a64d9098e7d3a2de28beb73841c3b255c8284f019ccd8748c5eb5b`
  与 `api.adoptium.net/v3/assets/latest/25/hotspot` 元数据一致。安装到
  `C:/Tools/jdk25/jdk-25.0.5.1+2`，`java -version` = `25.0.5.1` LTS，
  `javac 25.0.5.1`（详见 `qa/T26/jdk25.txt`）。
- **Gradle 9.2.1**：`mirrors.cloud.tencent.com/gradle/gradle-9.2.1-bin.zip` 可用；
  `neoforge-26.3/gradle/wrapper/gradle-wrapper.properties` 指向该镜像。
  `gradle.properties` 不放机器相关路径；以 `JAVA_HOME` 指向 JDK 25 启动 wrapper。
- **NeoForge 26.3 依赖**（`maven.neoforged.net` 在本机被阻断）：
  - BMCLAPI 的 `maven` 镜像能返回 `neoforge` metadata，也能取
    `neoforge-26.3.0.119-moddev-config.json`，但大量 jar 请求被 302 到
    `mirrors.cernet.edu.cn` → `chinanet.mirrors.ustc.edu.cn` 后连接被拒/返回 502；
    不可作为主源。
  - `https://mirror.lzu.edu.cn/bmclapi/`（BMCLAPI 的 LZU 镜像；`mirrors.cernet.edu.cn`
    重定向器有时仍会挑到已拒绝连接的 ustc 节点，故直接固定可用的 LZU 节点）实测可下载 26.3 的 `neoforge-26.3.0.119` 全部
    文件（pom/module/`-moddev-config.json`/userdev/sources/universal）、
    fancymodloader、installertools、vineflower 等；但**没有** `neoform:26.3-1`。
  - `https://maven.cleanroommc.com/` 提供 26.3 所需 `neoform-26.3-1` 的
    pom/module/zip（zip SHA-1 `084632c2b30028e0eddbc54428d2dad317c95e9e`，与
    StellarDrift 的 `.sha1` 一致）；但它对不存在的路径会代理到 `nexus.jsdu.cn`
    超时，且 `minecraft-dependencies:26.3` 返回 502。
  - 因此 `neoforge-26.3/build.gradle` 的仓库顺序/限制为：
    1. LZU-BMCLAPI (`net.neoforged*`，排除 `minecraft-dependencies` 与 `neoform`)；
    2. CleanroomMC (`net.neoforged*`，排除 `minecraft-dependencies`)；
    3. Tencent / Aliyun / `libraries.minecraft.net` / StellarDrift / `offline-repo`
       / Maven Central（Minecraft 库、night-config、asm、JUnit 等）；
    4. ModDevGradle 自动添加的 `maven.neoforged.net/releases` 重写到
       LZU-BMCLAPI，`maven.neoforged.net/mojang-meta` 重写到 `offline-repo/`。
  - `github.com` 不可达，官方 Temurin zip 用 TUNA 镜像；`maven.neoforged.net`
    不可达，NeoForge 走 LZU BMCLAPI + CleanroomMC；`repo.stellardrift.ca`
    的 `neoform-runtime:2.0.31` 作为补充源。
  - `repo.stellardrift.ca/maven/internal/` 也有 `neoform-runtime:2.0.31`
    （及 `neoform` 的 pom/module 但**没有** 26.3 zip），作为补充源保留。
  - `net.neoforged:minecraft-dependencies:26.3` 只在不可达的
    `maven.neoforged.net/mojang-meta` 发布。`neoforge-26.3/offline-repo/` 检入了
    由官方 26.3 `version.json` 的全部非 classifier 库生成的
    `minecraft-dependencies-26.3.module`（54 个依赖，4 个 variant：client/server ×
    java-api/java-runtime，jvm.version=25），格式与 1.21.1 的离线 module 一致。
  - 实测完整冒烟见 `qa/T26/research/toolchain-probe-compile.log`：Gradle 9.2.1 +
    JDK 25 + ModDevGradle 2.0.150 + NeoForge 26.3.0.119 下
    `createMinecraftArtifacts` 成功（NFRT 下载 26.3 client/server、解压、反编译、
    应用 NeoForge patches、重编译约 149 s，缓存后后续构建 4 s 内复用）。
  - **JUnit + CJK 路径坑（T26 实测）**：FML 12 的 `RequiredSystemFiles` 用
    `ClassLoader.getResources("net/minecraft/DetectedVersion.class")` 定位 Minecraft
    类；JVM 类加载器对**路径含非 ASCII 字符的 jar** 不返回该资源（同一 jar 复制到
    纯 ASCII 路径即可被找到，已单独验证），于是 `test` 在 FML 启动阶段报
    `Couldn't find [net/minecraft/DetectedVersion.class, data/.mcassetsroot] on classpath`。
    `neoforge-26.3/build.gradle` 在工程路径含非 ASCII 时用
    `stageMinecraftJarForJunit` 把 MDG 生成的 `minecraft-patched-26.3.0.119.jar`
    复制到 `java.io.tmpdir/chunkporter-26.3-test/`，并在 `test.classpath` 中用该
    副本替换原路径 jar。另：Gradle 9 不再自动提供 JUnit Platform Launcher，
    `core/build.gradle` 与 26.3 模块都显式加了
    `testRuntimeOnly 'org.junit.platform:junit-platform-launcher'`。

## 3. 版本号与 26.x 稳定带（对表附录 A）

- 26.x 版本号 `YY.drop[.hotfix]`，全部要求 Java 25；26.3 Wilderness Bound =
  DataVersion 5023 / protocol 777（已由 26.3 `version.json` 核实），26.4 =
  DataVersion 5136 / protocol 778（附录 A 来源，未在本任务核实 26.4 jar）。
- 稳定带仍是 **26.3**：2026-12-20 复核时 NeoForge 26.4 线仍全部 `-beta`，
  Forge 26.4 无 recommended；因此 T26 首目标 = NeoForge 26.3.0.119。

## 4. 区块格式与序列化（1.21.x → 26.3）

### 4.1 世界目录重组（26.1 起）

- 26.3 `LevelStorageAccess#getDimensionPath(ResourceKey<Level>)` 直接委托
  `DimensionType.getStorageFolder(key, levelDir)`：`<save>/dimensions/<namespace>/<path>`
  （`Identifier.resolveAgainst` 语义：`<root>/<namespace>/<path>`）。旧 `DIM-1` /
  `DIM1` 不再使用。
- 因此 `RegionWriterImpl` 继续用 `access.getDimensionPath(dimension)` 即自动落到
  `dimensions/minecraft/overworld/region` 等新路径；`ServerExporter` 的实体目录也
  使用 `DimensionType.getStorageFolder(level.dimension(), root).resolve("entities")`，
  与 26.3 `ServerLevel` 的 `RegionStorageInfo(..., "entities")` 布局一致。
- 26.3 `EntityStorage` 的实体区块 NBT 仍为 `DataVersion`、`Position`（`ChunkPos.CODEC`
  = int 数组 `[x, z]`）、`Entities` 列表，与 1.18+ layout 兼容；写入时
  `DataVersion` 改为 5023。

### 4.2 区域压缩

- 26.3 `RegionFileVersion`：id 1 = gzip、2 = deflate、**3 = none、4 = LZ4**、
  127 = custom；`DEFAULT = VERSION_DEFLATE`，`configure("lz4")` 可由
  `server.properties` 的 `region-file-compression` 选择 LZ4。
- `RegionFile` 构造签名未变：`(RegionStorageInfo, Path, Path, boolean)`；
  读取路径由 `RegionFileVersion.fromId(int)` 按区块头压缩字节自动识别，故
  `RegionWriterImpl`/`ServerExporter` 读取外部世界时天然支持 LZ4；我们写新 region
  时走 `RegionFileVersion.getSelected()`（默认 deflate）。

### 4.3 区块磁盘 NBT（核心变化）

- **`ChunkSerializer` 在 26.3 已不存在**，替换为 record
  `net.minecraft.world.level.chunk.storage.SerializableChunkData`：
  - `copyOf(ServerLevel, ChunkAccess)` → `write()`（等价于旧 `ChunkSerializer.write`）
  - `parse(LevelHeightAccessor, PalettedContainerFactory, CompoundTag)`
  - `read(ServerLevel, PoiManager, RegionStorageInfo, ChunkPos)`
  - `getChunkStatusFromTag(CompoundTag)`
- 顶层字段不变：`DataVersion`（由 `NbtUtils.addCurrentDataVersion` 写入 5023）、
  `xPos/yPos/zPos`、`LastUpdate`、`InhabitedTime`、**`Status`（仍是首字母大写的
  `"Status"`，26.3 未改小写）**、`sections`、`block_entities`、`Heightmaps`、
  `structures`、`block_ticks`/`fluid_ticks`（`SavedTick.codec(...)` 编码，NBT 形状
  仍是 `{i,x,y,z,t,p}` 列表）、`PostProcessing`、`isLightOn`；`entities` 仅
  protochunk 写入。
- **方块 palette 字段名改变（26.3）**：`SerializableChunkData.write()` 用
  `containerFactory.blockStatesContainerCodec()` = `PalettedContainer.codecRW(BlockState.CODEC, ...)`。
  `BlockState.CODEC = Codec.either(BLOCK.byNameCodec(), FULL_CODEC)`：
  - 默认状态（无属性）编码为**纯字符串**，如 `"minecraft:stone"`；
  - 带属性的状态编码为 compound：`{id: "minecraft:oak_log", properties: {axis: "y"}}`
    （`StateHolder.codec` 的 dispatch key 是 **`id`**，属性字段是
    **`properties`**；`properties` 为 lenient optional）。
  - `BlockState.CODEC` 的解码端接受“字符串或 compound”任意混合的 palette；
    26.3 `ListTag.write` 把**异构 list**（字符串与 compound 混合）写成元素类型
    TAG_Compound、非 compound 元素包一层 `{"": <tag>}`（`wrapIfNeeded`/`tryUnwrap`）。
    26.3 compound 形式 `{id: "minecraft:stone"}`（无 properties）对默认状态同样合法
    （FULL_CODEC 的 id dispatch + lenient optional）。
  - `StateHolder.NAME_TAG/PROPERTIES_TAG` 的旧常量在 26.3 已删除，旧
    `Name`/`Properties` 写法不再被 `BlockState.CODEC` 读取。
  - `PalettedContainer` 的 NBT 容器键仍是 `palette` + 可选 `data`（`LONG_STREAM`）。
- 生物群系 palette 仍是 `palette` 里的命名空间字符串（`biomes.holderByNameCodec()`）。
- **canonical `.cport` 不变**（1.18 风格 `{Name, Properties}`、DataVersion 3465）。
  适配落在两端：
  - 导入 26.3 世界：`neoforge-26.3` 的 `ChunkNbtComposer` 写 `DataVersion=5023`，把
    canonical `Name/Properties` palette 转成 26.3 的 compound
    `{id, properties?}`（core 的 `NbtList` 要求同质元素，统一用 compound 形式，
    对默认状态同样合法），`data` 原样保留；
  - 从 26.3 世界导出（服务端直读）：core 的 `AnvilChunkConverter` 接受
    `字符串` / `{id, properties}` / 异构 list 包装的 `{"": 字符串}` / 旧
    `{Name, Properties}`，统一归一化为 canonical `{Name, Properties}`（旧格式条目按
    原对象透传），其它字段照旧 passthrough。
- 26.3 `PalettedContainer` 的 bit 宽度规则（源核实，`Strategy.createForBlockStates` /
  `createForBiomes`）：
  - 方块：0 / 4 / 5 / 6 / 7 / 8 / global（>8，global bits =
    ceil(log2(注册表大小))）；
  - 生物群系：0 / 1 / 2 / 3 / global（>3）。
  - 位打包仍是 LSB-first、值不跨 long；`SimpleBitStorage` 长度 =
    ceil(entryCount / (64/bits))。

### 4.4 区块包与 wire 格式

- `ClientboundLevelChunkWithLightPacket` 在 26.3 是 **record**
  `(int x, int z, ClientboundLevelChunkPacketData chunkData, ClientboundLightUpdatePacketData lightData)`，
  带 `STREAM_CODEC`；访问器是 `x()` / `z()` / `chunkData()` / `lightData()`（旧的
  `getX()/getZ()/getChunkData()` 已删除）。`ClientPacketListener` 的
  `handleLevelChunkWithLight`（及 `handleChunkBlocksUpdate`、`handleBlockUpdate`、
  `handleBlockEntityData`、`handleChunksBiomes`、`handleForgetLevelChunk`、
  `handleChunkBatchStart`、`handleChunkBatchFinished`）方法名全部未变，mixin 目标
  继续成立。
- `ClientboundLevelChunkPacketData` 仍是普通类，私有 `byte[] buffer` 字段保留
  （`LevelChunkPacketDataAccessor` 的 `@Accessor("buffer")` 继续有效）；但：
  - `heightmaps` 变为 `Map<Heightmap.Types, long[]>`（不再预编码为 CompoundTag），
    `getHeightmaps()` 返回该 Map；26.3 glue 用
    `Heightmap.Types#getSerializationKey()` 重新组装核心的 1.18 风格
    `Heightmaps` compound。
  - 方块实体回调从 `getBlockEntitiesTagsConsumer(x, z).accept(...)` 改为
    `forEachBlockEntityTag(x, z, output)`，`BlockEntityInfo` 是私有 record。
- **section wire 格式（关键破坏面）**：26.3 `PalettedContainer.Data.write` 先写
  `bits` 字节、再写 palette，再 `writeFixedSizeLongArray(storage.getRaw())`：
  - 不再写 VarInt `longCount`，long 数量由 `bits` 和细胞数（方块 4096 / 生物群系
    64）推导；
  - 单值 palette（bits=0）写 `bits=0 + VarInt id` 后**没有**尾随的 data length
    （旧格式是 `VarInt 0`）；
  - 直接/全局 palette（bits > 8 方块 / > 3 生物群系）不写 palette，只写固定长度的
    packed longs。
  - `LevelChunkSection.write/read` 仍先写 `short nonEmptyBlockCount`，再 blocks、再
    biomes。
  - core 的 `PalettedContainerCodec` 新增 `DataArrayFormat.FIXED_SIZE`（保留
    `VARINT_LENGTH` 兼容 1.20.1..1.21.1），`ChunkSectionCodec.readAll`、
    `DeltaReplayer`（`CHUNK_BIOMES` 的 `RawBiomes` 同样走新 wire 格式）与
    `CanonicalChunkParser.toCanonical(..., format)` 增加格式参数；26.3
    `ExportPipeline` 传 `FIXED_SIZE`，旧目标保持默认 `VARINT_LENGTH`。
    单元测试 `core/.../ModernSectionWireTest.java` 覆盖单值/间接/直接/整 section。

### 4.5 SavedData 存储迁移

- 26.3 删除了 `DimensionDataStorage` 与 `SavedData#save/load`；改为：
  - `net.minecraft.world.level.saveddata.SavedDataType<T>`（`Identifier id`、
    NeoForge 补丁后的 level-aware `Factory<T>`/`Factory<Codec<T>>`、
    `@Nullable DataFixTypes`）；
  - `SavedDataStorage`（`ServerLevel#getDataStorage()` 返回），
    `computeIfAbsent(SavedDataType)` / `get(SavedDataType)` / `set` /
    `scheduleSave()` / **`saveAndJoin()`**（同步落盘）。
  - 文件路径 = `id.withSuffix(".dat").resolveAgainst(<save>/data)` →
    **`<save>/data/<namespace>/<path>.dat`**（26.1 的 `data/` 分命名空间布局）。
  - codec 读写的是文件内 `data` 字段（`readSavedData` 取 `tag.get("data")`）。
- 适配：`SourceMarkData` 改为 `SavedDataType` + `CompoundTag.CODEC` xmap
  (`SourceMark` 仍存于 `data.SourceMark`)，`SourceMarkStore` 用
  `storage.computeIfAbsent(SourceMarkData.TYPE)` + `storage.saveAndJoin()`，数据落到
  `<save>/data/chunkporter/chunkporter_source.dat`。

## 5. 网络 Payload API

- NeoForge 26.3 的 payload API 与 1.21.1 相同（已对 26.3 universal jar javap）：
  `RegisterPayloadHandlersEvent#registrar(String)` → `PayloadRegistrar`，
  `executesOn(HandlerThread.MAIN)`、`playToClient`/`playToServer(Type, StreamCodec, handler)`，
  服务端 `PacketDistributor.sendToPlayer`；payload 仍是
  `CustomPacketPayload` + `StreamCodec<RegistryFriendlyByteBuf, T>` +
  `CustomPacketPayload.Type`（`Identifier.fromNamespaceAndPath`）。
- 唯一漂移：客户端→服务端发送从 `PacketDistributor.sendToServer` 改为
  `net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(...)`
  （旧方法在 26.3 `PacketDistributor` 中已删除）。`ClientTransferReceiver` 的 Ack
  发送已改。
- 五个 payload 类型/线上帧布局（`TransferFrame` 32 KiB 上限、8 帧窗口、ack 驱动、
  30 s 超时）不变；→client payload 上限 1 MiB 的 26.x 说明见附录 A（本任务未实测
  大帧行为）。

## 6. 客户端命令

- 类与包未变：`net.neoforged.neoforge.client.event.RegisterClientCommandsEvent`
  （`getDispatcher()`，新增 `getBuildContext()`）。
- 26.3 `ClientPacketListener#sendCommand(String)` 与 `sendUnattendedCommand` 仍先调用
  `net.neoforged.neoforge.client.ClientCommandHandler.runCommand(command)`，命中即
  return（不发 `ServerboundChatCommandPacket`）；未命中才走服务端。因此
  `ClientCommandHandler` 的注册/本地分派/服务端 export 转发逻辑原样保留。
- 服务端命令权限漂移：`CommandSourceStack#hasPermission(int)` 已删除，改为
  `source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)`
  （`net.minecraft.server.permissions.Permissions`；权限等级 2 = GAMEMASTER）。

## 7. 事件、配置与元数据（FML 12）

| 主题 | 1.21.1（FML 4 / NeoForge 21.1） | 26.3（FML 12 / NeoForge 26.3） |
|---|---|---|
| 事件订阅注解 | `@EventBusSubscriber(modid=..., value=..., bus=Bus.MOD/GAME)` | `@EventBusSubscriber(modid=..., value=...)`；**`bus` 属性被删除**，注解只订阅游戏总线；mod 总线事件在 mod 构造器里 `modEventBus.addListener(...)` 注册（`ClientTransferCleanup` 改为 `register(modEventBus)`） |
| 配置类型 | `ModConfig.Type.COMMON/CLIENT/SERVER` | `LOCAL` / `CLIENT` / `SYNCED` / `STARTUP`（`SERVER` 删除）；配置文件名为 `%s-%s.toml`（`<modid>-local.toml` / `-client.toml` / `-synced.toml` / `-startup.toml`）。`ServerExportConfig` 注册为 **`LOCAL`**（`config/chunkporter-local.toml`），`ClientConfig` 仍为 `CLIENT` |
| 配置规约 | `ModConfigSpec`（`net.neoforged.neoforge.common`） | 同名同包，builder/`ConfigValue` API 未变 |
| 客户端/服务端 tick、登录/登出、命令事件 | `ClientTickEvent.Post`、`ClientPlayerNetworkEvent.LoggingIn/LoggingOut`、`RegisterCommandsEvent`、`PlayerEvent.PlayerLoggedOutEvent`、`ServerTickEvent.Post` | 同名同包（已 javap 核实） |
| `@Mod` 构造器 | `(IEventBus, ModContainer)` | 未变；`ModContainer#registerConfig(Type, IConfigSpec)` 未变 |

## 8. Mixin 与打包

- `chunkporter.mixins.json`：`compatibilityLevel` 从 `JAVA_21` 升到 **`JAVA_25`**
  （sponge-mixin 0.17.5 的兼容级别最大值含 JAVA_25，已 javap 核实）；无 refmap。
- 4 个 mixin 目标类/成员在 26.3 仍存在且成员名不变：
  `ClientPacketListener.handleLevelChunkWithLight`、`ClientboundLevelChunkPacketData.buffer`
  （`@Accessor`）、容器 mixin 的 `AbstractContainerMenu`/`CompoundContainer`/`ItemStack`。
  `ClientPacketListener.handleLevelChunkWithLight` 仍以
  `ClientboundLevelChunkWithLightPacket` 为参数。
- `jar` 任务继续 `from(project(':core').sourceSets.main.output)` 内嵌 core；
  `processResources` 以 UTF-8 展开 `neoforge.mods.toml` 与 `pack.mcmeta`
  （`pack_format: 97`，对应 26.3 resource 97.1）。

## 9. 其他 26.3 API 漂移与 glue 适配（对照编译错误逐项落地）

| 文件/主题 | 1.21.1 写法 | 26.3 适配 |
|---|---|---|
| 标识符 | `net.minecraft.resources.ResourceLocation` | **改名为 `net.minecraft.resources.Identifier`**；`fromNamespaceAndPath`/`tryParse` 同名 |
| `ResourceKey` | `key.location()` | `key.identifier()`（`ResourceKey` 仍存在） |
| 注册表查询 | `RegistryAccess.registryOrThrow(key)`、`Registry.getHolder(key)` | `lookupOrThrow(key)`（返回 `Registry`） / `Registry.get(key)`（返回 `Optional<Holder.Reference<T>>`） |
| `ChunkPos` | 类，`x`/`z` 字段、`asLong(x,z)`、`new ChunkPos(x,z)` | **record**，`x()`/`z()`、`ChunkPos.pack(x,z)`；`new ChunkPos(x,z)` 仍可 |
| `GameProfile`（authlib 10.0.77） | `getName()` | **record**：`name()` |
| `Util` | `net.minecraft.Util` | `net.minecraft.util.Util` |
| `SharedConstants` | `getCurrentVersion().getName()` | `getCurrentVersion().name()` |
| `Minecraft` 屏幕/提示/聊天 | `minecraft.setScreen(...)`、`minecraft.screen`、`getToasts()`、`gui.getChat().addMessage` | `minecraft.gui.setScreen(...)`、`minecraft.gui.screen()`、`minecraft.gui.toastManager()`、`minecraft.gui.hud.getChat().addClientSystemMessage(...)` |
| `Button` | `Button.onPress()` 无参 | `AbstractButton#onPress(InputWithModifiers)`；`Button` 的 `OnPress` 回调仍是无输入处理，暂停菜单委托原按钮用 `vanilla.onPress(null)` 触发原回调 |
| 容器包 | `ClientboundContainerSetContentPacket#getContainerId()/getItems()` | 该包是 record：`containerId()`/`items()`；`ClientboundContainerSetSlotPacket`、`ClientboundOpenScreenPacket`、`ClientboundContainerClosePacket` 仍是类，getter 不变 |
| `ItemStack` NBT | `stack.save(RegistryAccess)` | 无 `save`；用 `ItemStack.OPTIONAL_CODEC` + `RegistryOps.create(NbtOps.INSTANCE, registries)` 编码（数据组件格式 `{id, count, components}`） |
| `Entity` NBT | `entity.saveWithoutId(CompoundTag)` / `entity.save(CompoundTag)` | `saveWithoutId(ValueOutput)` / `save(ValueOutput)`；用 `TagValueOutput.createWithContext(ProblemReporter.DISCARDING, entity.registryAccess())` + `buildResult()`；UUID 存 `UUIDUtil.uuidToIntArray`（`CompoundTag.putUUID` 删除） |
| `CompoundTag`/`Tag` | `getString/getCompound/getList` 直接返回值；`getAllKeys()`；`ByteTag#getAsByte()` 等 | getter 返回 `Optional`，新增 `getStringOr/getCompoundOrEmpty/getListOrEmpty`；`keySet()`/`entrySet()`；`ByteTag/ShortTag/.../StringTag` 变为 record（`value()`），数组 tag 仍有 `getAsByteArray()/getAsIntArray()/getAsLongArray()`；`Tag.TAG_*` 常量仍在但推荐 `instanceof` |
| 世界创建 | `WorldLoader.InitConfig(packConfig, CommandSelection, int)`；`LevelSettings(id, GameType, bool, Difficulty, bool, GameRules, dataConfig)`；`WorldStem#worldData()`；`Minecraft#doWorldLoad(access,packs,stem,true)`；`PrimaryLevelData(settings, options, prop, lifecycle)`；`PrimaryLevelData#setSpawn(BlockPos,float)` | `InitConfig(packConfig, CommandSelection, LevelBasedPermissionSet.GAMEMASTER)`；`LevelSettings(record)` = `(id, GameType, DifficultySettings(difficulty, hardcore, locked), allowCommands, dataConfig)`；`WorldStem#worldDataAndGenSettings().data()`；`doWorldLoad(access,packs,stem,Optional<GameRules>,true)`；`PrimaryLevelData(settings, prop, lifecycle)` + `WorldGenSettings(options, dimensions)`；`setSpawn(LevelData.RespawnData.of(Level.OVERWORLD,pos,angle,0))`；`GameRules` 移到 `net.minecraft.world.level.gamerules` |
| 维度预设 | `RegistryAccess.Frozen` + `registryOrThrow(WORLD_PRESET)` | `context.datapackWorldRegistries()`（`HolderLookup.Provider`）+ `lookupOrThrow(WORLD_PRESET)` → `RegistryLookup#getOrThrow(ResourceKey)`；`WorldDimensions.replaceOverworldGenerator(HolderLookup.Provider, ChunkGenerator)` 未变 |
| `SourceSession.leave` | `minecraft.level.disconnect()` | `ClientLevel#disconnect(Component)` → `minecraft.level.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE)` |
| `SourceMarkStore` | `SavedData.Factory` + `DimensionDataStorage` | `SavedDataType` + `SavedDataStorage`（见 4.5） |
| `ServerExporter` | `ChunkSerializer.write`、`NeoForgeVersion`（`internal.versions`）、`getForcedChunks()` | `SerializableChunkData.copyOf(level, chunk).write()`、`net.neoforged.neoforge.common.NeoForgeVersion`、`getForceLoadedChunks()`、`ChunkPos.pack` |
| 服务端权限 | `source.hasPermission(2)` | `source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)` |
| `ConnectScreen`/`WorldOpenFlows`/`ServerData`/`SystemToast` | 1.21.1 写法 | 签名未变（`ServerData(name, ip, Type.OTHER)`、`openWorld(id,onFail)`、`startConnecting(...,false,null)`、`SystemToast.add(toastManager, PERIODIC_NOTIFICATION, ...)`），仅 `getToasts()` 取法改为 `gui.toastManager()` |

## 10. 已实现 / 已核实 / 延迟

- **已实现并编译**：`neoforge-26.3/` 独立 Gradle 9.2.1 构建（JDK 25 +
  ModDevGradle 2.0.150 + NeoForge 26.3.0.119），全部 57 个源文件完成 26.3 适配
  （标识符/记录类/世界创建/SavedData/26.3 区块 NBT palette/固定长度 section wire/
  payload/GUI/权限/FML 12 事件与配置）；`core` 增加 26.3 固定长度 wire 解析与
  `AnvilChunkConverter` 26.3 palette 归一化，新增单元测试。
- **已核实（源码/javap/metadata）**：26.3 version.json（5023/777/97.1/121.0/Java 25）、
  `SerializableChunkData`、`BlockState.CODEC`/`StateHolder` 的 `id`/`properties`、
  `PalettedContainer` wire/packing、`RegionFileVersion`、世界目录、`SavedDataStorage`、
  26.3 payload/命令/FML 12 API、sponge-mixin JAVA_25、生态版本（NeoForge 26.3.0.119、
  Forge 26.3 recommended 66.1.13、Fabric loader 0.20.1、Fabric API 26.3、Loom 1.19.7）。
- **需要真实游戏验证（延迟，见 `qa/T26/DEFERRED-STATUS.md`）**：客户端进服 26.3
  录制（固定长度 section 解析、batch 核算）、payload 流式传输、容器捕获（数据
  组件物品 NBT）、客户端命令、`/chunkporter import` 新世界创建（26.1 dimensions
  布局 + relight）、`--into-current`、暂停菜单双按钮与返回、服务端 `/chunkporter export`
  及 LZ4 region 读取、mixin 真实注入。
- **T27 待办（已完成，见 §11 与 `qa/T27/`）**：Forge 26.3（66.1.x，ForgeGradle 7 +
  Gradle 9.7.1）、Fabric 26.3（Loader 0.20.1、Loom 1.19 + Gradle 9.8.0、无 mappings 行）
  均已构建+单测通过；26.4 磁盘 biome 粒度与起服回归仍延迟。

## 附录：对附录 A 的核实/修正与未核实清单

- 核实成立：26.x 全部 Java 25；26.3 DataVersion 5023/protocol 777；
  `ClientboundLevelChunkWithLightPacket` 为 record + StreamCodec；section 数据数组
  长度不再线上发送（26.3 源码确认为 `readFixedSizeLongArray`/`writeFixedSizeLongArray`）；
  26.1 世界目录 `dimensions/<ns>/<path>`；region 压缩 1/2/3/4 = gzip/deflate/none/LZ4；
  26.3 方块 palette 改用 `id`/`properties`（默认状态可为字符串）；
  NeoForge payload/命令事件类名未变。
- 修正/补充：
  1. 26.3 的**顶层 `Status` 仍是大写 `"Status"`**（`SerializableChunkData.write`
     与 `getChunkStatusFromTag` 均读 `Status`）；小写 `status` 属 26.4 变化（本任务
     未核实 26.4 jar，仍列未核实）。
  2. 26.3 磁盘区块序列化类不是 `ChunkSerializer`（已删除），而是
     `SerializableChunkData`（record，带 `copyOf/write/parse`）。
  3. 26.3 `ClientboundLevelChunkPacketData.heightmaps` 是
     `Map<Heightmap.Types, long[]>`（不是 CompoundTag）；方块实体用
     `forEachBlockEntityTag` 回调（不是 `getBlockEntitiesTagsConsumer`）。
  4. `BlockState.CODEC` 的 palette 项并非总是 compound：**默认状态是纯字符串**；
     带属性时才是 `{id, properties}`；`properties` 字段名亦为小写。
  5. 26.3 `ChunkPos` 变为 record、`ResourceLocation` 改名 `Identifier`、
     `SavedData` 迁移到 `SavedDataType`/`SavedDataStorage`、FML 12 `ModConfig.Type`
     取消 `SERVER`、`@EventBusSubscriber` 取消 `bus` 属性（附录 A 未覆盖，均由
     26.3 源码/javap 核实并已适配）。**仅限 NeoForge**：Forge 26.3 仍保留
     `ModConfig.Type.SERVER` 和 `@EventBusSubscriber(bus=...)`（见 §11）。
  6. Forge 26.3 recommended 在 2026-12-20 已是 **66.1.13**（附录 A 写 66.1.9→66.1.12）；
     Fabric API 26.3 已有 `0.169.4+26.3`、`0.170.0+26.3`。
- 仍未核实（不属于 T26/T27 目标，留给 T38）：26.4 磁盘 biome 粒度（64→4096，
  线上 protocol 778 已确认但磁盘侧存在信源冲突）；26.3 "new chunk storage format"
  除本文字段级核实外的完整规范（如其它 26.3 工具链特有字段）；26.x 世界高度是否
  有维度级变更（T26 仅验证 overworld 24 sections / minY -4 的默认窗口逻辑未变）；
  26.4.1 正式日期；Parchment 26.x 构建；26.x →client payload 1 MiB 上限的实测；
  26.3 Forge/Fabric 实际起服回归（构建已由 T27 完成，见 §11；起服延迟见
  `qa/T27/DEFERRED-STATUS.md`）。

## 11. T27：Forge 26.3 与 Fabric 26.3 构建与胶水（2026-12-20，`qa/T27/`）

### 11.1 构建链

| 项 | Forge 26.3 | Fabric 26.3 |
|---|---|---|
| 模块 | `forge-26.3/`（独立 Gradle 9.7.1 构建，复用 `../core`） | `fabric-26.3/`（独立 Gradle 9.8.0 构建，复用 `../core`） |
| 插件 | `net.minecraftforge.gradle` 版本 `[7.0.17,8)`（官方 26.3 MDK 写法；**FG7 真实工件是 `net.minecraftforge:forgegradle`**，老坐标 `net.minecraftforge.gradle:ForgeGradle` 只到 6.0.54） | **`net.fabricmc.fabric-loom` 1.19.7**（26.1 起的非重映射插件 id，旧 `fabric-loom` 无 mappings 报 `Configuration 'mappings' has no dependencies`） |
| 目标 | Forge **26.3-66.1.13**（recommended） | fabric-loader **0.20.1** + Fabric API **0.170.0+26.3** |
| 依赖 DSL | `minecraft.dependency('net.minecraftforge:forge:26.3-66.1.13')` + `minecraft.mavenizer(it)`/`fg.forgeMaven`/`fg.minecraftLibsMaven`（MDK 模式） | 26.x 无映射、不重映射：普通 `implementation` 代替 `modImplementation`；`jar` 直接发布（无 remapJar） |
| Java | 25；另需 **JDK 8**（env `JAVA_HOME_8_X64`）供 mcmaven 打补丁 | 25 |

- **ForgeGradle 7 的 mcmaven 流水线**（0.5.21）：拉 26.3 client/server → merge →
  JDK 8 打 access 补丁 → Vineflower 1.12.0 反编译 → 应用 forge patches → 重编译。
  缓存在 `~/.gradle/caches/minecraftforge/forgegradle/mavenizer/`。**坑**：缓存里
  任一库 jar 损坏（本机 fastutil 8.5.18 下载中断）会静默降低反编译类型推断，
  forge patch 对 `Long2ObjectLinkedOpenHashMap` 等产生 reject；删掉坏 jar 重跑即可。
- **Plain-JVM 测试需要手动引导原版注册表**：FG7 没有 MDG `unitTest` 那样的 FML
  测试挂具。forge-26.3 用 JUnit `LauncherSessionListener`（META-INF/services）调用
  `SharedConstants.tryDetectVersion()` + `Bootstrap.bootStrap()`（缺前者报
  "version not set"，缺后者报 "Not bootstrapped"）。
- Gradle 9 无自动 JUnit Platform launcher（同 T26 结论），两个模块都显式加
  `testRuntimeOnly 'org.junit.platform:junit-platform-launcher'`。

### 11.2 加载器层 API 漂移（javap 核实，forge-26.3/universal/fmlcore/javafmllanguage 26.3-66.1.13）

- **eventbus 7.0.6**：`@SubscribeEvent` 移到 `net.minecraftforge.eventbus.api.listener`；
  事件类变为 record（实现 `RecordEvent`）+ 静态 `EventBus BUS`；老
  `net.minecraftforge.eventbus.api.SubscribeEvent` 不存在。
- `TickEvent.ServerTickEvent` 变为抽象父类，订阅 `ServerTickEvent.Post`（等于旧
  END phase）；`ModList.get()` 删除，改 `ModList.getMods()`。
- **FML 12 等价层保留 Forge 专属形态**：`@Mod` 构造器仍注入
  `FMLJavaModLoadingContext`（`context.registerConfig(...)`、`context.getModBusGroup()`
  返回 `BusGroup`）；`ModConfig.Type` 仍有 `SERVER`（Forge 未改 `LOCAL`）；
  `@EventBusSubscriber` 仍有 `bus` 属性（`FORGE/MOD/BOTH`）。即 NeoForge 26.3 的
  §7 差异（LOCAL 取代 SERVER、取消 bus 属性）**不适用于 Forge 26.3**。
- 网络层不变：`ChannelBuilder`/`SimpleChannel`/`CustomPayloadEvent`/`PacketDistributor`
  与 1.21.1 同形（javap universal jar 核实）。
- **Fabric API 26.3**：客户端命令门面 `ClientCommandManager` →
  `ClientCommands`（包不变，`literal/argument` 同名）；`ClientCommandRegistrationCallback`、
  `ClientTickEvents`、`ClientPlayConnectionEvents`、`UseBlockCallback` 未变
  （javap fabric-api-0.170.0+26.3 内嵌模块 jar）。
- **原版 `SavedDataType` 是 4 参 record** `(Identifier, Supplier, Codec,
  @Nullable DataFixTypes)`：Fabric/Forge 传 `null`；仅 NeoForge 补了 3 参重载
  （§4.5 的 NeoForge 写法不可照搬）。
- Minecraft 层漂移与 neoforge-26.3 完全一致（§4/§5/§6/§9），两个模块的胶水即
  forge-1.21.1/fabric-1.21.1 套用这些漂移。

### 11.3 T27 落地状态

- 已实现并编译+单测通过（JDK 25）：`forge-26.3`（29 tests）、`fabric-26.3`
  （7 tests；fabric 模块保持 fabric-1.21.1 的胶水范围：客户端录制/命令/导入，
  NoopRegionWriter，无服务端导出/传输通道/暂停按钮——与 fabric-1.20.1/fabric-1.21.1
  一致）；`:core:test` JDK 17 绿。证据 `qa/T27/`（matrix.txt、最终 clean build 日志、
  verdict、DEFERRED-STATUS.md）。
- 延迟：两个目标的所有需要真实游戏运行的回归（mixin 注入、录制、导出、导入、
  传输通道等），见 `qa/T27/DEFERRED-STATUS.md`。
