T31 deferred evidence status

What is verified now (build gate, 2026-12-21)
- :forge-1.16.5:build green, 29/29 module tests, reobfJar + refmap + SRG javap
  verification + bundled core (Java 8 bytecode)  -> qa/T31/verdict-PASS-forge
- :fabric-1.16.5:build green on the finished tree, real 1.16.5 loom mappings,
  correct 1.16.5 fabric.mod.json metadata, loom refmap to intermediary
  -> qa/T31/verdict-PASS-fabric
- :core:test 424/424 -> qa/T31/fabric-core-build.log
- failure path: wrong fabric-api version fails dependency resolution
  -> qa/T31/fabric-api-diff.txt

What is deferred (same deferral policy as T29/T30: live game regression is
batched under qa/T17/<topic>/)
- No live 1.16.5 Forge client/server session was run: no in-game export, no
  import into a real 1.16.5 world, no mixin runtime attach proof (the refmap is
  verified structurally, not by attaching to a booted game).
- No live 1.16.5 Fabric client session.
- MCP input injection does not work on the SRG runtime; driving the game needs
  the forge-qa-harness scripted path, which is part of the deferred batch.

Known open items a live session must cover
1. Capture-side parse window: forge-1.16.5 ExportPipeline now pins the capture
   window to DimensionWindow.STANDARD (0/16) because every 1.16.5 dimension is
   256 blocks tall. Live export must confirm the 1.16.5 wire sections parse with
   the shared PalettedContainerCodec (VARINT_LENGTH + non-straddling, introduced
   in 20w17a). NOTE: committed forge-1.14.4 still uses DimensionWindow.of(),
   whose overworld window (-4/24) cannot parse a 16-section 1.14.4 payload, and
   1.14.4 wire sections predate non-straddling packing (20w17a) - that is a
   T29 follow-up, not fixed here.
2. Mixin runtime attach: the 0.8.2 Mixin runtime shipped by Forge 36.2.42 must
   resolve the generated refmap (verified 1:1 against the srg jar).
3. Server export path: LegacySectionCodec.toCanonical handles DataVersion
   2529-2730 (1.16/1.17) including the 1024-entry Level.Biomes - covered by
   core unit tests but not yet exercised against a live 1.16.5 save.
4. Cross-band import (e.g. a 1.20.1 capture into a 1.16.5 world) is rejected by
   RegionWriterImpl.validateSectionWindow by design; live behaviour of that
   refusal message is deferred.
