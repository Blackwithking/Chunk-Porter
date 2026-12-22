# AGENTS.md — Chunk Porter

Minecraft Java mod that exports a chunk range to a `.cport` file (client-side recording or
server-side disk read) and imports it into a new/existing world. Multi-version by design:
one version-independent core plus one thin loader module per target.

**Status (2026-12-22):** plan `.omo/plans/chunk-porter.md` complete (47/47); GitHub Release
`v1.0.0` published from tag `v1.0.0` (28 jars + `SHA256SUMS.txt`). Code is AI-authored and
testing is not complete — only 1.20.1 Forge has live in-game regression evidence (see
`docs/compat-matrix.md`).

## Layout (what owns what)

- `core/` — pure Java 8, **zero `net.minecraft` imports**. Codec (`.cport`), NBT, range
  geometry, capture model, packet-bytes→canonical parser (`CanonicalChunkParser`,
  `LegacyWireChunkCodec`), container/entity/preflight rules, cache, world naming, command parser.
- `forge-1.14.4/`, `forge-1.15.2/`, `forge-1.16.5/`, `forge-1.17.1/`, `forge-1.18.2/`,
  `forge-1.19.2/`, `forge-1.20.1/`, `forge-1.20.2/`, `forge-1.20.4/`, `forge-1.20.6/`,
  `forge-1.21.1/` — Forge glue: mixins, capture manager, commands, export pipeline, world
  creation, region writer, pause-menu buttons, streaming, config.
- `neoforge-1.20.4/`, `neoforge-1.20.6/`, `neoforge-1.21.1/` — NeoForge glue.
- `fabric-1.16.5/`, `fabric-1.17.1/`, `fabric-1.18.2/`, `fabric-1.19.2/`, `fabric-1.20.1/`,
  `fabric-1.20.2/`, `fabric-1.20.4/`, `fabric-1.20.6/`, `fabric-1.21.1/` — Fabric glue
  (Loom, `fabric.mod.json` declares fabric-api, no Forge refmap).
- Standalone builds (own `gradlew`, NOT in the root `settings.gradle`): `forge-26.3/`,
  `neoforge-26.3/`, `fabric-26.3/` (JDK 25 + Gradle 9.x), `legacy-1.12.2/`, `legacy-1.7.10/`
  (JDK 8 + ForgeGradle).
- `neoforge-1.20.2/` — deferred; excluded from the default root build
  (`-PincludeDeferredNeoForge1202=true` reproduces the mirror-metadata failure).
- `fabric-1.20.6` is included only when Gradle runs on Java 21+ (`settings.gradle` guard).
- `forge-qa-harness/` — **test-only** mod (`modid chunkporterqa`). Never bundle or ship it.
- `tools/` — CLI helpers: `NbtDiff`, `InspectCapture`, `DumpCportHeader`, `PrintCportInfo`,
  `CportSummary`, `RegionLightCheck`.

