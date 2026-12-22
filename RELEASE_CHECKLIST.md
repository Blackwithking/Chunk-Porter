# 发版 / 验收清单 — Chunk Porter `v1.0.0+1.20.1-forge`

> 每次做一个可交付版本，按这个流程走。上传到 Modrinth / CurseForge 需要账号
> 凭据，属于**用户步骤**，agent 不持有、不代传。打 tag / push 也需要用户明确同意。
> 状态更新：2026-12-21（T20 收尾；已勾选项均有仓库内证据）。

## 1. 版本号与元数据

- [x] `gradle.properties`：`mod_version=1.0.0+1.20.1-forge`（1.20.1 里程碑）
- [x] `forge-1.20.1/src/main/resources/META-INF/mods.toml`：modId=`chunkporter`、
      version、displayName、authors、description、license=MIT 均引用 `gradle.properties` 占位符
- [x] `assets/chunkporter/lang/zh_cn.json` 与 `en_us.json` 键完全一致（`qa/T19/lang-parity.txt`：83 keys PARITY OK）
- [x] jar 包含：mods.toml、lang/、`chunkporter.mixins.json`、`chunkporter.refmap.json`、
      `META-INF/MANIFEST.MF` 的 `MixinConfigs: chunkporter.mixins.json`、打包进来的 159 个 `com/chunkporter/core/` 类
      （`qa/T20/jar-check.txt`）

## 2. 构建与测试

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon --console=plain clean build
.\gradlew.bat --no-daemon --console=plain :core:test
.\gradlew.bat --no-daemon --console=plain :forge-1.20.1:build
.\gradlew.bat --no-daemon --console=plain :fabric-1.20.1:build
```

- [x] 全部测试 0 失败（core 444 tests / forge-1.20.1 29 tests；fabric-1.20.1 无测试）
- [x] `grep -r "net.minecraft" core/src` 零命中（core 必须保持零 MC 依赖）
- [x] `jar tf` 检查上述内容 + `META-INF/MANIFEST.MF` 含 `MixinConfigs: chunkporter.mixins.json`
- [x] 产物：`forge-1.20.1/build/libs/chunkporter-1.0.0+1.20.1-forge.jar`
- [x] `forge-qa-harness` 的 jar **绝不**打进发布件（jar 内 `chunkporterqa` 命中数 0）

## 3. 冒烟（真实游戏）

- [x] 客户端放入 `mods/`，启动进入主菜单无崩溃，日志出现 `Chunk Porter (Forge 1.20.1) loaded`
      （`qa/T17/flow-export-import/client-latest.log`、`qa/T18/run10-chunkporter-lines.txt`）
- [x] 单机世界：`/chunkporter export --radius 4` 产出 `.cport`；`/chunkporter info <文件>` 正常
      （`qa/T17/flow-export-import/`、`qa/T17/info/` HARNESS-PASS）
- [x] `/chunkporter import <文件>` 进入新创造世界，方块/方块实体/实体与源一致（`tools/nbtdiff` 语义 diff）
      （`qa/T17/flow-export-import/nbtdiff.txt` + `nbtdiff-ignore-entities.txt`）
- [ ] 暂停菜单：导入世界为双按钮（右半保存退出、左半回到来源）；普通世界与无标记世界为原版单按钮
      —— 布局由 T40 单测与 `qa/T17/pause-buttons/` 截图覆盖；两按钮真实点击返回仍待人工/后续验证
- [x] `--into-current` 生成 `region-backup-*` 并可通过复制备份回滚（T14 模块集成测试：
      `qa/T14/backup-*.txt`、`rollback.txt`；实机点击未单独做）
- [x] 服务端：OP2 `export radius` / `export rect` 成功，非 OP 被拒绝，超上限报错文案含上限与配置键
      （`qa/T17/server-export/` HARNESS-PASS 3/3）

## 4. 自动回归与高压实测

- [x] T17 harness：`qa/T17/verdict-PASS`（8/8 topic HARNESS-PASS），`qa/T17/full-report/` 产物齐全
- [ ] 合成包断言 (a)：未打开过的 Create 机器出现在预检清单
      —— T18 的 367 mod 包里预检列出 347 个 unsynced 容器，但未逐一定位到 Create 机器；留给后续人工确认
- [x] T18 FarmingTales ForgeⅡ（367 mod）高压实测报告 `qa/T18/farmtales-report.md`
      （导出 277 区块 → 导入新世界 → 再导出 280 区块，零崩溃；残余 nbtdiff 差异已逐类归因）

## 5. 文档审计

- [x] `README.md` 命令表逐条与 `core/.../command/Subcommand.java`、`CommandParser.java`、
      `ServerExportCommand.java` 核对（`qa/T20/doc-audit.txt`，0 FAIL）
- [x] `README.md` 保真度分级表逐行对照 `docs/fidelity.md` 与对应 QA 证据文件
- [x] 不实声明检查：不写"已实测通过"除非有 `qa/` 证据；不写 1.13.x 支持
- [x] `docs/commands.md` / `docs/fidelity.md` / `docs/cache.md` / `docs/transfer.md` 链接全部存在

## 6. 发布物料

- [x] `docs/publish/modrinth.md`（双语文案、版本范围 1.20.1、loader=Forge）
- [x] `docs/publish/curseforge.md`（同上）
- [x] `CHANGELOG.md` 记录本版本
- [x] 打 tag `v1.0.0` 并推送 → GitHub Release 已发布（2026-12-22，用户指示；见 §8）
- [ ] **（用户步骤）** 登录 Modrinth / CurseForge 后台上传 `chunkporter-1.0.0+1.20.1-forge.jar`，
      选择 MC 1.20.1、Forge、MIT，粘贴双语文案（用户决定：本次先只在 GitHub 发布）
- [ ] **（用户步骤）** 上传后核对页面：版本号、文件、依赖声明（Forge 无必需依赖）
- [x] 归档本次构建日志与测试报告到 `qa/T20/`

## 7. 提交

- [x] 提交信息遵循 conventional commits（`docs: release engineering for P1 milestone`）
- [x] 未经用户明确同意不 push、不打 tag、不改写历史

## 8. GitHub Release v1.0.0（2026-12-22）

- [x] origin = `https://github.com/Blackwithking/Chunk-Porter.git`，master 已推送
      （含 26.3 修复、README 标注与 CI 修复）；tag `v1.0.0` → `74c82b0`
- [x] 全部目标已构建：根 `clean build` 23 个 jar（9 Fabric + 11 Forge + 3 NeoForge）+ 独立构建 5 个
      （`forge-26.3` / `neoforge-26.3` / `fabric-26.3` 用 JDK 25，`legacy-1.12.2` / `legacy-1.7.10` 用 JDK 8），
      日志在 `qa/release-1.0.0/`
- [x] 发布 `v1.0.0` Release：28 个 jar + `SHA256SUMS.txt`（共 29 个资产），正文
      `docs/publish/release-v1.0.0.md`；资产名用 `docs/publish/targets.md` 的规范名
- [x] README / Release 说明头部标注：代码由 AI 编写；测试尚未完全完成（2026-12-22，仅 1.20.1 Forge
      有完整实机回归）
- [x] 发布过程中发现并修复：`forge-26.3` / `neoforge-26.3` 用 `level.getMinSection()` 编译失败
      （26.3 已改名 `getMinSectionY()`，提交 `b0710cb`）；`gradle.properties` 的机器专用
      toolchain 路径会弄坏 CI，改为用户级/CI 注入（`build.yml` / `release.yml` 装 JDK 8/16/17）
- [ ] Modrinth / CurseForge 上传：本次不发（用户：先在 GitHub 发布）
