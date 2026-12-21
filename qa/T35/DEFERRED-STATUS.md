# T35 — deferred evidence status

**Task:** T35 — 1.7.10 adapter layer and build chain (start of Wave 9, the
oldest band). Follows the T33/T34 discipline: every PASS below is scoped and
reproducible; nothing is claimed beyond what ran on this machine.

## Delivered in T35 (verified, not deferred)

- **Layout facts verified against the real 1.7.10 client jar** — not from
  memory. Vanilla 1.7.10 client (SHA-1 `e80d9b3bf5085002218d4be59e668bac718abbc6`,
  fetched from the official `launcher.mojang.com` object store) inspected via
  constant-pool reads: `AnvilChunkLoader`/`Chunk` field set (no `DataVersion`,
  no `Structures`, no `HasStructures`; `HeightMap` byte[256]; `TileTicks`
  plural; `Add` nibble arrays), `TileEntity` short-id registry (`Chest`,
  `Trap`, `Furnace`, `Sign`, `MobSpawner`, `Music`, `Piston`, `RecordPlayer`,
  `Control`, `DLDetector`, `Comparator`, `Hopper`, `Dropper`, `Cauldron`,
  `EnchantTable`, `EnderChest`, `FlowerPot`, `Beacon`, `Skull`, `Airportal`),
  Anvil `version=19133` in the save handler, and `WorldInfo`'s level.dat field
  set. Recorded in `docs/era-1.7.10.md`.
- **Core adapter** — `Legacy7SectionCodec` (pure Java 8, zero `net.minecraft`
  imports, verified by `findstr /s /m net.minecraft core\src\*.java` returning
  nothing): 1.7.10 ↔ canonical conversion reusing the T33 machinery, the
  `cport_legacy_meta` versioned-metadata contract for the no-IBlockState era,
  verbatim `Biomes`/`HeightMap` retention, rebuilt-HeightMap fallback for
  cross-era imports, batched missing-id errors, no partial output, no input
  mutation.
- **Tests** — `:core:test` green: 460 tests, 0 failures (`qa/T35/build-core-test.log`),
  including 15 new tests in `Legacy7SectionCodecTest` (round trip incl.
  Add-carrying modded sections, exact unexpandable-metadata restore, item
  conversion, verbatim arrays, all-air omission, rebuilt arrays, DataVersion
  guard, structural validation, non-mutation) and the golden binary fixture
  `core/src/test/resources/golden/legacy-1.7.10.nbt`.
- **JDK 8 runtime proof** — `qa/T35/LegacyFixtureTool35.java` compiled and run
  under the JDK 8 toolchain (`C:/Tools/jdk8/jdk8u514-b01`, runtime reported
  `1.8.0_514`): generated the golden fixture and the evidence
  (`roundtrip-1.7.10.txt` full-tree EQUAL, `roundtrip-PASS`, `nbt-diff.txt`
  with 8 corruption scenarios each rejected by name).
- **Standalone build chain** — `legacy-1.7.10/` (self-contained Gradle 4.9
  wrapper, JDK 8): `setupCIWorkspace build releaseJar` → `BUILD SUCCESSFUL`
  (`qa/T35/build.log`; first run recorded the 13 glue API errors that were
  then fixed against `javap` of the FG-generated deobf jar). Artifact:
  reobfuscated `chunkporter-1.7.10-forge-1.0.0-alpha.1.jar` with 155 bundled
  core classes, Java 8 bytecode (class major 52), expanded `mcmod.info`,
  copied to `releases/`.
- **Toolchain selection evidence** — `qa/T35/original-toolchain-probes.txt`:
  the original ForgeGradle 1.2-SNAPSHOT is hosted on Forge's maven but its
  Minecraft source (`s3.amazonaws.com/Minecraft.Download`) and mapping source
  (`mcpbot.bspk.rs`) no longer resolve in DNS; the maintained anatawa12 fork
  (`com.anatawa12.forge:ForgeGradle:1.2-1.1.1`, Maven Central) resolves MC
  through the live piston-meta manifest and mappings through
  `maven.minecraftforge.net/de/oceanlabs/mcp` — verified by decompiling the
  plugin jar (s3 constants unreferenced) before adopting it.

## Deferred (with reason)

- **Live 1.7.10 in-game regression** (launch a 1.7.10 client with the built
  jar, drive the export/import flow in a real world): there is deliberately no
  capture layer or import writer yet — those are **T36** deliverables, exactly
  as the live regression for the 1.12.2 engine was deferred from T33 to T34.
  T35's engine has no in-game flow to drive; a live PASS here would be
  fabricated evidence. T36's harness run covers it.
- **`S21PacketChunkData` wire-format parsing** (chunk payload layout,
  extended-ids bitmask, tile-entity update packets): plan-sourced facts are
  recorded in `docs/era-1.7.10.md` §7 and are re-verified at T36 integration
  time when the wire parser is written against real packets (the deobf
  `deobfed.jar` from the proven build chain is the verification source).
- **Real modded-world fixture**: the golden fixture is synthetic but covers
  the required era cases (Add arrays with modded ids 3721/307/271/4095,
  chest orientation metadata, unexpandable metadata via `cport_legacy_meta`,
  damaged-tool Damage, short tile-entity ids, TileTicks, biome strip). Same
  precedent as T28/T33/T34. A real 1.7.10 modpack capture is T36 scope.
- **Per-block metadata → Properties era table** (log axis, slab type, ...):
  the reversible `cport_legacy_meta` contract makes the round trip exact
  without it; a hand-curated table is a later enhancement (documented in
  `docs/era-1.7.10.md` §3 and in the glue's javadoc), not a correctness gap.
- **JDK 7**: not installed on this machine (JRE 8 + T28 JDK 8 only). Not
  required for this mod: the glue compiles with Java 8 sources and 1.7.10
  Forge runs on a Java 8 runtime. If a downstream requirement ever needs
  Java 7 bytecode, it is a wrapper-flag change plus a JDK 7 install.

## Status

**T35 deliverables complete; live 1.7.10 regression deferred to T36 by design
(not blocked).** Nothing in this file is a fabricated PASS; the
`roundtrip-PASS` file explicitly labels its scope (offline adapter round trip,
JDK 8 runtime).
