package com.chunkporter.core.container;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntPredicate;

/**
 * Decides which slots of a container menu belong to the opened block entity.
 *
 * <p>Menus mix the container's own slots with the player inventory slots
 * (main inventory + hotbar). Only the container-owned slots are snapshot
 * content; the player inventory is the player's, not the block entity's, and
 * must never leak into a {@link ContainerSnapshot}.</p>
 *
 * <p>The caller supplies, for each menu slot index, whether that slot is owned
 * by the player inventory; everything else counts as block-entity-owned. This
 * keeps the rule Minecraft-free and testable: the loader side resolves slot
 * ownership from the live menu (a slot belongs to the player inventory exactly
 * when its container is the player's inventory).</p>
 */
public final class SlotFilter {

    private SlotFilter() {
    }

    /**
     * The menu-slot indices that belong to the block entity, in menu order.
     *
     * @param menuSlotCount      the menu's total slot count
     * @param playerInventoryOwned whether the slot at the given menu index is
     *                             owned by the player inventory
     * @return the block-entity-owned menu-slot indices
     */
    public static List<Integer> blockEntitySlots(int menuSlotCount, IntPredicate playerInventoryOwned) {
        Objects.requireNonNull(playerInventoryOwned, "playerInventoryOwned");
        if (menuSlotCount < 0) {
            throw new IllegalArgumentException("menuSlotCount must not be negative, was " + menuSlotCount);
        }
        List<Integer> owned = new ArrayList<Integer>(menuSlotCount);
        for (int i = 0; i < menuSlotCount; i++) {
            if (!playerInventoryOwned.test(i)) {
                owned.add(Integer.valueOf(i));
            }
        }
        return owned;
    }
}
