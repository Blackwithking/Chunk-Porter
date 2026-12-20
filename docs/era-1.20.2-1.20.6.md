# Era 1.20.2–1.20.6 适配笔记（T39，批量区块协议首个年代带）

本文件记录 1.20.2 / 1.20.4 / 1.20.6 相对 1.20.1 的构建链、网络协议和
Mixin/API 漂移，以及 T39 九个加载器目标的实际交付状态。所有成员名均以
对应版本实际 jar 的 `javap`、Mojang 官方映射 + MCP tsrg 或编译结果为准；
逐目标的构建结果与暂缓原因以 `qa/T39/DEFERRED-STATUS.md` 为唯一汇总。

## 1. 版本与工具链

| Minecraft | Forge | NeoForge | Fabric API | Java | 说明 |
|---|---|---|---|---|---|
| 1.20.1（对照） | 47.3.0 | 不存在 | 0.92.13+1.20.1 | 17 | 逐块整包，无 batch 起止标记 |
| 1.20.2 | 48.1.0 | 20.2.93 | 0.91.6+1.20.2 | 17 | NeoForge 首个正式带；FML loader 1.x |
| 1.20.4 | 49.2.0 | 20.4.251 | 0.97.3+1.20.4 | 17 | FML loader 2.x；NeoForge payload 1.0（`FriendlyByteBuf`） |
| 1.20.6 | 50.2.1 | 20.6.139 | 0.100.8+1.20.6 | **21** | 1.20.5+ 客户端要求 Java 21；FML loader 3.x |

- **Forge** 目标统一 ForgeGradle **6.0.54**（与 1.20.1 相同），official 映射编译、
  jar 打包 core。1.20.2/1.20.4 仍是 SRG 生产运行时（`universal.jar`）：
  `mixin-mappings.tsrg` 补上了两个批量方法
  `handleChunkBatchStart (…)V m_292715_`、`handleChunkBatchFinished (…)V m_293721_`，
  已用各版本 `forge_gradle/minecraft_repo/versions/<ver>/` 下的
  `client_mappings.txt` + `mcp_mappings.tsrg` 逐条核对（见
  `qa/T39/forge-<ver>-srg.txt`，18/18 OK）。**1.20.6（Forge 50）改用 Mojang
  official 名称运行时**：ForgeGradle 的 `Utils.isOfficialRuntime` 对 >= 1.20.6
  返回 true，不创建 `reobfJar`，因此 `forge-1.20.6` 去掉了 `finalizedBy 'reobfJar'`、
  tsrg 参数和 refmap（Mixin 直接以 official 名称注入，不需要 `mixin-mappings.tsrg`）。
- **NeoForge**：1.20.4/1.20.6 使用 ModDevGradle **2.0.99**（official 名称运行，
  不需要 Forge 式 refmap）。1.20.2 的 NeoForge 组合暂缓，原因见 §4 与
  `qa/T39/DEFERRED-STATUS.md`（20.2.93 与 neoform 1.20.2 在可达镜像上没有
  Gradle module metadata / `moddev-bundle` / `moddev-config`，MDG 2.0.99 与
  1.0.24 都报 `Unable to find a variant with the requested capability:
  net.neoforged:neoforge-moddev-bundle`）。
