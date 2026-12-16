package com.chunkporter.core.command;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract tests for {@link CommandParser}: every subcommand happy path,
 * every documented failure mode, and the guarantee that parsing never
 * throws on user input.
 */
class CommandParserTest {

    private static ParseResult.Error parseError(String input) {
        ParseResult result = CommandParser.parse(input);
        assertInstanceOf(ParseResult.Error.class, result,
                "expected an error for input: " + input);
        return (ParseResult.Error) result;
    }

    private static CommandLine parseOk(String input) {
        ParseResult result = CommandParser.parse(input);
        assertInstanceOf(ParseResult.Success.class, result,
                "expected success for input: " + input
                        + " but got: " + describe(result));
        return ((ParseResult.Success) result).command();
    }

    private static String describe(ParseResult result) {
        if (result instanceof ParseResult.Error) {
            ParseResult.Error error = (ParseResult.Error) result;
            return error.messageKey() + "/" + error.detail();
        }
        return "success";
    }

    // ---- happy paths: all five subcommands with their flags ----

    @Test
    void exportWithRadiusNameAndStrict() {
        CommandLine cmd = parseOk(
                "/chunkporter export --radius 4 --name my_base --strict");
        assertEquals(Subcommand.EXPORT, cmd.subcommand());
        assertEquals("chunkporter", cmd.name());
        assertEquals(Arrays.asList("4"), cmd.flagValues("radius"));
        assertEquals(Arrays.asList("my_base"), cmd.flagValues("name"));
        assertTrue(cmd.hasFlag("strict"));
        assertTrue(cmd.args().isEmpty());
        assertEquals("/chunkporter export --radius 4 --name my_base --strict",
                cmd.raw());
    }

    @Test
    void exportWithRectConsumesFourIntegersIncludingNegatives() {
        CommandLine cmd = parseOk(
                "/chunkporter export --rect -32 -16 15 31");
        assertEquals(Subcommand.EXPORT, cmd.subcommand());
        assertEquals(Arrays.asList("-32", "-16", "15", "31"),
                cmd.flagValues("rect"));
        assertFalse(cmd.hasFlag("radius"));
    }

    @Test
    void cacheInfoKeepsPositionalArgs() {
        CommandLine cmd = parseOk("/chunkporter cache info");
        assertEquals(Subcommand.CACHE, cmd.subcommand());
        assertEquals(Arrays.asList("info"), cmd.args());
        assertTrue(cmd.flags().isEmpty());
    }

    @Test
    void cacheClearKeepsPositionalArgs() {
        CommandLine cmd = parseOk("/chunkporter cache clear");
        assertEquals(Subcommand.CACHE, cmd.subcommand());
        assertEquals(Arrays.asList("clear"), cmd.args());
    }

    @Test
    void infoKeepsFileArgument() {
        CommandLine cmd = parseOk("/chunkporter info cport-foo.cport");
        assertEquals(Subcommand.INFO, cmd.subcommand());
        assertEquals(Arrays.asList("cport-foo.cport"), cmd.args());
    }

    @Test
    void importIntoCurrentWithAtParses() {
        CommandLine cmd = parseOk(
                "/chunkporter import base.cport --into-current --at 3 -5");
        assertEquals(Subcommand.IMPORT, cmd.subcommand());
        assertEquals(Arrays.asList("base.cport"), cmd.args());
        assertTrue(cmd.hasFlag("into-current"));
        assertEquals(Arrays.asList("3", "-5"), cmd.flagValues("at"));
        assertFalse(cmd.hasFlag("to-origin"));
    }

    @Test
    void importToOriginWithNameParses() {
        CommandLine cmd = parseOk(
                "/chunkporter import base.cport --into-current --to-origin"
                        + " --name copied");
        assertEquals(Subcommand.IMPORT, cmd.subcommand());
        assertTrue(cmd.hasFlag("to-origin"));
        assertFalse(cmd.hasFlag("at"));
        assertEquals(Arrays.asList("copied"), cmd.flagValues("name"));
    }

    @Test
    void preflightWithRadiusAndStrict() {
        CommandLine cmd = parseOk("/chunkporter preflight --radius 2 --strict");
        assertEquals(Subcommand.PREFLIGHT, cmd.subcommand());
        assertEquals(Arrays.asList("2"), cmd.flagValues("radius"));
        assertTrue(cmd.hasFlag("strict"));
    }

    @Test
    void leadingSlashIsOptional() {
        CommandLine cmd = parseOk("chunkporter cache info");
        assertEquals(Subcommand.CACHE, cmd.subcommand());
        assertEquals(Arrays.asList("info"), cmd.args());
    }

    @Test
    void leadingSpacesAreIgnored() {
        CommandLine cmd = parseOk("   /chunkporter cache info   ");
        assertEquals(Subcommand.CACHE, cmd.subcommand());
        assertEquals(Arrays.asList("info"), cmd.args());
    }

    // ---- failure paths ----

