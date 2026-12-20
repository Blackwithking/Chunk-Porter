# Era 1.21 适配笔记（1.21.1 vs 1.20.1，首个目标 NeoForge 1.21.1）

本文件是 T24 的产出，记录 1.21.1 相对 1.20.1 的全部已知破坏面、证据来源，以及
`neoforge-1.21.1/` 首个目标与 core 批量包记录路径的实现依据。T25（1.21.1 Forge +
Fabric）与 T39（1.20.2~1.20.6 带）以本文件为起点；任何后续实现发现与本文不符时，
按 T25 约定先修订本文再改代码。

## 1. 核实方法与证据文件

- 1.21.1 目标：NeoForge **21.1.192**（NeoForm `1.21.1-20240808.144430`）。
  核实使用 NFRT 产出的 official-mapped、NeoForge 补丁后整包
  `compiledWithNeoForge_a717d339e13a7cdcf3724bcaeaf59e675e749851_output.jar`
  （manifest：`Implementation-Version: 1.21.1-20240808.144430` /
  `21.1.192`；后续 NFRT 缓存维护按相同输入重建为 `..._74b969a4..._output.jar`）
  配合 NFRT 解压出的 1.21.1 源码（`sourcesWithNeoForge_*.zip`）用于逐类核对。
- 1.20.1 对照：ForgeGradle 缓存中的 official-mapped 包
  `forge-1.20.1-47.3.0_mapped_official_1.20.1.jar`。若要复核，使用当前机器
  `C:\Program Files\Java\jdk-21\bin\javap.exe`（1.20.1 用 JDK 17 的 `javap`）。
- 已落盘证据（均可重跑）：
  - `qa/T24/javap/*.txt` —— T24 起始 WIP 的混淆包 javap 转储（1.21.1 client jar，
    SHA1 `30c73b1c5da787909b2f73340419fdf13b9def88`）。
  - `qa/T24/javap/verified-neoforge-21.1.192-javap.txt` —— 对 official-mapped
    NeoForge 21.1.192 包的 `javap -p` 全文摘录与缺失类计数。
  - `qa/T24/javap/verified-1.20.1-compare.txt` —— 1.20.1 Forge 47.3.0 同项对照。
- 结论中所有类名/方法名/字段名都来自上述 javap 或 1.21.1 反编译源码；未凭记忆
  编造成员名。

### 1.1 修正计划文本中的两处事实错误（已验证，不是实现选择）

1. **`ClientboundChunksPacket` 在 1.20.1 与 1.21.1 都不存在。**
   `jar tf` 在 1.20.1 与 1.21.1 两个包中检索 `ClientboundChunksPacket` 均为 0。
   1.20.2 引入的“批量区块”并不是一个聚合包，而是 **批量起止标记** +
   **逐块普通整包**（见第 3 节）。因此 T24/T39 的记录路径按真实的批量协议设计，
   而不是去找一个不存在的类。
2. **`SerializableChunkData` 在 1.21.1 不存在。**
   1.21.1 仍然是 `net.minecraft.world.level.chunk.storage.ChunkSerializer`；该类
   在 1.21.1 的漂移是 `read(...)` 多了一个 `RegionStorageInfo` 参数
   （见第 4 节）。`SerializableChunkData` 是更晚版本的演进，不能作为 1.21.1 的
   前置事实；若后续目标版本出现该类，以该版本 jar 的 javap 为准再记录。

## 2. 版本、Java 与构建工具链

