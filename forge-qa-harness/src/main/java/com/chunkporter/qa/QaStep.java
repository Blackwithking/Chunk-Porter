package com.chunkporter.qa;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One parsed line of a QA script. */
final class QaStep {

    final int line;
    final String directive;
    final String rest;
    final String raw;

    QaStep(int line, String directive, String rest, String raw) {
        this.line = line;
        this.directive = directive;
        this.rest = rest;
        this.raw = raw;
    }

    /** Whitespace-separated arguments of {@link #rest} (no quoting; paths have no spaces here). */
    String[] args() {
        if (rest.isEmpty()) {
            return new String[0];
        }
        return rest.trim().split("\\s+");
    }

    @Override
    public String toString() {
        return "line " + line + ": " + raw;
    }

    /** Loads a script: blank lines and lines starting with {@code #} are ignored. */
    static List<QaStep> load(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        List<QaStep> steps = new ArrayList<QaStep>();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i).trim();
            if (raw.isEmpty() || raw.startsWith("#")) {
                continue;
            }
            int split = raw.indexOf(' ');
            String directive = split < 0 ? raw : raw.substring(0, split);
            String rest = split < 0 ? "" : raw.substring(split + 1).trim();
            steps.add(new QaStep(i + 1, directive, rest, raw));
        }
        return Collections.unmodifiableList(steps);
    }
}
