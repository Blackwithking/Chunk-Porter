# F2 代码质量审查报告（2026-12-22，master HEAD e843c37）

方法：纯静态审查（Python 脚本 grep/逐文件读取，未编译、未运行 gradle、未改动任何源码）。
延续 2026-12-21 的静态审查笔记（master 8b5f02e），本报告覆盖新增的 1.16.5/1.17.1/1.20.x~26.x 各带与句柄复查。

---

## 检查 1：core 分层 —— **PASS**

- `core/src`（171 个 .java，main+test）对 `net.minecraft` 引用：**0 命中**。
- Java 8 合规：`core/build.gradle` 明确 `options.release = 8`（`core/build.gradle:16`）。全文扫描 `var`/`List.of`/`Map.of`/`record` 声明等 Java 9+ 语法：0 个真实命中（`import java.time.*` 为 Java 8 标准库，合法；grep 命中的 "record" 全部是 javadoc/字符串中的英文单词，非 record 声明）。
- 依赖方向：`core/build.gradle` 的 dependencies 仅有 JUnit，无任何适配器反向依赖；`forge-1.20.1/build.gradle` 与 `fabric-1.20.1/build.gradle` 均 `implementation project(':core')` 并在 jar 中 `from(project(':core').sourceSets.main.output)` 打包 core 类。core 不被任何 core 文件引用 MC 类，方向正确。

## 检查 2：Mixin 无行为改写 —— **PASS**

- 26 个版本模块共 108 个 mixin 命名 .java 文件（每模块 3~4 个：ChunkPacketCaptureMixin / ContainerCaptureMixin 等）。
- 行为改写型注解 `@Redirect / @Overwrite / @ModifyConstant / @ModifyVariable / @ModifyArg(s) / @ModifyExpressionValue / @ModifyReturnValue / @WrapOperation / @WrapWithCondition`：**0 命中**。
- 全部 injector 统一写法 `@Inject(method=..., at=@At("HEAD"), cancellable = false)`（约 398 处，显式 `cancellable = false`）；全仓无任何 `ci.cancel()` / `.cancel()` 调用 —— 纯旁路观察，与 T4 的"禁止修改原方法行为"约束一致。1.12.2 / 1.7.10 无 mixin（走 coremod/transformer 路径，不在本检查范围）。

## 检查 3：防御性噪音 / 死代码 / 重复胶水 —— **PASS（有已知债务，见下）**

- 空 catch / 吞异常：0 个无注释的空 catch。抽验的全部 "ignored" catch 均为 best-effort 关闭且带理由注释（如 `neoforge-1.21.1/.../world/CreatedWorld.java:150,155` "closing a failed stem must not mask the original failure"；`network/ServerTransferSession.java:142` "Closing a read handle is best effort"）——属于正当用法，非噪音。
- 广谱 `catch (Exception|Throwable)`：163 个文件存在，集中在网络层（`ChunkPorterChannel`、`ClientTransferReceiver`）与 `WorldCreator`。抽验场景（网络线程必须存活、世界创建失败路径）合理；未发现逐异常吞掉后再静默继续的 bug 模式。
- TODO/FIXME/XXX：0。
- **重复胶水（已登记债务，量级比 AGENTS.md 记载更大）**：AGENTS.md 只写了 fabric-1.20.1 与 forge 重复 WorldCreator 等 6 类；实际每个世界创建类在 **27~29 个模块各有一份副本**：
  - `WorldCreator` 27 份、`CreatedWorld` 29 份、`SourceMarkStore` 27 份、`SourceSession` 27 份、`RegionWriter` 27 份（覆盖全部 forge-1.14.4~26.3 / fabric-1.16.5~26.3 / neoforge-1.20.2~26.3 / legacy-1.12.2、legacy-1.7.10）。
  - forge-1.20.1 与 fabric-1.20.1 的 `WorldCreator` 剥掉 package/import 后**逐字节相同**（11907/11908 字节）；forge-1.20.1 与 forge-1.21.1 的副本已开始漂移（9978 vs 10033 字符）；`SourceMarkStore` 1.20.1 vs 1.20.4 也已漂移（2479 vs 2664 字符）——漂移是真实存在的，不是理论风险。
  - AGENTS.md 的"Known debt"条目范围过窄（只提 fabric-1.20.1），建议扩条目或在 F4 之后单开提取任务。

## 检查 4：资源释放 —— **PASS**

- `core/.../anvil/AnvilRegionWriter.java`：readExisting 的 `RandomAccessFile` finally close（:208-209）；写出 `RandomAccessFile out` finally close（:292-293）；压缩流 finally close（:137-138、:257-258）。
- `core/.../anvil/AnvilRegionReader.java`：长驻 raf 由 `close()` 统一关闭，单次流 finally 关闭（与 12-21 笔记一致，未回归）。
- `core/.../cache/CacheEntryCodec.java`、`CportReader.java:49`、`CportWriter.java:64`：全部 try-with-resources。
- `core/.../cache/DiskCaptureRepository.java`：`close()`（:290-296）幂等（`closed` 标志），`flusher.shutdownNow()` 停后台单线程 flusher（:86-88、:141）。
- `core/.../legacyid/LegacyLevelDat.java:151-155、:162-166`：OutputStream/InputStream 用 try/finally 关闭。小瑕疵（Java 6 风格而非 try-with-resources；`:162` 若 `new GZIPInputStream(Files.newInputStream(...))` 构造中抛异常，内层流不被关闭——GZIPInputStream 构造失败时会关闭其底层流，故实际无泄漏，仅风格问题）。
- 适配器层抽验（neoforge-1.21.1 `ServerTransferSession.close` 等）同样 finally/try-with-resources 模式，无发现泄漏。

---

## 结论

四个检查区全部 PASS。遗留债务（诚实清单）：

1. **世界创建胶水 ×5 类 ×27~29 模块副本，且已实际漂移**（AGENTS.md 仅登记了 fabric-1.20.1 一处，范围过窄）——最大的静态质量债务，任何逻辑修复需改 27+ 份拷贝。
2. `LegacyLevelDat` 末段使用旧式 try/finally（无实际泄漏，风格项）。
3. 网络层/世界创建层广谱 catch 较多（163 文件），场景上可辩护，但缺少按异常类型的精细处理，属可选改进。
4. F3/F5 发现的 delta 序列并发乱序（CaptureManager AtomicLong 取号与投递非原子）——归 F5 修，不在本报告范围，但 20+ 份 `CaptureManager` 副本意味着修复也需多模块同步，与债务 1 同源。