| 项 | 1.20.1 (Forge 47.3.0) | 1.21.1 (NeoForge 21.1.192) | 证据 |
|---|---|---|---|
| JVM | Java 17 | **Java 21**（`version.json` 的 `java_version=21`；NeoForge 21.1.x 要求 21） | 1.21.1 `version.json`；`neoforge-1.21.1/build.gradle` toolchain 21 |
| 打包格式 | resource 15 / data 18 | resource **34** / data **48** | 1.21.1 `version.json` 的 `pack_version` |
| 协议号 | 763 | **767** | 1.21.1 `version.json` 的 `protocol_version` |
| 映射与运行时名 | ForgeGradle `official` 编译；生产运行时 **SRG**；Mixin 需要 `mixin-mappings.tsrg` → 生成的 `chunkporter.refmap.json` | ModDevGradle 2.x + official mappings；NeoForge 1.21.1 运行时直接使用 **Mojang official 名称**（`javap` 可见 `handleLevelChunkWithLight`、`buffer` 等），**没有 SRG 重混淆、不需要 refmap** | `compiledWithNeoForge` 包 javap；`neoforge-1.21.1/src/main/resources/chunkporter.mixins.json` 无 `refmap` |
| 构建插件 | `net.minecraftforge.gradle` 6.0.54（原 Gradle 8.4 wrapper） | `net.neoforged.moddev` **2.0.99**（要求 Gradle ≥ 8.8；为同时支持全部模块，wrapper 统一升级到 **Gradle 8.14.3**，仍以 JDK 17 启动 Gradle，NeoForge 模块用 Java 21 toolchain） | `forge-1.20.1/build.gradle` vs `neoforge-1.21.1/build.gradle`；`gradle/wrapper/gradle-wrapper.properties` |
| 模组元数据 | `META-INF/mods.toml`，依赖用 `mandatory=true` | **`META-INF/neoforge.mods.toml`**，依赖用 `type="required"`，Mixin 配置用 `[[mixins]] config="chunkporter.mixins.json"` | `neoforge.mods.toml`；NeoForge 自身 `META-INF/neoforge.mods.toml` |
| Loader 版本范围 | `[47,)` | `[4,)`（NeoForge 21.1.x 的 FML loader 主版本为 4） | `neoforge-1.21.1/build.gradle` 的 `loader_version_range` |

Java 21 语言级在 NeoForge 模块里可用（`compatibilityLevel: "JAVA_21"`），但 `core`
仍按 `options.release = 8` 编译，继续纯 Java 8、零 `net.minecraft` 依赖。

### 2.1 国内网络下的依赖解析（T24 实测）

- `https://maven.neoforged.net` 在本机网络被阻断（DNS 污染到 `128.121.243.228` /
  CDN77 `195.181.172.x` SNI 连接重置，`curl` 超时或 35）。
- 根 `build.gradle` 在 `chinaMirrors=true`（默认）时把自动添加的
  `https://maven.neoforged.net/releases/` 重写到 `https://bmclapi2.bangbang93.com/maven/`
  （实测 302 → 可用镜像，`neoforge-21.1.192.pom` / `neoform-1.21.1-*.zip` 均为 200）。
- 两处 BMCLAPI 未覆盖的构件用最小替代源解决，并在 `neoforge-1.21.1/build.gradle`
  与本地仓库中注明来源：
  - `net.neoforged:neoform-runtime:1.0.37:all`：来自
    `https://repo.stellardrift.ca/maven/internal/`；下载后 SHA-1
    `b40f0a4b0a5204977c8ac2cf2e2d5378a681a38a`，与旧 NFRT 缓存记录中的
    action implementation 哈希一致。注意：首次 T24 构建时 NFRT 的周期性缓存维护
    （`Maximum age: 744h`，当前日期 2026-12-20）删除了 2025-07 的 37 个中间结果，
    因此本次实际重新跑了一遍 NeoForm 流水线（`qa/T24/build.log` 可见）；所有
    Minecraft 客户端/服务端/映射/库构件由缓存、BMCLAPI 与 `libraries.minecraft.net`
    正常补齐。
  - `net.neoforged:minecraft-dependencies:1.21.1`：上游只在
    `maven.neoforged.net/mojang-meta` 发布 Gradle module 元数据。把该仓库重写到
    `neoforge-1.21.1/offline-repo`，其中检入的
    `minecraft-dependencies-1.21.1.module` 与 Gradle 缓存
    `metadata-2.107/descriptors/net.neoforged/minecraft-dependencies/1.21.1`
    描述符中的 4 个变体（client/server × java-api/java-runtime）和依赖坐标一致；
    真正的库 jar 仍由正常镜像/缓存解析。
- 构建命令：`./gradlew.bat --no-daemon --console=plain :core:test`、
  `./gradlew.bat --no-daemon --console=plain :neoforge-1.21.1:build`
  （`JAVA_HOME` 指向 JDK 17，NeoForge 模块自身通过 Java toolchain 21 编译）。
  Gradle 8.4 + ModDevGradle 2.0.99 的实测失败原文：
  `To use the NeoForge plugin, please use at least Gradle 8.8. You are currently using Gradle 8.4.`
  因此 T24 把 wrapper 从 8.4 升级到 8.14.3，并回归了 `:forge-1.20.1:build`、
  `:fabric-1.20.1:build` 与 `:core:test`（见 `qa/T24/build.log`）。
  Gradle 8.4 下的失败日志保存在 `qa/T24/gradlew84-core-test.log`。

