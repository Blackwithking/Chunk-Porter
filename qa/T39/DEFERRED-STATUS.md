# T39 暂缓项与现场证据状态（1.20.2–1.20.6 带）

本文件是 T39 九个加载器目标的交付状态与暂缓原因的唯一汇总。
构建/测试类证据一律以 `qa/T39/*-build.log` 与 `qa/T39/core-test.log` 为准
（逐目标复现命令见 §5 与 `qa/T39/verdict-PASS.md`）；
游戏内回归证据必须来自 minecraft-mod-mcp 现场跑环，未跑通不得标注 PASS。

## 1. 构建矩阵

| 目标 | 状态 | 证据 |
|---|---|---|
| forge-1.20.2 | 构建通过 | qa/T39/forge-1.20.2-build.log |
| forge-1.20.4 | 构建通过 | qa/T39/forge-1.20.4-build.log |
| forge-1.20.6 | 构建通过（官方名运行时，无 refmap/reobf） | qa/T39/forge-1.20.6-build.log |
| neoforge-1.20.2 | **构建暂缓**（依赖不可达，见 §2） | qa/T39/neoforge-1.20.2/dependency-resolution.log |
| neoforge-1.20.4 | 构建通过 | qa/T39/neoforge-1.20.4-build.log |
| neoforge-1.20.6 | 构建通过 | qa/T39/neoforge-1.20.6-build.log |
| fabric-1.20.2 | 构建通过 | qa/T39/fabric-1.20.2-build.log |
| fabric-1.20.4 | 构建通过 | qa/T39/fabric-1.20.4-build.log |
| fabric-1.20.6 | 构建通过（Loom 要求 Gradle 跑在 JDK 21 上） | qa/T39/fabric-1.20.6-build.log |
| :core:test | 全部通过 | qa/T39/core-test.log |

## 2. neoforge-1.20.2 暂缓原因

- NeoForge 20.2.93 是 1.20.2 线的早期“Neo 开源分家”版本：
  BMCLAPI 及本网络可达镜像上存在 POM/universal/userdev，但缺少
  Gradle module metadata（`.module`）、`neoforge-20.2.93-moddev-config.json`
  与 `neoforge-moddev-bundle` 能力声明；`neoform 1.20.2-20231019.002635`
  同样缺 `.module`。`maven.neoforged.net` 本网络不可达，MDG 2.0.99 与
  1.0.24 均报
  `Unable to find a variant with the requested capability: net.neoforged:neoforge-moddev-bundle`。
  详见 `qa/T39/neoforge-1.20.2/dependency-resolution.log`。
- 处理方式（按计划约定）：1.20.2 的 NeoForge 目标暂缓，由
  **neoforge-1.20.4 覆盖同带机制**。1.20.2 → 1.20.4 的区块协议、批量记录
  路径（ChunkBatchStart / Finished）与网络层一致，NeoForge 侧差异主要在
  FML loader 1.x → 2.x，后续补做一个薄适配即可，代码差异预期极小。
- 补做前置条件：可达镜像出现 20.2.93 的 module metadata / moddev-config，
  或 maven.neoforged.net 恢复可达（可临时用VPN/代理镜像仓库）。

## 3. mcp 启动器环境限制

- 本会话的 mcp 环境无法启动 1.20.2 的 NeoForge 组合，同时 1.20.6 线
  需要 Java 21 客户端，均未做游戏内回归。
- 已做现场验证的替代：真实抓包数据回放/解析用例 + core 单元测试
  （含 ChunkBatchTrackerTest 8 项），见 `qa/T39/batch-gap.txt`。

## 4. 现场游戏内 QA（DEFERRED，未标 PASS）

以下条目全部为 DEFERRED，不得在任何汇总中表述为已通过：

1. 游戏内 live 录制 → 导出 → 导入 → 截图/NBT 比对（九个目标各一轮）。
2. batch-gap 注入实验：在真实会话中截断 batch finish，
   验证缓存中已到帧不回滚（纯逻辑已由 `ChunkBatchTrackerTest` 覆盖）。
3. 1.20.2 NeoForge 现场组合验证（依赖 §2 的构建先落地）。
4. 1.20.6 线 Java 21 客户端下的全流程回归。

补齐方式与其它任务一致：`minecraft-mod-mcp` 起服 + 客户端，
证据落 `qa/T39/<target>/live/`（截图、.cport、NBT diff、日志摘录）。

## 5. 构建复现说明（T39 实跑得出）

- 根构建仍由 **JDK 17** 启动；`forge-1.20.6` / `neoforge-1.20.6` 在 JDK 17 下
  经 Java toolchain 21 编译与运行测试。
- `fabric-1.20.6` 的 Loom 1.10.5 要求 Gradle 自身运行在 **JDK 21**。由于同一
  构建里同时存在 Loom 1.5.8（1.18.2/1.19.2/1.20.1）与 1.10.5，直接配置全部
  子项目会在 `:fabric-1.20.6:remapJar` 报 `LoomGradleExtensionImpl_Decorated
  cannot be cast to LoomGradleExtension`。因此：
  - `settings.gradle` 仅在 `JavaVersion.current() >= 21` 时 include
    `fabric-1.20.6`（JDK 17 根构建默认跳过该模块，其余模块不受影响）；
  - 单模块构建一律加 `--configure-on-demand`，测试/构建命令：
    `JAVA_HOME=<jdk-21> ./gradlew.bat --no-daemon --console=plain
    --configure-on-demand :fabric-1.20.6:build`。
- 不要在多个 worktree 间并发跑 Gradle（Loom 缓存与 ForgeGradle 共享的
  `~/.gradle/caches/forge_gradle` 会互相破坏；本次并行时 BMCLAPI 对
  `mcp_config` 返回 987 字节反爬 HTML 并被缓存成 zip，导致
  `Invalid patcher dependency`。已从官方 `maven.minecraftforge.net` 重新
  下载修复并校验 md5）。T39 的验证全部按模块串行执行。
- 不要在 `JAVA_TOOL_OPTIONS` 中设 `-Dfile.encoding=UTF-8`：Java 17 启动器读
  Gradle worker `@argfile` 会编码错位，测试类报 `ClassNotFoundException`。
