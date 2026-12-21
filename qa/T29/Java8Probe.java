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