## 3. 批量区块包：真实协议与记录路径

### 3.1 1.21.1 原始事实（javap + 源码）

1. **类清单**（1.21.1）：不存在 `ClientboundChunksPacket`。存在的相关类是：
   - `net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket`
     （普通整块包，`getX()` / `getZ()` / `getChunkData()` / `getLightData()`），
     内含 `ClientboundLevelChunkPacketData`；
   - `ClientboundChunkBatchStartPacket`（空标记，`INSTANCE`、`STREAM_CODEC`
     为 `ByteBuf` 单位编解码）；
   - `ClientboundChunkBatchFinishedPacket`（record，唯一成员
     `int batchSize`；`batchSize()`）；
   - 客户端回复 `ServerboundChunkBatchReceivedPacket(float desiredChunksPerTick)`
     （`PlayerChunkSender.onChunkBatchReceivedByClient(float)` 消费）。
2. **服务端发送节奏**（1.21.1 `PlayerChunkSender` 源码）：
   - 每个服务器 tick 调 `sendNextChunks(ServerPlayer)`；
   - `desiredChunksPerTick` 初值 9.0，客户端在 `handleChunkBatchFinished` 里用
     `ChunkBatchSizeCalculator` 测量吞吐后回传，夹在 `0.01..64`；
   - `batchQuota` 每 tick 累加 `desiredChunksPerTick`，上限
     `max(1, desiredChunksPerTick)`，向下取整决定本 tick 发多少块；
   - 每次发送：`ClientboundChunkBatchStartPacket` → N × `ClientboundLevelChunkWithLightPacket`
     → `ClientboundChunkBatchFinishedPacket(N)`；
   - 未确认 batch 上限 `maxUnacknowledgedBatches` 初值 1，收到客户端回复后升到 10；
   - **因此一个逻辑上的“待发送区块集合”会跨多个服务器 tick、拆成多个 batch 到达；
     同一个 batch 内的 N 个整块包也分散在同一个 tick 的多个网络包里。**
3. **客户端处理**（1.21.1 `ClientPacketListener` 源码）：
   - `handleLevelChunkWithLight` 在 `PacketUtils.ensureRunningOnSameThread` 后
     **立即** `updateLevelChunk(x, z, packet.getChunkData())`，没有批量聚合/延迟队列；
   - `handleChunkBatchStart` 只调 `chunkBatchSizeCalculator.onBatchStart()`；
   - `handleChunkBatchFinished` 调 `onBatchFinished(packet.batchSize())` 并回发
     `ServerboundChunkBatchReceivedPacket(getDesiredChunksPerTick())`；
   - 即：批量标记只做吞吐流控，**每个区块仍然以独立的
     `ClientboundLevelChunkWithLightPacket` 到达并立即被客户端应用**。
4. **数据载荷未拆帧**：`ClientboundLevelChunkPacketData` 仍保存
   `private final byte[] buffer`、`private final CompoundTag heightmaps`、
   `private final List<BlockEntityInfo> blockEntitiesData`，公开
   `getReadBuffer()` / `getHeightmaps()` / `getBlockEntitiesTagsConsumer(int,int)`。
   记录原始 section 字节的 `@Accessor("buffer")` 方案在 1.21.1 继续成立。

### 3.2 对记录路径的含义（设计结论）

- **不能等 batch 结束再落盘，也不能把“一个 tick 一个 batch”当假设。** 记录器必须
  在收到每个 `ClientboundLevelChunkWithLightPacket` 时立刻生成并提交 baseline：
  这样无论 batch 是否跨 tick、finish 标记是否因断线/切维度而丢失，已到达的区块
  都不会丢。