## Build and verify

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon --console=plain clean build      # all root modules, ~3 min cold
.\gradlew.bat --no-daemon --console=plain :core:test       # 485 tests, the fast gate
.\gradlew.bat --no-daemon --console=plain :forge-1.20.1:build   # 29 tests
.\gradlew.bat --no-daemon --console=plain :fabric-1.20.1:build
```

- Root build covers 23 targets (no 26.3, no legacy, no deferred neoforge-1.20.2). Standalone:
  - `cd forge-26.3` / `neoforge-26.3` / `fabric-26.3` → `gradlew.bat --no-daemon --console=plain clean build`
    with `JAVA_HOME=C:/Tools/jdk25/jdk-25.0.5.1+2` (forge also `JAVA_HOME_8_X64=C:/Tools/jdk8/jdk8u514-b01`).
  - `cd legacy-1.12.2` / `legacy-1.7.10` → `gradlew.bat --no-daemon --console=plain build`
    with `JAVA_HOME=C:/Tools/jdk8/jdk8u514-b01`.
- JDK 17 is mandatory for the wrapper; `org.gradle.daemon=false`. Machine JDKs: 8 at
  `C:/Tools/jdk8/jdk8u514-b01`, 16 at `../Chunk Porter-wt/t32/.toolchain-t32/jdk-16.0.2`,
  25 at `C:/Tools/jdk25/jdk-25.0.5.1+2`.
- Machine-local toolchain paths live in `~/.gradle/gradle.properties`
  (`org.gradle.java.installations.paths`), NOT in the repo `gradle.properties`; CI writes them
  from `actions/setup-java` (JDK 8/16/17).
- Repo path contains spaces and CJK — always quote paths.
- Mirrors: `chinaMirrors=true` default (BMCLAPI/Tencent/Aliyun). CI passes `-PchinaMirrors=false`.

## Hard rules

- `core` compiles with `options.release = 8` and must stay Minecraft-free. Verify with
  `grep -r "net.minecraft" core/src` returning nothing before claiming done.
- Every adapter jar must **bundle core classes** (`from(project(':core').sourceSets.main.output)`);
  there is no runtime classpath entry for a sibling Gradle project.
- Forge modules that carry `mixin-mappings.tsrg` (1.14.4–1.20.4) run on SRG names: mixin member
  names go through `<module>/mixin-mappings.tsrg` → annotation processor →
  `chunkporter.refmap.json` in the jar plus the `MixinConfigs` manifest attribute; `jar tf`
  after build changes. New hooked members need a new tsrg line — take the SRG name from
  `javap` on the version's `-srg.jar`, never memory. (1.20.6+ and 26.3 run on Mojang names —
  no tsrg/refmap.)
- Plan `.omo/plans/chunk-porter.md` is the source of truth for scope; checkbox edits belong
  to the orchestrator. Worker sessions read it, never write it.

## Gotchas that cost real time

- **Dimension window / wire format per era**:
  - `CanonicalChunkParser.toCanonical` (1.18–1.21.1, 26.3) decodes two containers per section
    and defaults to the 1.20.1 overworld window (−4/24). 1.18+ callers pass the live level's
    window (`level.getMinSection()/getSectionsCount()`; **26.3 renamed `getMinSection()` to
    `getMinSectionY()`**).
  - 1.14.4–1.17.1 sections carry ONE block container (no per-section biome container) and the
    server writes only the `availableSections`-selected sections. Their capture layer stores
    `rawSectionBytes = [4-byte BE mask][sections...][biome tail]` (1.14.4: 256 per-column ids
    in-buffer; 1.15.2–1.17.1: 1024 ids appended from the packet) and ignores partial
    (`!isFullChunk`) packets; parse with `CanonicalChunkParser.toCanonicalLegacy(...,
    BiomeTail, SectionFormat)` (1.14/1.15 straddling bit stream, 1.16.5/1.17.1 `VARINT_1_16`).
    See `qa/F6/NOTES.md`, `qa/F7/NOTES.md`, `docs/anvil-parsing.md` §6. Old pre-F6 capture
    caches (no mask prefix) fail strict validation and are skipped.
- **MCP input injection does not work** on the SRG runtime (`open_chat`, `type_text`,
  `press_key`, `execute_command` reflect Mojang names and miss). Drive commands from inside
  the game with `forge-qa-harness`: launch client/server with `-Dchunkporter.qa.script=<path>`
  and scripts under `qa/harness/scripts/`. Launch/kill/screenshot/state tools do work.
- **`gradle.properties` is ISO-8859-1** (java.util.Properties). Non-ASCII values such as
  `mod_description` must use `\uXXXX` escapes; `processResources` expands to UTF-8.
- `.gitignore` ignores `*.log` (exception `!qa/**/*.log`), `dist/` and `build/`. Put evidence
  in `qa/` or it silently disappears from commits.
- Compiling `core` with Java 9+ syntax fails by design; use only Java 8 language features there.
- Version toolchains: 1.14–1.16 need a real **JDK 8** (MCP recompiles vanilla sources);
  1.17.1 needs JDK 16; 1.18–1.20.4 Java 17; 1.20.6 / 1.21.1 Java 21; 26.3 Java 25; 1.12.2 /
  1.7.10 ForgeGradle on JDK 8. `settings.gradle` includes are append-only per band.
- `ClientPacketListener` handler names drift every version (`handleChunkBlocksUpdate`, not
  `handleSectionBlocksUpdate`; `ConnectScreen.startConnecting`, not `connect`). Verify against
  that version's jar and append findings to `docs/porting-notes.md`.

## Testing and evidence

- Unit tests live in `core/src/test` (485 tests) and per-module `src/test` (e.g.
  `forge-1.20.1/src/test` 29 tests; 1.14.4/1.15.2/1.16.5/1.17.1 29–30 tests).
- Real-data fixtures: captured chunk dumps (`chunkporter/debug/**`), real `.cport` files, and
  `core/src/test/resources/golden/*.nbt.gz` (3 real dumps) — prefer them over synthetic data.
- Per-task evidence goes to `qa/<TASK>/`; final-wave audits in `qa/F1/`, `qa/F2/`, `qa/F4/`,
  `qa/F6/`, `qa/F7/`; 1.0.0 standalone build logs in `qa/release-1.0.0/`. Deferred live
  evidence is batched under `qa/T17/<topic>/`.
- Some module tests **rewrite committed evidence files** while running (e.g. `qa/T14/*`,
  `qa/T16/*`, `qa/T19/lang-parity.txt`, `qa/T29..T32/t1*`, `forge-26.3/qa/*`), so `git status`
  turns dirty after a build. Expected: commit the refreshed evidence or `git checkout -- qa/`.
- Ledger `.omo/ulw-execute/ledger.jsonl` records every task's commands, artifacts and
  deferrals; notepads live in `.omo/notepads/chunk-porter/`.

## Workflow conventions

- One atomic conventional commit per task (`feat(core): …`, `test: …`, `docs: …`). No amend;
  no push/tags unless explicitly asked.
- `origin` = `https://github.com/Blackwithking/Chunk-Porter.git`, `master` tracks it. On this
  machine git needs `-c http.sslBackend=schannel` (OpenSSL CA store fails on this network); the
  gh credential helper is configured globally.
- Parallel work uses `git worktree` at `../Chunk Porter-wt/<lane>` on branch
  `chunk-porter/<lane>`; the main checkout stays clean. `.omo/` and `.codegraph/` are excluded
  via `.git/info/exclude`, not `.gitignore`.
- Before merging a lane: run `clean build` in its worktree, read the diff, then merge; resolve
  conflicts by keeping both intents (e.g. the `requireWorld()` guard and i18n keys coexist).
- Releases: manifest `docs/publish/targets.md` (28 publishable entries; neoforge-1.20.2
  deferred), notes `docs/publish/release-v1.0.0.md`, checklist `RELEASE_CHECKLIST.md`.
  GitHub Release assets use the clean names `chunkporter-<mcver>-<loader>-<modver>.jar` plus
  `SHA256SUMS.txt`. Modrinth / CurseForge publishing is not done yet.

## Known debt / not yet true

- **Live in-game regression exists only for 1.20.1 Forge.** The other 28 targets pass
  build/unit/offline gates with live regression deferred (`docs/compat-matrix.md` §3.1).
  1.14.4–1.17.1 capture parsing is unit-tested only (F6/F7).
- World-creation glue (`WorldCreator`, `CreatedWorld`, `SourceMarkStore`, `SourceSession`,
  `WorldGenerator`, `RegionWriter*`) is duplicated across ~27–29 modules and has started to
  drift (e.g. 1.20.1 vs 1.21.1 `WorldCreator`, 1.20.1 vs 1.20.4 `SourceMarkStore`); extract to
  `core` or a shared module when touching it (see `qa/F2/report.md`).
- Evidence gaps from the F1/F4 audits: T40 return-to-source live clicks, T7 `/fillbiome`,
  T14 disk-full, T13 relight convergence, T21 Sodium, T6 sign — planned evidence missing or
  renamed, no live replacement (`qa/F1/audit.md`, `qa/F4/checklist.md`).
- CI root build covers the 23 root targets only (not 26.3 / legacy standalone builds); the
  Release workflow collects those root-built jars.
- Code is AI-authored and testing is incomplete (2026-12-22) — README states this at the top.

## Where the contracts live

`docs/cport-format.md` (interchange + canonical chunk), `docs/anvil-parsing.md` (1.20.1 packet
parse + §6 pre-1.18 capture wire), `docs/compat-matrix.md` (per-target build/offline/live
verdicts), `docs/porting-notes.md` (per-version drift), `docs/commands.md`, `docs/cache.md`,
`docs/fidelity.md`, `docs/i18n-keys.md`, `docs/transfer.md`, `docs/era-*.md`, `docs/publish/`
(targets + listing copy + release notes), `qa/F6/NOTES.md`, `qa/F7/NOTES.md`. Read the relevant
one before changing format, commands, or fidelity behaviour.
