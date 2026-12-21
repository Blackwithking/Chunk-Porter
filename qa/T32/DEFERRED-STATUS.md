Chunk Porter T32 — deferred work and honest gaps
=================================================

1. Live in-game regression (deferred, batched to the T37/T17 harness)
   The plan's acceptance is a dual-loader regression PASS (`qa/T32/verdict-PASS`
   x2). No 1.17.1 client was launched on this machine: the MCP QA launcher
   cannot run 1.17.1 (same constraint as T29/T30, see qa/T30/DEFERRED-STATUS.md).
   What this task delivered instead is the full build gate plus offline proofs
   (see verdict-build.txt). The mixin hooks are compile-validated and their SRG
   targets crosswalked from real mapping files, but capture -> export -> import
   has never run inside a live 1.17.1 client.

2. In-game world-creation paths (compile-verified only)
   WorldCreator/loadWorld builds a PrimaryLevelData and writes level.dat through
   LevelStorageAccess#saveDataTag before Minecraft#loadLevel — the same shape
   vanilla's own CreateWorldScreen flow uses, but the end-to-end flow has not
   run in a game. THE_VOID has no 1.17 preset (WorldPreset.THE_VOID arrives in
   1.18); it falls back to an empty-layer superflat with the void biome, the
   same documented fallback the 1.14/1.15 targets use.

3. Data-fixer honesty (same boundary as 1.14/1.15, documented not fixed)
   The importer does not run a DataFixer: a canonical payload exported from a
   newer Minecraft may reference block/anatomy names the 1.17.1 world does not
   know. Same-version-target scope (T13 contract), reported at import time.

4. Forge production runtime not booted
   The reobf jar's SRG references and refmap are verified structurally (javap +
   refmap contents vs the tsrg crosswalk), but the jar has not been loaded by
   Forge 37.1.1 at runtime. A wrong-hook crash would therefore surface at first
   live run; every hooked member was taken from real mapping files, not memory.

Nothing else is deferred: the build gate is green on both loaders, all 30
offline tests pass, and both jars carry the bundled Java 8 core.
