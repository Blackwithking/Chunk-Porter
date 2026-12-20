# T23 — Deferred live verification status

Status: BUILD GREEN; live in-game regression DEFERRED.

## What was verified in this session (JDK 17.0.7, worktree t23)

- :core:test — PASS (core remains Java 8 / zero net.minecraft imports).
- :forge-1.19.2:build — PASS, including 10 JUnit tests
  (IntoCurrentOfflineProofTest 3, RegionWriterIntegrationTest 7).
- :fabric-1.19.2:build — PASS (no unit tests in the Fabric module, same as fabric-1.20.1).
- Forge jar verified with jar tf / unzip -p:
  MixinConfigs: chunkporter.mixins.json in MANIFEST.MF, 142 bundled core entries,
  generated chunkporter.refmap.json with all 1.19.2 SRG mappings
  (m_183388_, m_5771_, m_6773_, m_7545_, m_5729_, m_5980_, m_6837_, m_5735_, m_7776_,
  f_195648_, f_18910_, f_18911_).
- Fabric remapped jar verified: chunkporter.mixins.json gets
  "refmap": "chunkporter-refmap.json" from Loom; refmap contains intermediary ids
  (method_11128, method_11136, method_11100, method_11094, method_11107, method_17587,
  method_11153, method_11109, method_11102, field_34864, field_5769, field_5771);
  142 bundled core entries.
- Every 1.19.2 member name/SRG was checked with javap against the Forge mapped jar,
  the Forge -srg.jar and the Loom named jar (see qa/T23/porting-notes-diff.txt).
- QA failure path: a deliberate 1.20.1-style API drift was compiled and captured
  (qa/T23/compile-error-1.19.2-drift.txt + porting-notes-diff.txt), then reverted.

## What is NOT verified (deferred to the QA harness on a machine that can launch 1.19.2)

- Launching a real 1.19.2 Forge 43.5.0 client/server and running the T17 harness scripts
  (capture, container/entity snapshots, export/import, into-current, streaming).
- Launching a real 1.19.2 Fabric client (Fabric API 0.77.0+1.19.2) and running the same flow.
- In-game verification of the WorldCreator 1.19.2 world-creation path (WorldStem.load,
  FlatLevelSource construction, doWorldLoad 4-arg) and of the pause-menu button split
  (AbstractWidget.x/y fields, 4-arg ConnectScreen.startConnecting).
- In-game verification that the direct ServerboundChatCommandPacket send in
  ExportExecutor reaches the server command handler on 1.19.2.

Reason: this session's workstation has no 1.19.2 MCP/launcher instance available and no
live game launch was attempted; only build/unit/javap/jar checks were run. These live checks
belong to the harness stage (batch all deferred live evidence under qa/T17/<topic>/ per
AGENTS.md when a 1.19.2 instance is available).

## Acceptance caveat

The plan's T23 Acceptance ("dual-loader 1.19.2 full-flow regression PASS") is therefore
NOT yet claimed; this task delivers the compiling, packaged, statically verified modules
and explicitly defers the live regression verdict.