- **批量标记只做核算与诊断。** 新增 core 类
  `com.chunkporter.core.capture.ChunkBatchTracker`（纯 Java 8）以到达顺序维护：
  - `onBatchStart()`：开始新 batch；若上一个 batch 仍未收到 finish，记为
    `superseded-by-new-batch` 的不完整 batch（已记录帧保留）；
  - `onChunkFrame(x, z)`：每帧已送达 sink 后登记；未处于 batch 时计为
    `unbatchedFrames`（兼容 1.20.1 及更早无批量标记的服务器，不产生 gap）；
  - `onTick()`：客户端 tick 边界只做标注（`batchesSpanningTicks`），**不 flush、
    不丢弃**任何打开的 batch；
  - `onBatchFinished(announcedBatchSize)`：对比 `announcedBatchSize` 与实际收到的
    帧数；不一致记为 gap（`missingFrames = max(0, announced - received)`），
    已收到的帧不回滚；
  - `onSessionEnd()`：退出世界/断线时把未闭合 batch 记为
    `session-ended-mid-batch`；随后 `reset()` 供下个会话使用；
  - `snapshot()` 暴露 `framesReceived/unbatchedFrames/batchesStarted/
    batchesFinished/batchesSpanningTicks/incompleteBatches/duplicateFrames/gaps`。
- **glue 接入**（`neoforge-1.21.1`）：
  - `ChunkPacketCaptureMixin` 在原有 6 个区块 hook 之外新增
    `handleChunkBatchStart`、`handleChunkBatchFinished` 两个 HEAD 注入；
  - `CaptureManager.onLevelChunkWithLight` 先 `target.onBaseline(...)`，再
    `batchTracker.onChunkFrame(x, z)`；
  - `ClientCaptureEvents` 订阅 `ClientTickEvent.Post` 调 `onClientTick()`；
  - gap 只打日志（`chunk batch gap: ... (recorded frames are kept)`），从不删除
    已记录 chunk。
- **canonical / cache 格式无变化**：批量核算不写入 `.cport`、canonical chunk 或
  capture baseline/delta；它只影响记录时机与诊断。
- **测试证据**：`core/src/test/java/com/chunkporter/core/capture/ChunkBatchTrackerTest.java`
  覆盖 8 个场景（跨 tick 4 帧无 gap、announced > received 报缺 3 帧但保留已收到帧、
  新 batch 顶替未闭合 batch、会话中断、无 start 的 finish、无批量标记的旧服务器、
  同 batch 重复坐标、reset）。`qa/T24/batch-edge.txt` 保存实际运行输出。

## 4. 区块数据/序列化 API 漂移

| 1.20.1 | 1.21.1 | 说明 |
|---|---|---|
| `net.minecraft.world.level.chunk.storage.ChunkSerializer.read(ServerLevel, PoiManager, ChunkPos, CompoundTag)` | `ChunkSerializer.read(ServerLevel, PoiManager, **RegionStorageInfo**, ChunkPos, CompoundTag)` | 多了 `RegionStorageInfo`；`write(ServerLevel, ChunkAccess)`、`getChunkTypeFromTag(CompoundTag)`、`packOffsets(ShortList[])` 仍在 |
| `ChunkStatus.ChunkType` | `net.minecraft.world.level.chunk.status.ChunkType`（`getChunkTypeFromTag` 返回此类型） | `ChunkStatus` 移到 `net.minecraft.world.level.chunk.status` 包 |
| `RegionFile(Path, Path, boolean)` / `(Path, Path, RegionFileVersion, boolean)` | `RegionFile(RegionStorageInfo, Path, Path, boolean)` / `(RegionStorageInfo, Path, Path, RegionFileVersion, boolean)` | 第一个参数新增；`getChunkDataInputStream/getChunkDataOutputStream/hasChunk/doesChunkExist/clear/flush/close` 仍在 |
| `RegionFileVersion` 仅有 `VERSION_GZIP/DEFLATE/NONE`（1.20.1） | 新增 `VERSION_LZ4`、`VERSION_CUSTOM`、`fromId(int)`、`configure(String)`、`getSelected()`、`isValidVersion(int)` | 1.21.1 写入默认仍为 `DEFAULT`，读取需能识别 LZ4（1.20.5+ 世界可能出现） |
| `SerializableChunkData` 不存在 | **仍不存在**（见 1.1） | T24 不实现该类的适配 |
| `ClientboundLevelChunkPacketData.BlockEntityInfo`（包私有） | 仍为包私有，字段 `packedXZ, y, type, tag` | 继续走公开回调 `getBlockEntitiesTagsConsumer(x, z)` 的 `BlockEntityTagOutput.accept(BlockPos, BlockEntityType<?>, CompoundTag)`，不反射内部字段 |
| `ClientboundChunksBiomesPacket` | record，`chunkBiomeData()` 返回 `List<ChunkBiomeData>`；`ChunkBiomeData.pos()` / `buffer()` 公开 | 生物群系 delta 逐项照旧 |
| `LevelChunkSection` 生物群系容器 | `PalettedContainer.Strategy.SECTION_BIOMES` 仍为 4×4×4 = 64 项；方块状态仍为 4096 项调色板容器 | 1.18+ 线上 section 布局未变；`core` 的 `PalettedContainerCodec` 无需改动 |

