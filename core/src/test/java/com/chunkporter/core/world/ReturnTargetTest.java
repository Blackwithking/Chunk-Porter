package com.chunkporter.core.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/** T40 decision logic: which return path a {@link SourceMark} selects. */
class ReturnTargetTest {

    @Test
    void noMarkMeansNoSplitAndNoTarget() {
        assertFalse(ReturnTarget.from(Optional.<SourceMark>empty()).isPresent(),
                "a world without a source mark must leave the pause screen untouched");
    }

    @Test
    void serverMarkSelectsTheServerPath() {
        ReturnTarget target = ReturnTarget.from(
                SourceMark.server("My Server", "mc.example.com:25565", 1_000L));

        assertEquals(ReturnTarget.Kind.SERVER, target.kind());
        assertEquals("My Server", target.name());
        assertEquals(Optional.of("mc.example.com:25565"), target.address());
        assertEquals(Optional.empty(), target.saveName());
    }

    @Test
    void saveMarkSelectsTheSavePath() {
        ReturnTarget target = ReturnTarget.from(SourceMark.save("my_old_world", 2_000L));

        assertEquals(ReturnTarget.Kind.SAVE, target.kind());
        assertEquals("my_old_world", target.name());
        assertEquals(Optional.of("my_old_world"), target.saveName());
        assertEquals(Optional.empty(), target.address());
    }

    @Test
    void presentOptionalIsResolved() {
        Optional<ReturnTarget> target = ReturnTarget.from(
                Optional.of(SourceMark.server("S", "1.2.3.4:25565", 3L)));

        assertTrue(target.isPresent());
        assertEquals(ReturnTarget.Kind.SERVER, target.get().kind());
    }

    @Test
    void blankServerAddressStillProducesATarget() {
        // A blank address is rejected at click time with a precise message; the
        // decision layer must not silently hide the return button.
        ReturnTarget target = ReturnTarget.from(SourceMark.server("Broken", "", 4L));

        assertEquals(ReturnTarget.Kind.SERVER, target.kind());
        assertEquals(Optional.of(""), target.address());
    }

    @Test
    void targetsWithSameFieldsAreEqual() {
        SourceMark mark = SourceMark.save("same", 5L);

        assertEquals(ReturnTarget.from(mark), ReturnTarget.from(mark));
        assertEquals(ReturnTarget.from(mark).hashCode(), ReturnTarget.from(mark).hashCode());
    }

    @Test
    void serverAndSaveTargetsDiffer() {
        assertFalse(ReturnTarget.from(SourceMark.server("x", "h:1", 6L))
                .equals(ReturnTarget.from(SourceMark.save("x", 6L))));
    }
}