    @Test
    void unknownSubcommandNamesTheToken() {
        ParseResult.Error error = parseError("/chunkporter frobnicate");
        assertEquals(UsageText.KEY_UNKNOWN_SUBCOMMAND, error.messageKey());
        assertEquals("frobnicate", error.detail());
    }

    @Test
    void missingSubcommandIsUsageError() {
        ParseResult.Error error = parseError("/chunkporter");
        assertEquals(UsageText.KEY_MISSING_SUBCOMMAND, error.messageKey());
        assertNull(error.detail());
    }

    @Test
    void emptyInputIsHandled() {
        assertEquals(UsageText.KEY_EMPTY, parseError("").messageKey());
        assertEquals(UsageText.KEY_EMPTY, parseError("    ").messageKey());
        assertEquals(UsageText.KEY_EMPTY, parseError("/").messageKey());
        assertEquals(UsageText.KEY_EMPTY, parseError(null).messageKey());
    }

    @Test
    void unknownFlagNamesTheFlag() {
        ParseResult.Error error =
                parseError("/chunkporter export --frobnicate 1");
        assertEquals(UsageText.KEY_UNKNOWN_FLAG, error.messageKey());
        assertEquals("--frobnicate", error.detail());
    }

    @Test
    void flagNotAllowedOnThisSubcommandIsUnknownFlag() {
        // --to-origin is import-only; export rejects it by name.
        ParseResult.Error error =
                parseError("/chunkporter export --radius 1 --to-origin");
        assertEquals(UsageText.KEY_UNKNOWN_FLAG, error.messageKey());
        assertEquals("--to-origin", error.detail());
    }

    @Test
    void atPlusToOriginIsConflictError() {
        // T14 depends on this exact behaviour.
        ParseResult.Error error = parseError(
                "/chunkporter import base.cport --into-current --at 1 2"
                        + " --to-origin");
        assertEquals(UsageText.KEY_FLAG_CONFLICT, error.messageKey());
        assertEquals("--at cannot be combined with --to-origin",
                error.detail());
    }

    @Test
    void rectWithOnlyThreeArgsIsArityError() {
        ParseResult.Error error =
                parseError("/chunkporter export --rect 1 2 3");
        assertEquals(UsageText.KEY_FLAG_ARITY, error.messageKey());
        assertTrue(error.detail().contains("--rect"),
                "detail must name the flag: " + error.detail());
        assertTrue(error.detail().contains("got 3"),
                "detail must count the values given: " + error.detail());
    }

    @Test
    void rectWithNonIntegerValueIsNamed() {
        ParseResult.Error error =
                parseError("/chunkporter export --rect 1 2 x 4");
        assertEquals(UsageText.KEY_NOT_INTEGER, error.messageKey());
        assertTrue(error.detail().contains("'x'"),
                "detail must name the bad value: " + error.detail());
    }

    @Test
    void radiusWithoutValueIsArityError() {
        ParseResult.Error error =
                parseError("/chunkporter export --radius --strict");
        assertEquals(UsageText.KEY_FLAG_ARITY, error.messageKey());
        assertTrue(error.detail().contains("--radius"),
                "detail must name the flag: " + error.detail());
    }

    @Test
    void radiusWithNonIntegerIsNamed() {
        ParseResult.Error error =
                parseError("/chunkporter preflight --radius big");
        assertEquals(UsageText.KEY_NOT_INTEGER, error.messageKey());
        assertTrue(error.detail().contains("'big'"),
                "detail must name the bad value: " + error.detail());
    }

    @Test
    void chunkporterxIsNotOurs() {
        ParseResult.Error error = parseError("/chunkporterx cache info");
        assertEquals(UsageText.KEY_NOT_CHUNKPORTER, error.messageKey());
        assertEquals("chunkporterx", error.detail());
    }

    @Test
    void otherCommandsAreNotOurs() {
        assertEquals(UsageText.KEY_NOT_CHUNKPORTER,
                parseError("/help").messageKey());
        assertEquals(UsageText.KEY_NOT_CHUNKPORTER,
                parseError("/tp 1 2 3").messageKey());
        assertEquals(UsageText.KEY_NOT_CHUNKPORTER,
                parseError("hello there").messageKey());
    }

    @Test
    void parseNeverThrowsOnHostileInput() {
        String[] hostile = {
                "", "   ", "/", "//", "---", "--", "/chunkporter --",
                "/chunkporter export --rect", "/chunkporter export --rect 1",
                "/chunkporter export --rect 1 2 3 4 5 6",
                "/chunkporter export --name", "/chunkporter import f --at",
                "/chunkporter import f --at 1", "/chunkporter cache info extra",
                "/chunkporter export --radius 99999999999999999999",
                "/chunkporter\0export", " chunkporter", "/ chunkporter",
                "/chunkporter export --RECT 1 2 3 4",
        };
        for (String input : hostile) {
            ParseResult result = CommandParser.parse(input);
            assertTrue(result instanceof ParseResult.Success
                            || result instanceof ParseResult.Error,
                    "parse must return a result for: " + input);
        }
    }
}