**canonical 影响**：无格式扩展字段。1.21.1 的 section 仍为
`blockCount + block_states(palette/data) + biomes(palette/data)`，方块状态/生物群系
仍以数字 id 出现在原始字节里并由 `RegistrySnapshot` 解析；`DeltaKind` 四种增量
（`block_update` / `section_blocks_update` / `block_entity_data` / `chunk_biomes`）
载荷字段不变。**原则保持：canonical 不变，只适配加载器与接收时序。**

## 5. 网络 Payload API 漂移（Forge SimpleChannel → NeoForge payload）

| 1.20.1 Forge 47.3.0 | 1.21.1 NeoForge 21.1.192 |
|---|---|
| `NetworkRegistry.newSimpleChannel(ResourceLocation, Supplier<String>, Predicate, Predicate)` → `SimpleChannel` | `RegisterPayloadHandlersEvent.registrar(String version)` → `PayloadRegistrar` |
| `messageBuilder(Class, int id, NetworkDirection).encoder(...).decoder(...).consumerMainThread(...).add()`；消息 id 0..4 | `PayloadRegistrar.playToClient(CustomPacketPayload.Type<T>, StreamCodec<? super RegistryFriendlyByteBuf, T>, IPayloadHandler<T>)` / `playToServer(...)`；`registrar.executesOn(HandlerThread.MAIN)` 保持主线程处理（替代 `consumerMainThread`） |
| 消息为普通类 + `encode(FriendlyByteBuf)` / `decode(FriendlyByteBuf)` + 整数 id | 消息实现 `CustomPacketPayload`：`Type<T> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ns, path))`、`type()`，以及 `StreamCodec<RegistryFriendlyByteBuf, T> STREAM_CODEC = CustomPacketPayload.codec(Message::encode, Message::decode)`（`StreamMemberEncoder` + `StreamDecoder`） |
| `NetworkEvent.Context`，`ctx.setPacketHandled(true)`，`ctx.getSender()` | `IPayloadHandler<T>.handle(T payload, IPayloadContext context)`；`context.player()` / `context.reply(...)` / `context.enqueueWork(...)`；无需手工 setPacketHandled |
| `CHANNEL.isRemotePresent(player.connection.connection)` | `player.connection.hasChannel(CustomPacketPayload.Type<?>)`（`ICommonPacketListener.hasChannel` 默认方法） |
| `NetworkRegistry`/`SimpleChannel.send(PacketDistributor.PLAYER.with(...), msg)` | `PacketDistributor.sendToPlayer(ServerPlayer, CustomPacketPayload...)`；客户端上行 `PacketDistributor.sendToServer(CustomPacketPayload...)` |
| 注册时机：mod 构造器调用 `ChunkPorterChannel.register()` | `RegisterPayloadHandlersEvent` 是 `IModBusEvent`；`ChunkPorter(IEventBus, ModContainer)` 里 `modEventBus.addListener(ChunkPorterChannel::registerPayloads)` |
| 频道名 `chunkporter:cport_transfer` | 五个 `CustomPacketPayload.Type`：`chunkporter:header`/`data`/`end`/`ack`/`abort`（位于 `com.chunkporter.neoforge.network`） |

传输层语义（`TransferFrame` 32 KiB 上限、8 帧窗口、ack 驱动、30 s 无 ack 超时、
abort 清理 part 文件）完全留在 core 与 `ServerTransferSession`/`ClientTransferReceiver`，
payload 只做搬运。

## 6. 客户端命令 API