- **Fabric**：三个目标（1.20.2 / 1.20.4 / 1.20.6）统一用 Loom **1.10.5**
  （Fabric API 0.97.3+1.20.4 由 Loom 1.6.5 构建，Loom 1.5.8 直接拒绝：
  `Mod was built with a newer version of Loom (1.6.5)`；Loom 1.7.4 是 Java 17
  字节码，但在 Gradle 8.14.3 下加载失败：`Problems.forNamespace` 不存在。
  Loom 1.5.8 的 `remapJar` 在 Gradle 8.14.3 下还会把 `build/libs` 的生产 jar
  覆盖成空文件，因此 1.20.2 也升到 1.10.5。Loom 1.10.5 为 Java 17 字节码，
  1.20.6 目标要求 Gradle 运行在 JDK 21 —— 该模块用 `JAVA_HOME=jdk-21` 单独
  启动 wrapper，并带 `--configure-on-demand`：同一构建里 Loom 1.5.8 与 1.10.5
  并存，配置全部子项目会在 `:fabric-1.20.6:remapJar` 报
  `LoomGradleExtensionImpl_Decorated cannot be cast to LoomGradleExtension`。
  `settings.gradle` 仅在 `JavaVersion.current() >= 21` 时 include
  `fabric-1.20.6`，因此默认 JDK 17 根构建不受影响，其余模块仍由 JDK 17 启动）。
  Loom 自动生成 intermediary refmap。
- `neoforge.mods.toml` 的 loader 范围分别为 `[1,)`、`[2,)`、`[3,)`；
  `mods.toml`（Forge）的 `loaderVersion` 为 `[48,)`、`[49,)`、`[50,)`；
  `pack.mcmeta` 的 resource `pack_format` 为 18 / 22 / 34；
  `ChunkNbtComposer.DATA_VERSION` 为 **3578 / 3700 / 3839**
  （真实缓存里 1.20.1 区块的 3465 在导入时重标为目标版本；测试契约已改为
  显式断言写出区块的 DataVersion = 目标版本，而不是原来的“与来源相等”）。
- 根 Gradle 仍由 JDK 17 启动；1.20.6 模块通过 Java toolchain 21 编译。

## 2. 批量区块协议（不是聚合包）

1.20.2 起不存在 `ClientboundChunksPacket`。真实序列为：

`ClientboundChunkBatchStartPacket` → N × `ClientboundLevelChunkWithLightPacket`
→ `ClientboundChunkBatchFinishedPacket(batchSize)`。

每个整块包仍是独立的 section 字节载荷，仍由 `handleLevelChunkWithLight` 处理。
因此记录器不能等待 batch finish 才落盘：收到整块包时立即调用
`target.onBaseline(...)`，随后才调用 core `ChunkBatchTracker.onChunkFrame(x,z)`。

各加载器在原有 6 个 hook 上新增：

- `handleChunkBatchStart(ClientboundChunkBatchStartPacket)`，HEAD 旁路；
- `handleChunkBatchFinished(ClientboundChunkBatchFinishedPacket)`，HEAD 旁路，
  传入 `packet.batchSize()`；
- 客户端 tick：Forge `TickEvent.ClientTickEvent`（`Phase.END`）、
  NeoForge 20.4 `TickEvent.ClientTickEvent`（`Phase.END`）、NeoForge 20.6
  `ClientTickEvent.Post`、Fabric `ClientTickEvents.END_CLIENT_TICK`，只标注
  tick 边界；
- 断线调用 `onSessionEnd()`，输出未闭合 batch 的会话诊断。

核算字段为 `framesReceived`、`unbatchedFrames`、`batchesStarted`、
`batchesFinished`、`batchesSpanningTicks`、`incompleteBatches`、`duplicateFrames`、
`gaps`。announced 大于 received 时只记录 gap，已记录 baseline 不删除；新 start
顶替未闭合 batch、会话中断、无 start 的 finish、同 batch 重复坐标均由 core
状态机处理。证据见 `qa/T39/batch-gap.txt`（`ChunkBatchTrackerTest` 8/8 通过）。

## 3. 成员/API 漂移（逐版本实编译确认）

### 3.1 Forge 1.20.2–1.20.6（FML）

