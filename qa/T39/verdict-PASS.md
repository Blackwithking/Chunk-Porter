# T39 构建与测试门验证结论（verdict-PASS）

## 结论

T39 的构建/测试门禁通过：九个目标里 **8 个构建+测试全绿**，`neoforge-1.20.2`
因可达镜像缺 NeoForge 20.2.93 的 Gradle module metadata / moddev-bundle 按计划
**暂缓**（由 `neoforge-1.20.4` 覆盖同带机制），详见 `qa/T39/DEFERRED-STATUS.md`。
`:core:test` 全绿。

本 verdict 仅覆盖 **构建/单元测试门禁**，不含任何游戏内 live 验证——所有 live
回归全部 DEFERRED，未在任何汇总中标注 PASS（见 `DEFERRED-STATUS.md` §4）。

## 逐目标结果与日志

| 目标 | 结果 | 日志 |
|---|---|---|
| forge-1.20.2 | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/forge-1.20.2-build.log` |
| forge-1.20.4 | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/forge-1.20.4-build.log` |
| forge-1.20.6 | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/forge-1.20.6-build.log` |
| neoforge-1.20.2 | **暂缓**（依赖不可达，非代码） | `qa/T39/neoforge-1.20.2/dependency-resolution.log` |
| neoforge-1.20.4 | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/neoforge-1.20.4-build.log` |
| neoforge-1.20.6 | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/neoforge-1.20.6-build.log` |
| fabric-1.20.2 | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/fabric-1.20.2-build.log` |
| fabric-1.20.4 | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/fabric-1.20.4-build.log` |
| fabric-1.20.6 | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/fabric-1.20.6-build.log` |
| :core:test | BUILD SUCCESSFUL (EXIT=0) | `qa/T39/core-test.log` |

## 复现命令

JDK 17（`JAVA_HOME=C:\Program Files\Java\jdk-17`）：

```
gradlew.bat --no-daemon --console=plain --configure-on-demand :core:test
gradlew.bat --no-daemon --console=plain --configure-on-demand :forge-1.20.2:build
gradlew.bat --no-daemon --console=plain --configure-on-demand :forge-1.20.4:build
gradlew.bat --no-daemon --console=plain --configure-on-demand :neoforge-1.20.4:build
gradlew.bat --no-daemon --console=plain --configure-on-demand :fabric-1.20.2:build
gradlew.bat --no-daemon --console=plain --configure-on-demand :fabric-1.20.4:build
gradlew.bat --no-daemon --console=plain --max-workers=2 :forge-1.20.6:build
gradlew.bat --no-daemon --console=plain --max-workers=2 :neoforge-1.20.6:build
```

JDK 21（`JAVA_HOME=C:\Program Files\Java\jdk-21`，Loom 1.10.5 对 1.20.6 要求
Gradle 自身运行在 Java 21 上）：

```
gradlew.bat --no-daemon --console=plain --configure-on-demand :fabric-1.20.6:build
```

- `settings.gradle` 只在 `JavaVersion.current() >= 21` 时 include `fabric-1.20.6`，
  因此 JDK 17 根构建不会被该模块的 Loom 配置阶段打断。
- 单模块构建必须带 `--configure-on-demand`：同一构建里并存 Loom 1.5.8 与
  1.10.5 时，配置全部子项目会在 `:fabric-1.20.6:remapJar` 报
  `LoomGradleExtensionImpl_Decorated cannot be cast to LoomGradleExtension`。
- 根配置冒烟（无 `--configure-on-demand`）：`qa/T39/root-config-check.log`。

## 其他证据

- 批量区块（batch gap）机制与未闭合批次不回滚：`qa/T39/batch-gap.txt` +
  `ChunkBatchTrackerTest`（8/8 PASS，含在 `qa/T39/core-test.log`）。
- SRG 名称逐条核对：`qa/T39/forge-1.20.2-srg.txt`、`qa/T39/forge-1.20.4-srg.txt`。
- neoforge-1.20.2 依赖解析失败现场：`qa/T39/neoforge-1.20.2/dependency-resolution.log`。
- 暂缓项与 live QA 状态以 `qa/T39/DEFERRED-STATUS.md` 为准。
