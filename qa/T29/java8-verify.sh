#!/bin/bash
# T29 QA: verify that the shipped core (--release 8 bytecode) loads and runs on a
# real Java 8 runtime, and that the forge-1.14.4 glue classes are Java 8 bytecode.
# Uses the repo's Temurin JDK 8 (see qa/T28/jdk8.txt).
set -u
JDK8="F:/vibecode事情/MC模组/Chunk Porter-wt/t28/.toolchain-t28/jdk8u514-b01"
WT="F:/vibecode事情/MC模组/Chunk Porter-wt/t29"
"$JDK8/bin/java.exe" -version 2>&1
echo "---"

CORE="$WT/core/build/classes/java/main"
GLUE="$WT/forge-1.14.4/build/classes/java/main"

# 1. core runs its real codec on Java 8: legacy adapter round trip on the golden fixture.
cat > "$WT/qa/T29/Java8Probe.java" <<'EOF'
import com.chunkporter.core.anvil.LegacySectionCodec;
import com.chunkporter.core.nbt.*;
import java.io.*;

public class Java8Probe {
    public static void main(String[] args) throws Exception {
        try (DataInputStream in = new DataInputStream(new FileInputStream(args[0]))) {
            NbtReader.Root root = NbtReader.readRoot(in);
            NbtCompound canonical = LegacySectionCodec.toCanonical(root.compound(),
                    new LegacySectionCodec.BiomeIdResolver() {
                        @Override
                        public String name(int id) {
                            // test ids: any id maps to plains for the probe
                            return "minecraft:plains";
                        }
                    });
            // minimal sanity: sections survived
            if (canonical.getList("sections").size() != 16) {
                throw new IllegalStateException("expected 16 canonical sections");
            }
            System.out.println("PROBE-OK 1.14.4 golden fixture -> canonical (16 sections) on Java 8");
        }
    }
}
EOF
mkdir -p "$WT/qa/T29/probe"
"$JDK8/bin/javac.exe" -encoding UTF-8 -cp "$CORE" -d "$WT/qa/T29/probe" "$WT/qa/T29/Java8Probe.java" \
  && "$JDK8/bin/java.exe" -cp "$CORE;$WT/qa/T29/probe" Java8Probe "$WT/core/src/test/resources/golden/legacy-1.14.4.nbt"
echo "---"
# 2. bytecode class files: core + glue must be major version 52 (Java 8).
probe() {
  "$JDK8/bin/javap.exe" -verbose "$1" 2>/dev/null | grep "major version" | head -1
}
echo "core LegacySectionCodec:      $(probe "$CORE/com/chunkporter/core/anvil/LegacySectionCodec.class")"
echo "core PalettedContainerCodec:  $(probe "$CORE/com/chunkporter/core/anvil/PalettedContainerCodec.class")"
echo "glue CaptureManager:          $(probe "$GLUE/com/chunkporter/forge/capture/CaptureManager.class")"
echo "glue RegionWriterImpl:        $(probe "$GLUE/com/chunkporter/forge/world/RegionWriterImpl.class")"
echo "glue Legacy14Composer:        $(probe "$GLUE/com/chunkporter/forge/world/Legacy14Composer.class")"
echo "glue ChunkPacketCaptureMixin: $(probe "$GLUE/com/chunkporter/forge/mixin/ChunkPacketCaptureMixin.class")"