- 类名仍是 `RegisterClientCommandsEvent`，仅包名变为
  `net.neoforged.neoforge.client.event.RegisterClientCommandsEvent`
  （`getDispatcher()` 返回 `CommandDispatcher<CommandSourceStack>`）。
- 本地分派机制仍在 `ClientPacketListener.sendCommand(String)`：
  1.21.1 反编译源码第 2541-2542 行显示 NeoForge 先调用
  `net.neoforged.neoforge.client.ClientCommandHandler.runCommand(command)`，命中
  客户端命令即 return，不再构造 `ServerboundChatCommandPacket` / 签名包；
  `sendUnsignedCommand` 同样先分派客户端命令。因此
  `ClientCommandHandler`（我们的类）继续订阅 `RegisterClientCommandsEvent` 注册
  `/chunkporter` 贪心参数，未命中命令原样发往服务端，逻辑与 1.20.1 一致。
- 其余命令执行器只依赖 vanilla `Commands` / `StringArgumentType`，API 无变化。

## 7. 事件、配置与元数据

| 主题 | 1.20.1 Forge | 1.21.1 NeoForge |
|---|---|---|
| `@SubscribeEvent` | `net.minecraftforge.eventbus.api.SubscribeEvent` | `net.neoforged.bus.api.SubscribeEvent` |
| 自动订阅 | `@Mod.EventBusSubscriber(modid=..., bus=Bus.MOD/FORGE, value=Dist.CLIENT)` | `@EventBusSubscriber(modid=..., bus=EventBusSubscriber.Bus.MOD/GAME, value=Dist.CLIENT)`（`net.neoforged.fml.common.EventBusSubscriber`；默认 GAME） |
| 客户端 tick | `TickEvent.ClientTickEvent` + `event.phase == END` | `ClientTickEvent.Post`（`net.neoforged.neoforge.client.event`） |
| 服务端 tick | `TickEvent.ServerTickEvent` + phase | `ServerTickEvent.Post`（`net.neoforged.neoforge.event.tick`） |
| 玩家登录/登出 | `ClientPlayerNetworkEvent.LoggingIn/LoggingOut` | 同名，包 `net.neoforged.neoforge.client.event` |
| 服务端玩家登出 | `PlayerEvent.PlayerLoggedOutEvent` | 同名，包 `net.neoforged.neoforge.event.entity.player` |
| 右键方块 | `PlayerInteractEvent.RightClickBlock` | 同名，包 `net.neoforged.neoforge.event.entity.player` |
| 屏幕初始化 | `net.minecraftforge.client.event.ScreenEvent.Init.Post`，`getListenersList()/addListener/removeListener` | `net.neoforged.neoforge.client.event.ScreenEvent.Init.Post`，三个方法签名一致 |
| 配置 | `ForgeConfigSpec` + `ModLoadingContext.get().registerConfig(type, spec)` | `ModConfigSpec` + `ModContainer.registerConfig(type, spec)`（mod 构造器注入 `IEventBus` / `ModContainer`） |
| 路径/模组列表/版本 | `net.minecraftforge.fml.loading.FMLPaths`、`net.minecraftforge.fml.ModList`、`net.minecraftforge.versions.forge.ForgeVersion` | `net.neoforged.fml.loading.FMLPaths`、`net.neoforged.fml.ModList`、`net.neoforged.neoforge.internal.versions.neoforge.NeoForgeVersion` |
| 模组信息接口 | `net.minecraftforge.forgespi.language.IModInfo` | `net.neoforged.neoforgespi.language.IModInfo` |

`IModInfo#getVersion()` 在 1.21.1 返回 `org.apache.maven.artifact.versioning.ArtifactVersion`
（1.20.1 为 `String`）；现有代码只做 `modId + "@" + getVersion()` 字符串拼接与
`ModFingerprint`，无需额外转换。

`ModConfigSpec` 的 builder 用法（`comment/define/defineInRange/build`、
`ConfigValue.get()` 在未加载时抛 `IllegalStateException`）与 `ForgeConfigSpec` 相同，
配置键名与默认值不变，`ConfigValidationTest` 的纯函数策略测试可原样保留。

## 8. Mixin 与打包

