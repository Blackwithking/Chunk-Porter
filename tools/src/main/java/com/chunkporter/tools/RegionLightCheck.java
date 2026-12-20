package com.chunkporter.tools;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.chunkporter.core.anvil.AnvilRegionReader;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Asserts the saved {@code isLightOn} flag of every chunk in an Anvil region file
 * or region directory.
 *
 * <pre>
 * java -cp tools/build/classes/java/main;core/build/classes/java/main \
 *      com.chunkporter.tools.RegionLightCheck &lt;region-dir-or-file&gt; [expected]
 * </pre>
 *
 * <p>The import writer stores chunks with {@code isLightOn = 0} and the relight
 * waiter releases the player only after the server's light engine flips every
 * imported chunk back to correct. After the world is saved, this tool reads the
 * region files and prints one line per chunk; {@code PASS} means every chunk's flag
 * equals {@code expected} (default {@code 1}).</p>
 */
public final class RegionLightCheck {

    private static final Pattern REGION_NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");

    private RegionLightCheck() {
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("usage: RegionLightCheck <region-dir-or-file> [expected 0|1]");
            System.exit(2);
            return;
        }
        Path target = Paths.get(args[0]);
        int expected = args.length > 1 ? Integer.parseInt(args[1]) : 1;
        if (!Files.exists(target)) {
            System.err.println("not found: " + target.toAbsolutePath());
            System.exit(2);
            return;
        }
        try {
            List<Path> files = regionFiles(target);
            if (files.isEmpty()) {
                System.err.println("no r.<x>.<z>.mca files at " + target.toAbsolutePath());
                System.exit(2);
                return;
            }
            int chunks = 0;
            int matching = 0;
            int missing = 0;
            for (Path file : files) {
                Matcher matcher = REGION_NAME.matcher(file.getFileName().toString());
                if (!matcher.matches()) {
                    continue;
                }
                int regionX = Integer.parseInt(matcher.group(1));
                int regionZ = Integer.parseInt(matcher.group(2));
                try (AnvilRegionReader reader = new AnvilRegionReader(file.getParent())) {
                    for (int localX = 0; localX < AnvilRegionReader.REGION_CHUNKS; localX++) {
                        for (int localZ = 0; localZ < AnvilRegionReader.REGION_CHUNKS; localZ++) {
                            int chunkX = regionX * AnvilRegionReader.REGION_CHUNKS + localX;
                            int chunkZ = regionZ * AnvilRegionReader.REGION_CHUNKS + localZ;
                            NbtCompound chunk = reader.readChunk(chunkX, chunkZ);
                            if (chunk == null) {
                                continue;
                            }
                            chunks++;
                            NbtTag tag = chunk.get("isLightOn");
                            if (!(tag instanceof NbtByte)) {
                                missing++;
                                System.out.println("chunk " + chunkX + "," + chunkZ
                                        + " isLightOn=<missing>");
                                continue;
                            }
                            int value = ((NbtByte) tag).value();
                            if (value == expected) {
                                matching++;
                            }
                            System.out.println("chunk " + chunkX + "," + chunkZ
                                    + " isLightOn=" + value);
                        }
                    }
                }
            }
            System.out.println("chunks=" + chunks + " expected=" + expected
                    + " matching=" + matching + " missingFlag=" + missing);
            if (chunks > 0 && matching == chunks && missing == 0) {
                System.out.println("PASS: every chunk has isLightOn=" + expected);
                System.exit(0);
            }
            System.out.println("FAIL: " + (chunks - matching) + " chunk(s) differ from expected "
                    + expected + " (or lack the flag)");
            System.exit(1);
        } catch (IOException e) {
            System.err.println("I/O failure: " + e.getMessage());
            System.exit(2);
        } catch (CportFormatException e) {
            System.err.println("corrupt region data: " + e.getMessage());
            System.exit(2);
        }
    }

    private static List<Path> regionFiles(Path target) throws IOException {
        List<Path> files = new ArrayList<Path>();
        if (Files.isDirectory(target)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(target)) {
                for (Path candidate : stream) {
                    if (REGION_NAME.matcher(candidate.getFileName().toString()).matches()) {
                        files.add(candidate);
                    }
                }
            }
        } else {
            files.add(target);
        }
        Collections.sort(files);
        return files;
    }
}
