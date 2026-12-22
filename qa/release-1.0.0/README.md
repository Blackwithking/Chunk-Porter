# Release 1.0.0 — build evidence (2026-12-22)

GitHub Release: https://github.com/Blackwithking/Chunk-Porter/releases/tag/v1.0.0
(tag `v1.0.0` → commit `74c82b0`).

28 target jars were built from the same source tree:

- 23 jars from the root `./gradlew --no-daemon --console=plain clean build`
  (log: `qa/F7/full-clean-build.log`) — 9 Fabric, 11 Forge, 3 NeoForge.
- 5 standalone targets built separately, logs in this directory:
  - `fabric-26.3`, `forge-26.3`, `neoforge-26.3` (Gradle 9.x wrapper on JDK 25;
    forge needs `JAVA_HOME_8_X64` for ForgeGradle 7's mavenizer) —
    `build-fabric-26.3.log`, `build-forge-26.3.log`, `build-neoforge-26.3.log`;
  - `legacy-1.12.2`, `legacy-1.7.10` (ForgeGradle 1.2/2.3 wrappers on JDK 8) —
    `build-legacy-1.12.2.log`, `build-legacy-1.7.10.log`.

Release assets (29): the 28 jars renamed to
`chunkporter-<mcver>-<loader>-<modver>.jar` (per `docs/publish/targets.md`) plus
`SHA256SUMS.txt`.

Notes:

- `forge-26.3` / `neoforge-26.3` first failed to compile: 26.3 renamed
  `LevelHeightAccessor.getMinSection()` to `getMinSectionY()` (the root build
  excludes the standalone 26.3 modules, so the earlier window commit never
  compiled them). Fixed in `b0710cb`.
- The tag's Release workflow run fails on CI because the workflow at `74c82b0`
  still had the machine-local toolchain path in `gradle.properties`; fixed in
  `0b7ff91` (CI installs JDK 8/16/17 and writes the toolchain properties
  itself; builds use `-PchinaMirrors=false`).
