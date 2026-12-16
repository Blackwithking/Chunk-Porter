package com.chunkporter.core.container;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Menu-slot ownership filtering: the block-entity-owned slots must exclude
 * every player-inventory slot, for every vanilla layout shape.
 */
class SlotFilterTest {

    @Test
    void singleChestMenuKeepsOnlyContainerSlots() {
        // ChestMenu 3 rows: slots 0-26 belong to the chest, 27-62 to the player
        List<Integer> owned = SlotFilter.blockEntitySlots(63, i -> i >= 27);

        assertEquals(27, owned.size());
        for (int i = 0; i < 27; i++) {
            assertEquals(Integer.valueOf(i), owned.get(i));
        }
    }

    @Test
    void doubleChestMenuKeepsOnlyContainerSlots() {
        // ChestMenu 6 rows: slots 0-53 belong to the container, 54-89 to the player
        List<Integer> owned = SlotFilter.blockEntitySlots(90, i -> i >= 54);

        assertEquals(54, owned.size());
        assertEquals(Integer.valueOf(0), owned.get(0));
        assertEquals(Integer.valueOf(53), owned.get(53));
    }

    @Test
    void playerOnlyMenuHasNoBlockEntitySlots() {
        assertTrue(SlotFilter.blockEntitySlots(36, i -> true).isEmpty());
    }

    @Test
    void furnaceMenuKeepsSlotsInterleavedWithPlayerSlots() {
        // AbstractFurnaceMenu: 0 input, 1 fuel, 2 result, then 3 progress data slots are
        // not slots — menu layout is 0,1,2 container + 3-38 player
        List<Integer> owned = SlotFilter.blockEntitySlots(39, i -> i >= 3);

        assertEquals(3, owned.size());
        assertEquals(Integer.valueOf(0), owned.get(0));
        assertEquals(Integer.valueOf(1), owned.get(1));
        assertEquals(Integer.valueOf(2), owned.get(2));
    }

    @Test
    void emptyMenuHasNoBlockEntitySlots() {
        assertTrue(SlotFilter.blockEntitySlots(0, i -> false).isEmpty());
    }

    @Test
    void negativeSlotCountIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> SlotFilter.blockEntitySlots(-1, i -> false));
        assertThrows(NullPointerException.class,
                () -> SlotFilter.blockEntitySlots(1, null));
    }
}
