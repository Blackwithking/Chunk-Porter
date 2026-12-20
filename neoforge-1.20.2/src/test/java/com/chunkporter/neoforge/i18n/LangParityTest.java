package com.chunkporter.neoforge.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Lang resource contract: {@code en_us.json} and {@code zh_cn.json} must carry
 * the exact same key set, every entry non-blank, and every pair must use the
 * same positional placeholders (a translation that drops {@code %2$s} would
 * render wrong data). Both resources are parsed directly, and the parity
 * report is published as {@code qa/T19/lang-parity.txt}.
 */
class LangParityTest {

    private static final Pattern ENTRY = Pattern.compile(
            "^\\s*\"((?:[^\"\\\\]|\\\\.)+)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*,?\\s*$");

    private static final Pattern PLACEHOLDER = Pattern.compile("%(\\d+\\$)?[sdf]");

    private static final String[] SENTINEL_KEYS = {
            "gui.chunkporter.return_to_source",
            "commands.chunkporter.usage.header",
            "commands.chunkporter.error.unknown_flag",
            "commands.chunkporter.cache.cleared",
            "commands.chunkporter.import.creating",
            "commands.chunkporter.server.cap_exceeded",
            "commands.chunkporter.transfer.received",
    };

    @Test
    void bothFilesCarryTheIdenticalKeySet() throws IOException {
        Map<String, String> en = parse("/assets/chunkporter/lang/en_us.json");
        Map<String, String> zh = parse("/assets/chunkporter/lang/zh_cn.json");

        TreeSet<String> missingInZh = new TreeSet<String>(en.keySet());
        missingInZh.removeAll(zh.keySet());
        TreeSet<String> missingInEn = new TreeSet<String>(zh.keySet());
        missingInEn.removeAll(en.keySet());

        List<String> report = new ArrayList<String>();
        report.add("T19 lang parity report");
        report.add("en_us.json keys: " + en.size());
        report.add("zh_cn.json keys: " + zh.size());
        report.add("missing in zh_cn: " + (missingInZh.isEmpty() ? "(none)" : missingInZh));
        report.add("missing in en_us: " + (missingInEn.isEmpty() ? "(none)" : missingInEn));

        List<String> problems = new ArrayList<String>();
        for (Map.Entry<String, String> entry : en.entrySet()) {
            String key = entry.getKey();
            String enValue = entry.getValue();
            if (!zh.containsKey(key)) {
                problems.add("missing in zh_cn: " + key);
                continue;
            }
            String zhValue = zh.get(key);
            if (enValue.trim().isEmpty() || zhValue.trim().isEmpty()) {
                problems.add("blank value: " + key);
            }
            if (placeholders(enValue) != placeholders(zhValue)) {
                problems.add("placeholder mismatch: " + key
                        + " en=" + placeholders(enValue) + " zh=" + placeholders(zhValue));
            }
        }
        for (String key : missingInEn) {
            problems.add("missing in en_us: " + key);
        }

        for (String sentinel : SENTINEL_KEYS) {
            assertTrue(en.containsKey(sentinel), "en_us missing sentinel " + sentinel);
            assertTrue(zh.containsKey(sentinel), "zh_cn missing sentinel " + sentinel);
        }

        assertEquals(0, problems.size(), () -> "lang parity problems: " + problems);
        report.add("verdict: PARITY OK (" + en.size() + " identical keys, placeholders match)");

        for (String line : report) {
            System.out.println("[lang-parity] " + line);
        }
        writeReport(report);
    }

    @Test
    void zhTranslationsArePresentForTheGuiKeys() throws IOException {
        Map<String, String> zh = parse("/assets/chunkporter/lang/zh_cn.json");
        for (String key : new String[] {
                "gui.chunkporter.return_to_source",
                "gui.chunkporter.return_failed"}) {
            String value = zh.get(key);
            assertFalse(value == null || value.equals("Chunk Porter"),
                    () -> key + " must be translated in zh_cn");
        }
    }

    private static int placeholders(String value) {
        Matcher matcher = PLACEHOLDER.matcher(value);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static Map<String, String> parse(String resource) throws IOException {
        InputStream stream = LangParityTest.class.getResourceAsStream(resource);
        assertTrue(stream != null, "missing lang resource " + resource);
        Map<String, String> entries = new LinkedHashMap<String, String>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            int lineNo = 0;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.equals("{") || trimmed.equals("}")) {
                    continue;
                }
                Matcher matcher = ENTRY.matcher(line);
                assertTrue(matcher.matches(), resource + ":" + lineNo
                        + " is not a flat key/value entry: " + line);
                entries.put(matcher.group(1), matcher.group(2));
            }
        }
        return entries;
    }

    private static void writeReport(List<String> lines) throws IOException {
        String configured = System.getProperty("chunkporter.t19QaDir");
        Path dir = configured != null ? Paths.get(configured) : Paths.get("..", "qa", "T19");
        Files.createDirectories(dir);
        Files.write(dir.resolve("lang-parity.txt"), lines, StandardCharsets.UTF_8);
    }
}