- 旧 `NetworkRegistry.newSimpleChannel` / `SimpleChannel`（旧包
  `net.minecraftforge.network.simple`）/ `NetworkEvent.Context` 在 Forge 48 起
  被移除。新 API：
  `ChannelBuilder.named(ResourceLocation).networkProtocolVersion(1).simpleChannel()`；
  `CHANNEL.messageBuilder(Class, id, NetworkDirection.PLAY_TO_CLIENT|PLAY_TO_SERVER)
  .encoder(...).decoder(...).consumerMainThread((msg, CustomPayloadEvent.Context ctx) -> ...).add()`；
  `CHANNEL.send(msg, PacketDistributor.PLAYER.with(player))`；
  `CHANNEL.send(msg, PacketDistributor.SERVER.noArg())`；
  `CHANNEL.isRemotePresent(player.connection.getConnection())`
  （`ServerCommonPacketListenerImpl.connection` 是 protected，不能直接访问字段）。
- `ServerData` 构造改为 `new ServerData(name, address, ServerData.Type.OTHER)`
  （第三参从 boolean `isLan` 变为 `ServerData.Type` 枚举）。
- `DimensionDataStorage` 改为 `computeIfAbsent(SavedData.Factory<T>, String)` /
  `get(SavedData.Factory<T>, String)`；`SavedData.Factory` 是 record：
  `new SavedData.Factory<>(Ctor, Loader, DataFixTypes.LEVEL)`（1.20.2–1.20.4 的
  Loader 是 `Function<CompoundTag,T>`；1.20.5+ 的变体由 NeoForge/Fabric 模块
  使用 `BiFunction<CompoundTag, HolderLookup.Provider, T>`）。
- `Minecraft.clearLevel(...)` 在 1.20.2 改名 `clearClientLevel(Screen)`；
  `GenericDirtMessageScreen` 在 1.20.5 改为 `GenericMessageScreen`。
- `ItemStack.save`：1.20.2–1.20.4 是 `save(CompoundTag)`；1.20.5+ 是
  `save(HolderLookup.Provider)`（`RegistryAccess` 可直接传入）。
- `RegionFile`：1.20.2–1.20.4 为 `new RegionFile(file, directory, sync)`；
  1.20.5+ 改为 `new RegionFile(RegionStorageInfo, file, directory, sync)`。
- `RelightWaiter`：`ChunkStatus` 在 1.20.2–1.20.4 是
  `net.minecraft.world.level.chunk.ChunkStatus`，1.20.5 起（含 1.20.6、1.21）
  在 `net.minecraft.world.level.chunk.status.ChunkStatus`。
- 1.20.4 的 `WorldOpenFlows` 没有 `loadLevel(Screen,String)` 也没有 `openWorld`，
  只能用 `checkForBackupAndLoad(levelId, onFail)`；
  `Minecraft.doWorldLoad` 为 4 参（`LevelAccess, PackRepository, WorldStem, boolean`，
  1.20.2 还有前导 levelId 的 5 参）；`SystemToast.SystemToastId` 为单数
  （1.20.2 是复数的 `SystemToastIds`）；`ConnectScreen.startConnecting` 为 5 参
  （1.20.2/1.20.4；1.21 才多出 TransferState 参数）。
- 1.20.2 的 `ClientboundForgetLevelChunkPacket` 已有 record `pos()`；
  `ClientboundChunkBatchFinishedPacket.batchSize()` 与
  `ClientboundChunkBatchStartPacket` 在两个版本中都存在（官方映射核对）。
- `ServerboundChatCommandPacket(String)` 是 1.21 的构造；1.20.x 转发操作员导出
  命令用 `player.connection.sendCommand(String)`（1.20.1 是
  `sendUnsignedCommand`）。
- 1.20.6 的整块包结构不变；`ResourceLocation` 在 1.20.2–1.20.6 都用
  `new ResourceLocation(ns, path)`（`fromNamespaceAndPath` 是 1.21+ 的工厂，
  1.20.6 编译报 `cannot find symbol: method fromNamespaceAndPath`）。

### 3.2 NeoForge 20.4（FML 2.x / payload 1.0）

