package com.griefprevention.fabric.mixin.since1_16_2.before1_21;

import com.griefprevention.fabric.FabricMutationContext;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;

/** Looking for the portal at the far end builds one if there is none; this says for whom. */
@Mixin(Entity.class)
abstract class NetherPortalTravelMixin
{
    @WrapMethod(method = "findDimensionEntryPoint")
    private TeleportTransition griefPrevention$traveler(ServerLevel level, Operation<TeleportTransition> original)
    {
        return FabricMutationContext.during(
                new FabricMutationContext.Context(null, (Entity) (Object) this, true, false, false, false),
                () -> original.call(level));
    }
}