- 6 个区块/方块实体 hook 在 1.21.1 的方法名与 1.20.1 **完全相同**：
  `handleLevelChunkWithLight`、`handleChunkBlocksUpdate`、`handleBlockUpdate`、
  `handleBlockEntityData`、`handleChunksBiomes`、`handleForgetLevelChunk`；
  新增 `handleChunkBatchStart` / `handleChunkBatchFinished`。
- Mixin 配置：`"package": "com.chunkporter.neoforge.mixin"`,
  `"compatibilityLevel": "JAVA_21"`, 无 `refmap` 字段；配置声明在
  `META-INF/neoforge.mods.toml` 的 `[[mixins]] config="chunkporter.mixins.json"`。
- 容器捕获 mixin（`ContainerCaptureMixin`、`CompoundContainerAccessor`）沿用
  1.20.1 目标；NeoForge 1.21.1 运行在 official 名称下，不再需要 refmap 条目。
- `jar` 任务继续 `from(project(':core').sourceSets.main.output)` 打包 core，
  `processResources` 用 UTF-8 展开 `neoforge.mods.toml` 与 `pack.mcmeta`
  （双语描述中的 CJK 不能按平台字符集处理）。

## 9. 世界创建 / 导入 glue 的 1.21.1 适配

按编译错误与 jar 对照逐项落地（源码见 `neoforge-1.21.1/`）：

| 文件 | 1.20.1 写法 | 1.21.1 适配 |
|---|---|---|
| `world/RegionWriterImpl.java` | `new RegionFile(file, directory, true)` | `new RegionFile(STORAGE_INFO, file, directory, true)`；`STORAGE_INFO = new RegionStorageInfo("chunkporter", Level.OVERWORLD, "chunk")`（`RegionStorageInfo` 是 1.21.1 新增的 record，`RegionFile` 只用它做诊断信息） |
| `world/SourceMarkData.java` | `SavedData.save(CompoundTag)`、`load(CompoundTag)` | `save(CompoundTag, HolderLookup.Provider)`、`load(CompoundTag, HolderLookup.Provider)` |
| `world/SourceMarkStore.java` | `storage.computeIfAbsent(SourceMarkData::load, SourceMarkData::new, name)`、`get(loader, name)` | `SavedData.Factory<SourceMarkData>(SourceMarkData::new, SourceMarkData::load, DataFixTypes.LEVEL)`，再 `computeIfAbsent(FACTORY, name)` / `get(FACTORY, name)` |
| `container/ContainerCaptureManager.java` | `stack.save(new CompoundTag())` | `stack.save(level.registryAccess())`（1.21.1 `ItemStack.save(HolderLookup.Provider)`；`CompoundTag` 上的 NBT 写入改由 `HolderLookup.Provider` 提供注册表上下文） |
| `world/WorldCreator.java` | `minecraft.doWorldLoad(levelId, access, packs, stem, true)` | `minecraft.doWorldLoad(access, packs, stem, true)`（1.21.1 去掉 levelId 首参，id 从 `access.getLevelId()` 取） |
| `world/SourceSession.java` | `minecraft.clearLevel(new GenericDirtMessageScreen(...))` / `clearLevel()` | `minecraft.clearClientLevel(new GenericMessageScreen(...))` / `clearClientLevel(null)`（1.21.1 两个类/方法改名） |
| `client/pause/PauseScreenButtons.java` | 等待保存重开时判断 `screen instanceof GenericDirtMessageScreen` | 改为 `GenericMessageScreen` |
| `client/pause/ReturnToSource.java` | `ConnectScreen.startConnecting(screen, mc, addr, data, false)`；`WorldOpenFlows#loadLevel(screen, id)`；`new ServerData(name, ip, false)`；`SystemToast.SystemToastIds` | `startConnecting(..., false, null)`（尾部 `TransferState`）；`WorldOpenFlows#openWorld(id, onFail)`；`new ServerData(name, ip, ServerData.Type.OTHER)`；`SystemToast.SystemToastId` |
| `world/IntoCurrentImporter.java` | `createWorldOpenFlows().loadLevel(new TitleScreen(), levelId)` | `createWorldOpenFlows().openWorld(levelId, () -> setScreen(new TitleScreen()))` |
| `capture/CaptureManager.java` | `ClientboundForgetLevelChunkPacket#getX()/getZ()` | 该包在 1.21.1 为 record，只有 `pos()`；改取 `packet.pos().x / .z` |
| `world/RelightWaiter.java` | `import net.minecraft.world.level.chunk.ChunkStatus` | `import net.minecraft.world.level.chunk.status.ChunkStatus` |
| 事件订阅注解 | `@EventBusSubscriber(..., bus = Bus.GAME/MOD)` | 注解仍接受 `bus`（默认 `GAME`），但 NeoForge 1.21.1 已标 `@Deprecated(since="1.21.1")`（plan-to-remove）；当前保留显式 `bus` 并仅产生 deprecation 警告 |
| `world/RelightWaiter.java` / `IntoCurrentImporter.java` | `ChunkStatus` 在 `net.minecraft.world.level.chunk` | 改用 `net.minecraft.world.level.chunk.status.ChunkStatus`（其 `ChunkType` 也随包迁移） |
| 测试 `world/RegionWriterIntegrationTest.java` | `new RegionFile(file, regionDir, false)` | 同样补 `RegionStorageInfo` 首参 |