- 注解是嵌套的 `@Mod.EventBusSubscriber`（`Mod.EventBusSubscriber.Bus.FORGE` /
  `Bus.MOD`），没有顶层 `net.neoforged.fml.common.EventBusSubscriber`（FML 3 才
  移出）。
- 客户端/服务端 tick：`net.neoforged.neoforge.event.TickEvent.ClientTickEvent` /
  `TickEvent.ServerTickEvent`（带 `phase`）；`event.tick.ServerTickEvent.Post`
  是 20.6+ 的 API。
- 配置注册：`ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, SPEC)`
  （`ModContainer.registerConfig` 是 FML 3+）。
- 网络：`RegisterPayloadHandlerEvent`（单数），
  `event.registrar(version).play(ResourceLocation, FriendlyByteBuf.Reader<T>,
  Consumer<IDirectionAwarePayloadHandlerBuilder<T, IPlayPayloadHandler<T>>>)`；
  payload 实现 `CustomPacketPayload` 的 `write(FriendlyByteBuf)` + `id()`
  （没有 `StreamCodec` / `Type<>`，那是 1.20.5+ 的类）；
  处理器是 `(payload, PlayPayloadContext context)`，主线程调度用
  `context.workHandler().submitAsync(...)`，玩家用 `context.player().orElse(null)`；
  发送用 `PacketDistributor.PLAYER.with(player).send(payload)`（服务端→客户端）
  与 `PacketDistributor.SERVER.noArg().send(payload)`（ack）；
  在线检测用 `NetworkRegistry.getInstance().isConnected(player.connection, resourceLocation)`。

### 3.3 NeoForge 20.6（FML 3.x）

- API 与 1.21.1 接近：`RegisterPayloadHandlersEvent`（复数）+
  `PayloadRegistrar.executesOn(HandlerThread.MAIN)` +
  `playToClient(Type, StreamCodec, handler)` / `playToServer(...)`，
  `IPayloadContext.player()` 直接返回 `Player`，`PacketDistributor.sendToPlayer` /
  `sendToServer`，`ICommonPacketListener.hasChannel(Type)`。
- 与 1.21.1 的差别：`EventBusSubscriber` 仍有 `bus()`（默认 `Bus.GAME`，
  `Bus.MOD` 用于 mod 总线）；`ChunkStatus` 仍在
  `net.minecraft.world.level.chunk`；`ModContainer.registerConfig` 已存在。

### 3.4 Fabric 1.20.2–1.20.6

- Loom 模块沿用 Fabric 侧自己的配置/缓存实现（没有 ForgeConfigSpec/ClientConfig；
  `cacheRoot()` 只认 `-Dchunkporter.cache.dir` 与默认
  `<gameDir>/chunkporter/cache`，`DiskCaptureRepository` 使用 2 参构造）。
- 1.20.2 的 `DimensionDataStorage` 同样改为 `SavedData.Factory`；
  `Minecraft.clearClientLevel(Screen)` 取代 `clearLevel`;
  `fabric.mod.json` 的 `minecraft` 依赖为 `~1.20.2` / `~1.20.4` / `~1.20.6`，
  1.20.6 的 `java` 为 `>=21`、mixin `compatibilityLevel` 为 `JAVA_21`。

## 4. 构建链与依赖解析（实际踩到的坑）

- **BMCLAPI 缺 Gradle module metadata**：
  - `net.neoforged:neoforge:20.2.93` 在 BMCLAPI 上只有 POM/universal/userdev，
    没有 `.module` 与 `neoforge-20.2.93-moddev-config.json`；`neoform` 的
    `1.20.2-20231019.002635` 同样只有 zip、没有 `.module`，Stellar 也没有 20.2
    元数据；`maven.neoforged.net` 在本网络不可达；NeoGradle 插件不在可达仓库。
    MDG 2.0.99 与 MDG 1.0.24 都要求 `neoforge-moddev-bundle` 能力 →
    该组合记录为 **暂缓**（`qa/T39/neoforge-1.20.2/dependency-resolution.log`）。
  - 20.4/20.6 的 `neoforge` 与 `neoform` 的 `.module` 由
    `https://repo.stellardrift.ca/maven/internal/` 提供，而 `neoform-*.zip`
    只在 BMCLAPI：在 `StellarDriftInternal` 仓库上配置
    `artifactUrls 'https://bmclapi2.bangbang93.com/maven/'`，两者自动拼合。
