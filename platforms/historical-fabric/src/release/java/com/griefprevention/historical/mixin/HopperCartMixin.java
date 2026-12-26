package com.griefprevention.historical.mixin;

import com.griefprevention.historical.Game;
import net.minecraft.entity.vehicle.HopperMinecartEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

@Mixin(HopperMinecartEntity.class)
abstract class HopperCartMixin
{
    @ModifyVariable(method = "transferItems()Z", at = @At("STORE"), ordinal = 0)
    private List<?> gp3d$drops(List<?> items)
    {
        HopperMinecartEntity cart = (HopperMinecartEntity) (Object) this;
        return Game.eligibleDrop(items, cart.world, cart.x, cart.y, cart.z);
    }
}