未漂移、可直接复用 1.20.1 逻辑的部分：`WorldLoader.load` 五参签名、
`WorldLoader.InitConfig/PackConfig/DataLoadContext/DataLoadOutput` 记录形状、
`WorldStem` record、`PrimaryLevelData` 构造器、`LevelSettings` 七参构造器、
`WorldOptions.defaultWithRandomSeed()`、`WorldDataConfiguration.DEFAULT`、
`ServerPacksSource.createPackRepository(LevelStorageAccess)`、`LevelStorageSource`
的 `getBaseDir()/levelExists()/validateAndCreateAccess()`、`Minecraft.managedBlock`
（继承自 `BlockableEventLoop`）。1.21.1 的 `RegionFileVersion` 多了 `VERSION_LZ4`，
`RegionWriterImpl` 写新 region 仍走默认版本（`RegionFileVersion.DEFAULT`）；读取
外部世界时由 `RegionFile` 的 `fromId(int)` 自动识别 1.20.5+ 的 LZ4 数据。

容器捕获的 `ContainerCaptureMixin` / `CompoundContainerAccessor`、实体快照
`ClientEntitySnapshotter` / `VanillaNbtConverter`、服务端导出
`ServerExporter` / `ServerExportCommand` 的 vanilla 调用在 1.21.1 保持可用
（`Entity.save(CompoundTag)`、`Entity.getEncodeId()` 仍为 public、
`ChunkSerializer.write(ServerLevel, ChunkAccess)` 未变）；具体以
`qa/T24/build.log` 的最终编译结果为准。

## 10. 已实现 / 已核实 / 延迟

- **已实现并编译通过**（`qa/T24/build.log`，`./gradlew.bat --no-daemon --console=plain clean build`，
  Gradle 8.14.3 wrapper + JDK 17 启动，42 个 task，`BUILD SUCCESSFUL in 55s`）：
  - `core`：382 tests（44 suites，含新增 8 个 `ChunkBatchTrackerTest`），0 失败；
  - `forge-1.20.1`：29 tests，0 失败（Gradle 8.14.3 回归通过）；
  - `fabric-1.20.1`：build 通过（无测试）；
  - `neoforge-1.21.1`：29 tests（ConfigValidationTest 17 + LangParityTest 2 +
    IntoCurrentOfflineProofTest 3 + RegionWriterIntegrationTest 7），0 失败；
    MDG 的 `forgejunitdev` 启动日志确认 ModLauncher 11.0.5 / NeoForge 21.1.192 /
    Java 21.0.3 / Mixin 0.8.7 `Compatibility level set to JAVA_21`，模组列表中
    出现 `Chunk Porter 1.0.0-alpha.1 (chunkporter)` 并打印
    `Chunk Porter (NeoForge 1.21.1) loaded`；
  - `tools` / `forge-qa-harness` 随根 `clean build` 编译通过。
- **需要真实游戏运行验证（本会话无 MCP 游戏启动器，延迟）**：客户端进服后
  批量区块记录全流程、NeoForge payload 流式传输、容器捕获、暂停菜单双按钮、
  世界创建/导入。详细清单见 `qa/T24/DEFERRED-STATUS.md`。
- **未在 T24 范围**：1.21.1 Forge / Fabric（T25）；1.20.2~1.20.6（T39）。
