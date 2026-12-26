package com.griefprevention.fixture.mixin;

import net.minecraft.world.ScheduledTick;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Set;

/** Beta exposes no public query for its in-memory pending ticks. */
@Mixin(World.class)
public interface ScheduledTicksAccess
{
    @Accessor("scheduledTicks")
    Set<ScheduledTick> gp3dTest$pending();
}
