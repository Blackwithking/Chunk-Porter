package com.chunkporter.core.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** T40 geometry: the original button rectangle is split without gaps or overlap. */
class PauseButtonPlanTest {

    @Test
    void evenWidthSplitsIntoTwoEqualHalves() {
        PauseButtonPlan plan = PauseButtonPlan.split(10, 20, 204, 20);

        assertEquals(new PauseButtonPlan.Rect(10, 20, 102, 20), plan.left());
        assertEquals(new PauseButtonPlan.Rect(112, 20, 102, 20), plan.right());
    }

    @Test
    void oddWidthGivesTheExtraPixelToTheVanillaRightHalf() {
        PauseButtonPlan plan = PauseButtonPlan.split(0, 0, 203, 20);

        assertEquals(101, plan.left().width());
        assertEquals(1, plan.right().width() - plan.left().width(),
                "the right half keeps the odd pixel");
        assertEquals(101, plan.right().x());
        assertEquals(102, plan.right().width());
    }

    @Test
    void minimumSplittableWidthWorks() {
        PauseButtonPlan plan = PauseButtonPlan.split(0, 0, 2, 1);

        assertEquals(new PauseButtonPlan.Rect(0, 0, 1, 1), plan.left());
        assertEquals(new PauseButtonPlan.Rect(1, 0, 1, 1), plan.right());
    }

    @Test
    void negativeCoordinatesArePreserved() {
        PauseButtonPlan plan = PauseButtonPlan.split(-5, -7, 100, 9);

        assertEquals(-5, plan.left().x());
        assertEquals(-7, plan.left().y());
        assertEquals(45, plan.right().x());
        assertEquals(9, plan.right().height());
    }

    @Test
    void everyWidthCoversTheOriginalRectangleExactly() {
        for (int width = 2; width <= 400; width++) {
            PauseButtonPlan plan = PauseButtonPlan.split(37, 61, width, 20);

            assertEquals(width, plan.left().width() + plan.right().width(),
                    "width accounting for " + width);
            assertEquals(plan.left().x() + plan.left().width(), plan.right().x(),
                    "no gap or overlap for " + width);
            assertTrue(plan.left().width() <= plan.right().width(),
                    "right half must not be smaller for " + width);
            assertTrue(plan.right().width() - plan.left().width() <= 1,
                    "halves differ by at most one pixel for " + width);
            assertEquals(plan.left().y(), plan.right().y());
            assertEquals(plan.left().height(), plan.right().height());
        }
    }

    @Test
    void widthBelowTwoIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> PauseButtonPlan.split(0, 0, 1, 20));
        assertThrows(IllegalArgumentException.class, () -> PauseButtonPlan.split(0, 0, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> PauseButtonPlan.split(0, 0, -4, 20));
    }

    @Test
    void nonPositiveHeightIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> PauseButtonPlan.split(0, 0, 204, 0));
        assertThrows(IllegalArgumentException.class, () -> PauseButtonPlan.split(0, 0, 204, -1));
    }
}
