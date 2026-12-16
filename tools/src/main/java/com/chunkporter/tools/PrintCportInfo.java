package com.chunkporter.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.cport.CportSummary;

/**
 * Prints the {@code /chunkporter info} summary of a {@code .cport} file without
 * Minecraft: the offline QA path for T11 ({@code qa/T11/info.txt} and
 * {@code qa/T11/corrupt.txt}). It renders exactly the core {@link CportSummary}
 * lines the in-game executor prints, so the evidence exercises the real output
 * contract.
 *
 * <pre>
 * java -cp tools/build/classes/java/main;core/build/classes/java/main \
 *      com.chunkporter.tools.PrintCportInfo &lt;file.cport&gt; [currentFingerprint|-]
 * </pre>
 *
 * <p>The optional second argument is the running instance's fingerprint; omit it
 * (or pass {@code -}) to skip the comparison and exercise the {@code UNKNOWN}
 * branch.</p>
 */
public final class PrintCportInfo {

    private PrintCportInfo() {
    }

    public static void main(String[] args) {
        if (args.length < 1 || args.length > 2) {
            System.err.println("usage: PrintCportInfo <.cport file> [currentFingerprint|-]");
            System.exit(2);
            return;
        }
        Path file = Paths.get(args[0]);
        if (!Files.isRegularFile(file)) {
            System.err.println("not a file: " + file.toAbsolutePath());
            System.exit(2);
            return;
        }
        String current = args.length == 2 && !"-".equals(args[1]) ? args[1] : null;

        CportContainer container;
        try {
            container = CportReader.read(file);
        } catch (CportFormatException e) {
            System.err.println("not a valid .cport file: " + file.toAbsolutePath()
                    + " - " + e.getMessage());
            System.exit(1);
            return;
        } catch (IOException e) {
            System.err.println("could not read " + file.toAbsolutePath() + ": " + e.getMessage());
            System.exit(1);
            return;
        }

        System.out.println("info " + file.toAbsolutePath());
        for (CportSummary.Line line : CportSummary.lines(container.header(), container.chunkCount())) {
            System.out.println("  " + line.label() + ": " + line.value());
        }
        printFingerprint(container.header().modFingerprint(), current);
    }

    private static void printFingerprint(String fileFingerprint, String current) {
        CportSummary.FingerprintVerdict verdict =
                CportSummary.fingerprintVerdict(fileFingerprint, current);
        switch (verdict) {
            case MISMATCH:
                System.out.println("WARNING: mod fingerprint differs - file "
                        + CportSummary.shortFingerprint(fileFingerprint)
                        + ", this instance " + CportSummary.shortFingerprint(current)
                        + "; the import may miss mods (unknown registry entries are"
                        + " reported when importing).");
                break;
            case UNKNOWN:
                System.out.println("note: this instance's mod fingerprint is unavailable,"
                        + " so the fingerprint check was skipped.");
                break;
            default:
                System.out.println("mod fingerprint: match");
                break;
        }
    }
}
