package com.chunkporter.forge.mixin;

import net.minecraft.inventory.DoubleSidedInventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes the two halves of a 1.14.4 {@link DoubleSidedInventory} (vanilla's
 * double-chest backing container) so the container capture can resolve which
 * half a menu slot belongs to.
 *
 * <p>Field SRG names verified with {@code javap} against
 * {@code forge-1.14.4-28.2.28-srg.jar}: {@code container1 = field_70477_b},
 * {@code container2 = field_70478_c} (identical to the 1.18/1.20.1
 * {@code DoubleSidedInventory} fields).</p>
 */
@Mixin(DoubleSidedInventory.class)
public interface CompoundContainerAccessor {

    /** The first (left/top) half inventory. */
    @Accessor("container1")
    net.minecraft.inventory.IInventory chunkporter$container1();

    /** The second (right/bottom) half inventory. */
    @Accessor("container2")
    net.minecraft.inventory.IInventory chunkporter$container2();
}
