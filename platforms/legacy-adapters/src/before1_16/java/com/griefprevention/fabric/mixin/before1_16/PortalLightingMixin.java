package com.griefprevention.fabric.mixin.before1_16;

import com.griefprevention.fabric.legacy.PortalFrame;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.block.NetherPortalBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Fire looks for a frame to light here; without one it stays fire. */
@Mixin(NetherPortalBlock.class)
abstract class PortalLightingMixin
{
    @ModifyReturnValue(method = "isPortal", at = @At("RETURN"))
    private NetherPortalBlock.PortalShape griefPrevention$light(NetherPortalBlock.PortalShape shape)
    {
        return shape == null || ((PortalFrame) shape).griefPrevention$mayLight() ? shape : null;
    }
}
