package com.griefprevention.fabric.mixin.before1_17;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PistonStructureResolver.class)
public interface PistonStructureResolverAccessor
{
    @Accessor("pushDirection")
    Direction griefPrevention$getPushDirection();
}