- **`minecraft-dependencies`**：mojang-meta 被根构建重写到
  `neoforge-1.21.1/offline-repo`；20.4/20.6 需要各自的
  `minecraft-dependencies-<ver>.module`，由官方 version JSON 的
  `libraries` 中无 classifier 的 `group:artifact:version` 生成（client/server ×
  compile/runtime 四个 variant；jvm.version 17/21）。本地仓库必须显式
  `metadataSources { gradleMetadata() }`，否则 Gradle 只在别处找 `.pom`。
- **NFRT 直接下载 maven.neoforged.net**：MDG 的 `createMinecraftArtifacts`
  在 `recompile` 节点会用 NFRT 自己下载 `config.json` 列出的库，不走 Gradle
  镜像。预置 `~/.gradle/caches/neoformruntime/artifacts/<group>/<artifact>/<version>/<file>`
  后构建通过（先复用 Gradle modules-2 缓存，缺的从 BMCLAPI 取）。
- **configure-on-demand 与 core 打包**：ForgeGradle/Fabric 的
  `from(project(':core').sourceSets.main.output)` 在 `--configure-on-demand` 下
  会因 `:core` 未被求值而失败；T39 的 9 个模块改为
  `dependsOn ':core:classes'` + `from(project(':core').file('build/classes/java/main'))`
  （+ resources），这样单模块构建可以带 `--configure-on-demand`，不再每次配置所有
  Loom 模块。
- **测试 worker 与中文路径**：不要在 `JAVA_TOOL_OPTIONS` 里加
  `-Dfile.encoding=UTF-8` —— Java 17 启动器读取 Gradle worker 的 `@argfile`
  时编码错位，测试类会 `ClassNotFoundException`。只加
  `-Duser.language=en -Duser.country=US` 读取英文编译错误即可。
- **并行构建**：多个 Gradle 同时配置 Loom 会互相破坏缓存
  （`fabric-loom\1.20.4\minecraft-client.jar` 丢失 / 锁文件重建）；ForgeGradle 共享
  的 `~/.gradle/caches/forge_gradle/maven_downloader` 也可能被镜像异常响应污染：
  本次并行时 BMCLAPI 对若干 `mcp_config` 请求返回 987 字节反爬 HTML 并被当成 zip
  缓存，触发 `Invalid patcher dependency`。已从官方 `maven.minecraftforge.net`
  重新下载并校验 md5 修复。T39 的验证全部串行执行。
- **neoforge.mods.toml / mods.toml 资源**：`processResources` 用 UTF-8 展开，
  `gradle.properties` 的 CJK 描述用 `\uXXXX` 转义（同 1.20.1）。

## 5. 交付与证据

逐目标状态以 `qa/T39/DEFERRED-STATUS.md` 为唯一汇总；完整命令与退出码汇总见
`qa/T39/verdict-PASS.md` 与 `qa/T39/core-test.log`，每个目标另有
`qa/T39/<module>-build.log`（JDK 17 根配置冒烟：`qa/T39/root-config-check.log`）。
批量缺口/未闭合 batch 的证据见 `qa/T39/batch-gap.txt`；SRG 逐条核对见
`qa/T39/forge-<ver>-srg.txt`。所有 live 回归因本会话没有 MCP 游戏启动器而
标为 **DEFERRED**（不算通过，也不算失败），逐项列在 `DEFERRED-STATUS.md`。
