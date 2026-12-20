# 发版 / 验收清单 — Chunk Porter `v1.0.0+1.20.1-forge`

> 每次做一个可交付版本，按这个流程走。上传到 Modrinth / CurseForge 需要账号
> 凭据，属于**用户步骤**，agent 不持有、不代传。

## 1. 版本号与元数据

- [ ] `gradle.properties`：`mod_version=1.0.0+1.20.1-forge`（1.20.1 里程碑）
- [ ] `forge-1.20.1/src/main/resources/META-INF/mods.toml`：modId=`chunkporter`、
      version、displayName、authors、description、license=MIT 与 `gradle.properties` 一致
- [ ] `assets/chunkporter/lang/zh_cn.json` 与 `en_us.json` 键完全一致（`qa/T19/lang-parity.txt`）
- [ ] jar 包含：mods.toml、lang/、`chunkporter.mixins.json`、`chunkporter.refmap.json`、
      `META-INF/MANIFEST.MF` 的 `MixinConfigs`、打包进来的 `core` 类

## 2. 构建与测试

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon --console=plain clean build
.\gradlew.bat --no-daemon --console=plain :core:test
.\gradlew.bat --no-daemon --console=plain :forge-1.20.1:build
.\gradlew.bat --no-daemon --console=plain :fabric-1.20.1:build
```

- [ ] 全部测试 0 失败（core / forge / fabric）
- [ ] `grep -r "net.minecraft" core/src` 零命中（core 必须保持零 MC 依赖）
- [ ] `jar tf` 检查上述内容 + `META-INF/MANIFEST.MF` 含 `MixinConfigs: chunkporter.mixins.json`
- [ ] 产物：`forge-1.20.1/build/libs/chunkporter-1.0.0+1.20.1-forge.jar`
- [ ] `forge-qa-harness` 的 jar **绝不**打进发布件

## 3. 冒烟（真实游戏）

- [ ] 客户端放入 `mods/`，启动进入主菜单无崩溃，日志出现 `Chunk Porter (Forge 1.20.1) loaded`
- [ ] 单机世界：`/chunkporter export --radius 4` 产出 `.cport`；`/chunkporter info <文件>` 正常
- [ ] `/chunkporter import <文件>` 进入新创造世界，方块/方块实体/实体与源一致（`tools/nbtdiff` 语义 diff）
- [ ] 暂停菜单：导入世界为双按钮（右半保存退出、左半回到来源）；普通世界与无标记世界为原版单按钮
- [ ] `--into-current` 生成 `region-backup-*` 并可通过复制备份回滚
- [ ] 服务端：OP2 `export radius` / `export rect` 成功，非 OP 被拒绝，超上限报错文案含上限与配置键

## 4. 自动回归与高压实测

- [ ] T17 harness：`qa/T17/verdict-PASS`，`qa/T17/full-report/` 产物齐全
- [ ] 合成包断言 (a)：未打开过的 Create 机器出现在预检清单
- [ ] T18 FarmingTales ForgeⅡ（367 mod）高压实测报告 `qa/T18/farmtales-report.md`
      （若本条未完成，P1 发版不得宣称 367 mod 实测通过）

## 5. 文档审计

- [ ] `README.md` 命令表逐条与 `core/.../command/Subcommand.java`、`CommandParser.java`、
      `ServerExportCommand.java` 核对（`qa/T20/doc-audit.txt`）
- [ ] `README.md` 保真度分级表逐行对照 `docs/fidelity.md` 与对应 QA 证据文件
- [ ] 不实声明检查：不写"已实测通过"除非有 `qa/` 证据；不写 1.13.x 支持
- [ ] `docs/commands.md` / `docs/fidelity.md` / `docs/cache.md` / `docs/transfer.md` 链接全部存在

## 6. 发布物料

- [ ] `docs/publish/modrinth.md`（双语文案、版本范围 1.20.1、loader=Forge）
- [ ] `docs/publish/curseforge.md`（同上）
- [ ] `CHANGELOG.md` 记录本版本（或以 GitHub Release 说明为准）
- [ ] 打 tag `v1.0.0+1.20.1-forge` 并推送 → `.github/workflows/release.yml` 产出 release 资产
- [ ] **（用户步骤）** 登录 Modrinth / CurseForge 后台上传 `chunkporter-1.0.0+1.20.1-forge.jar`，
      选择 MC 1.20.1、Forge、MIT，粘贴双语文案
- [ ] **（用户步骤）** 上传后核对页面：版本号、文件、依赖声明（Forge 无必需依赖）
- [ ] 归档本次构建日志与测试报告到 `qa/T20/`

## 7. 提交

- [ ] `git add` 对应改动，提交信息遵循 conventional commits（如 `docs: release engineering for P1 milestone`）
- [ ] 未经用户明确同意不 push、不打 tag、不改写历史
