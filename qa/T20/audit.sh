#!/usr/bin/env bash
set -u
cd "F:/vibecode事情/MC模组/Chunk Porter"
out=qa/T20/doc-audit.txt
{
echo "T20 doc-audit — $(date -u +%Y-%m-%dT%H:%M:%SZ)"
echo
echo "== (1) Command spelling: README.md vs code =="
echo "-- Subcommand enum tokens (Subcommand.java):"
grep -oE '[A-Z]+\("[a-z]+"\)' core/src/main/java/com/chunkporter/core/command/Subcommand.java | tr -d ' '
for t in export cache info import preflight; do
  if grep -q "\"$t\"" core/src/main/java/com/chunkporter/core/command/Subcommand.java && grep -q "/chunkporter $t" README.md; then
    echo "PASS subcommand '$t' present in code and README"
  else
    echo "FAIL subcommand '$t' missing in code or README"
  fi
done
echo "-- Flags (CommandSpec.java):"
grep -oE 'arities.put\("[a-z-]+"' core/src/main/java/com/chunkporter/core/command/CommandSpec.java | sed 's/.*put("//;s/"//' | while read f; do
  if grep -q -- "--$f" README.md; then echo "PASS flag --$f in code and README"; else echo "FAIL flag --$f missing in README"; fi
done
echo "-- Server command literals (ServerExportCommand.java):"
grep -oE 'Commands.literal\("[a-z0-9]+"\)' forge-1.20.1/src/main/java/com/chunkporter/forge/server/ServerExportCommand.java | sed 's/.*literal("//;s/")//' | while read l; do
  if grep -q "$l" README.md; then echo "PASS server literal '$l' in code and README"; else echo "FAIL server literal '$l' missing in README"; fi
done
echo
echo "== (2) Fidelity table: README.md rows vs docs/fidelity.md =="
for row in "Blocks, block states, biomes, heightmaps" "Container contents" "Other block-entity NBT" "Entities"; do
  if grep -q "$row" README.md; then echo "PASS README row: $row"; else echo "FAIL README row: $row"; fi
done
for key in "Entities are captured live only" "Player entities are never exported" "export preflight does not cover entities" "Modded entities" "Item frames" "Armour stands" "Dropped items"; do
  if grep -q "$key" docs/fidelity.md; then echo "PASS docs/fidelity.md covers: $key"; else echo "FAIL docs/fidelity.md missing: $key"; fi
done
if grep -q "Client-only mode cannot keep what the server never" docs/publish/modrinth.md; then echo "PASS publish copy states client-only limit"; else echo "FAIL publish copy omits client-only limit"; fi
echo
echo "== (3) Links in README.md =="
grep -oE '\]\(([^)]+)\)' README.md | sed 's/](//;s/)//' | sort -u | while read p; do
  case "$p" in http*) echo "SKIP external $p";; *) if [ -e "$p" ]; then echo "PASS link $p"; else echo "FAIL broken link $p"; fi;; esac
done
echo
echo "== (4) Honesty checks =="
if grep -qE "支持 1\.13[^。]*。|supports? 1\.13" README.md && ! grep -q "No 1.13.x" README.md; then echo "FAIL claims 1.13 support"; else echo "PASS no 1.13 support claim (mentioned only as not supported)"; fi
if grep -qi "write-back\|回写" README.md; then echo "PASS no-write-back stated"; else echo "FAIL no-write-back missing"; fi
if grep -q "T18" RELEASE_CHECKLIST.md; then echo "PASS checklist gates T18 claim"; else echo "FAIL checklist omits T18 gate"; fi
} > "$out" 2>&1
cat "$out"
