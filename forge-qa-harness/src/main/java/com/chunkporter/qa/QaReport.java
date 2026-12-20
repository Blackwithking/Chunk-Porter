package com.chunkporter.qa;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.slf4j.Logger;

/**
 * Machine-readable PASS/FAIL log and summary for one harness run.
 *
 * <p>Every assertion is appended to the summary file immediately (so a crash still
 * leaves evidence) and echoed to the mod log. The final block is
 * {@code HARNESS-PASS} or {@code HARNESS-FAIL} plus counts.</p>
 */
final class QaReport {

    private final Path out;
    private final Logger log;
    private final StringBuilder buffer = new StringBuilder();
    private int passed;
    private int failed;
    private int info;
    private boolean finished;

    QaReport(Path out, Logger log) {
        this.out = out;
        this.log = log;
        if (out != null) {
            try {
                if (out.getParent() != null) {
                    Files.createDirectories(out.getParent());
                }
                Files.write(out, new byte[0], StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING);
            } catch (IOException e) {
                log.error("[chunkporterqa] cannot create summary file {}", out, e);
            }
        }
    }

    void info(QaStep step, String detail) {
        record("INFO", step, detail);
        info++;
    }

    void pass(QaStep step, String detail) {
        record("PASS", step, detail);
        passed++;
    }

    void fail(QaStep step, String detail) {
        record("FAIL", step, detail);
        failed++;
    }

    private void record(String level, QaStep step, String detail) {
        String line = level + " L" + (step == null ? "-" : Integer.toString(step.line))
                + " " + (step == null ? "" : step.raw) + " :: " + detail;
        buffer.append(line).append('\n');
        log.info("[chunkporterqa] {}", line);
        flush();
    }

    void finish() {
        if (finished) {
            return;
        }
        finished = true;
        buffer.append("SUMMARY passed=").append(passed).append(" failed=").append(failed)
                .append(" info=").append(info).append('\n');
        buffer.append(failed == 0 ? "HARNESS-PASS" : "HARNESS-FAIL").append('\n');
        flush();
        log.info("[chunkporterqa] harness finished: passed={} failed={} info={}",
                passed, failed, info);
    }

    int failed() {
        return failed;
    }

    private void flush() {
        if (out == null) {
            return;
        }
        try {
            Files.write(out, buffer.toString().getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            log.error("[chunkporterqa] cannot write summary file {}", out, e);
        }
    }
}
