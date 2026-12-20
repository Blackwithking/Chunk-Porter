# AGENTS.md — Chunk Porter

Minecraft Java mod that exports a chunk range to a `.cport` file (client-side recording or
server-side disk read) and imports it into a new/existing world. Multi-version by design:
one version-independent core plus one thin loader module per target.

## Layout (what owns what)

- `core/` — pure Java 8, **zero `net.minecraft` imports**. Codec (`.cport`), NBT, range
  geometry, capture model, packet-bytes→canonical parser, container/entity/preflight rules,
  cache, world naming, command parser. Every adapter depends on it; it depends on nothing.
- `forge-1.20.1/` — Forge glue: mixins, capture manager, command layer, export pipeline,
  world creation, region writer, pause-menu buttons, streaming, config.
- `fabric-1.20.1/` — Fabric glue (Loom, `fabric.mod.json` declares fabric-api, no Forge refmap).
- `forge-qa-harness/` — **test-only** mod (`modid chunkporterqa`). Never bundle or ship it.
- `tools/` — CLI helpers: `NbtDiff` (semantic diff), `InspectCapture`, `DumpCportHeader`,
  `PrintCportInfo`, `CportSummary`, `RegionLightCheck`.

## Build and verify

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon --console=plain clean build      # all modules, ~40 s warm
.\gradlew.bat --no-daemon --console=plain :core:test       # 374 tests, the fast gate
.\gradlew.bat --no-daemon --console=plain :forge-1.20.1:build   # 29 tests
.\gradlew.bat --no-daemon --console=plain :fabric-1.20.1:build
```

- JDK 17 is mandatory for the wrapper (`gradle.properties` requires it); `org.gradle.daemon=false`.
- Repo path contains spaces and CJK — always quote paths.
- Mirrors: `chinaMirrors=true` (BMCLAPI/Tencent/Aliyun, Forge maven rewritten to BMCLAPI).
  Set `-PchinaMirrors=false` only when diagnosing resolution problems.

## Hard rules

- `core` compiles with `options.release = 8` and must stay Minecraft-free. Verify with
  `grep -r "net.minecraft" core/src` returning nothing before claiming done.
- The Forge jar must **bundle core classes** (`from(project(':core').sourceSets.main.output)`);
  Forge has no runtime classpath entry for a sibling Gradle project.
- Forge production runtime is SRG-named. Mixin member names are mapped by
  `forge-1.20.1/mixin-mappings.tsrg` → annotation processor → `chunkporter.refmap.json`
  inside the jar, plus the `MixinConfigs` manifest attribute. A missing/wrong refmap makes
  `required: true` mixins crash the game at startup — verify with `jar tf` after build changes.
- Any new hooked member (mixin target, accessor) needs a new line in `mixin-mappings.tsrg`;
  get the SRG name from `javap` on the version's `-srg.jar`, never from memory.
- Plan `.omo/plans/chunk-porter.md` is the source of truth for scope; checkbox edits belong
  to the orchestrator. Worker sessions read it, never write it.

## Gotchas that cost real time

- **Dimension window**: `CanonicalChunkParser.toCanonical` defaults to the overworld window
  (`minSectionY = -4`, 24 sections). Nether/end are `(0, 16)`. The capture records only the
  dimension id, so callers must map dimension → window or parsing fails/truncates.
- **MCP input injection does not work** on the SRG runtime (`open_chat`, `type_text`,
  `press_key`, `execute_command` reflect Mojang names and miss). Drive commands from inside
  the game with `forge-qa-harness`: launch client/server with `-Dchunkporter.qa.script=<path>`
  and scripts under `qa/harness/scripts/`. Launch/kill/screenshot/state tools do work.
- **`gradle.properties` is ISO-8859-1** (java.util.Properties). Non-ASCII values such as
  `mod_description` must use `\uXXXX` escapes; `processResources` expands to UTF-8.
- `.gitignore` ignores `*.log`, with an exception for `!qa/**/*.log`. Put evidence in `qa/`
  or it silently disappears from commits.
- Compiling `core` with Java 9+ syntax fails by design; use only Java 8 language features there.
- Version toolchains: 1.14–1.16 need **JDK 8 javac** (this machine currently has only JRE 8),
  1.17.1 needs 16/17, 1.18–1.20.1 need 17, 1.21+ need 21, 26.x need 25. `settings.gradle`
  includes are append-only per band; parallel bands merge trivially but touch the same line region.
- `ClientPacketListener` handler names drift every version (`handleChunkBlocksUpdate`, not
  `handleSectionBlocksUpdate`; `ConnectScreen.startConnecting`, not `connect`). Always verify
  against that version's jar and append findings to `docs/porting-notes.md`.

## Testing and evidence

- Unit tests live in `core/src/test` and `forge-1.20.1/src/test`; `fabric-1.20.1` has none yet.
- Real-data fixtures: captured chunk dumps (`chunkporter/debug/**`), real `.cport` files, and
  `core/src/test/resources/golden/*.nbt.gz` (3 real dumps) — prefer them over synthetic data.
- Per-task evidence goes to `qa/<TASK>/` (build log, test report copy, screenshots, logs).
  Deferred live evidence is batched under `qa/T17/<topic>/`.
- Some forge tests **rewrite committed evidence files** while running (e.g. `qa/T14/*`,
  `qa/T16/*`, `qa/T19/lang-parity.txt`), so `git status` turns dirty after `:forge-1.20.1:test`.
  That is expected: either commit the refreshed evidence or `git checkout -- qa/`.
- Ledger `.omo/ulw-execute/ledger.jsonl` records every task's commands, artifacts and
  deferrals; notepads live in `.omo/notepads/chunk-porter/`.

## Workflow conventions

- One atomic conventional commit per task (`feat(core): …`, `feat(1.18.2): …`, `test: …`).
  No amend, no push, no tags unless explicitly asked.
- Parallel work uses `git worktree` at `../Chunk Porter-wt/<lane>` on branch
  `chunk-porter/<lane>`; the main checkout stays clean. `.omo/` and `.codegraph/` are excluded
  via `.git/info/exclude`, not `.gitignore`.
- Before merging a lane: run `clean build` in its worktree, read the diff, then merge; resolve
  conflicts by keeping both intents (e.g. the `requireWorld()` guard and i18n keys coexist).

## Known debt / not yet true

- `fabric-1.20.1` duplicates the world-creation glue (`WorldCreator`, `CreatedWorld`,
  `SourceMarkStore`, `SourceSession`, `WorldGenerator`, `RegionWriter*`) from Forge — two
  copies drift; extract to `core` or a shared module when touching either.
- CI (`.github/workflows/build.yml`) builds with JDK 17 and uploads only the Forge 1.20.1 jar;
  Fabric and other version bands are not in CI yet.
- 1.17.1/1.18.2/1.19.2/1.21.x modules do not exist yet; add them as `settings.gradle` includes
  plus a per-version `mixin-mappings.tsrg`, verifying every hook by `javap`.

## Where the contracts live

`docs/cport-format.md` (interchange + canonical chunk), `docs/porting-notes.md` (per-version
drift), `docs/commands.md`, `docs/cache.md`, `docs/fidelity.md`, `docs/i18n-keys.md`,
`docs/transfer.md`, `docs/anvil-parsing.md`. Read the relevant one before changing format,
commands, or fidelity behaviour.
