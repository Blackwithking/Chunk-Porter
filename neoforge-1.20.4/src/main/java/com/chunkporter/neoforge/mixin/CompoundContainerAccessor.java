package com.chunkporter.neoforge.mixin;

import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read access to the two halves of a {@link CompoundContainer} (a double
 * chest's combined container).
 *
 * <p>Container snapshots must attribute each menu slot to the block entity
 * that actually owns it: the clicked chest's own {@code Items} indices are
 * not the compound's raw indices when the clicked half is the second one.
 * The halves are private in vanilla, so this accessor is the mixin-blessed
 * way to read them.</p>
 */
@Mixin(CompoundContainer.class)
public interface CompoundContainerAccessor {

    @Accessor("container1")
    Container chunkporter$container1();

    @Accessor("container2")
    Container chunkporter$container2();
}
