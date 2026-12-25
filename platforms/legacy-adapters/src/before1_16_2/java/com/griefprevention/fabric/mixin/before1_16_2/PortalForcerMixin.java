package com.griefprevention.fabric.mixin.before1_16_2;

import com.griefprevention.compat.Compat;
import com.griefprevention.fabric.FabricMutationContext;
import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.PortalForcer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The portal at the far end was built around the traveler, who is all this gets. */
@Mixin(PortalForcer.class)
abstract class PortalForcerMixin
{
    @WrapMethod(method = "createPortal(Lnet/minecraft/world/entity/Entity;)Z")
    private boolean griefPrevention$traveler(Entity traveler, Operation<Boolean> original)
    {
        return FabricMutationContext.during(
                new FabricMutationContext.Context(null, traveler, true, false, false, false), () -> original.call(traveler));
    }

    @WrapOperation(method = "createPortal(Lnet/minecraft/world/entity/Entity;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean griefPrevention$inside(
            ServerLevel level, BlockPos pos, BlockState state, int flags, Operation<Boolean> original)
    {
        return griefPrevention$mayBuild(level, pos) && original.call(level, pos, state, flags);
    }

    @WrapOperation(method = "createPortal(Lnet/minecraft/world/entity/Entity;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean griefPrevention$frame(ServerLevel level, BlockPos pos, BlockState state, Operation<Boolean> original)
    {
        return griefPrevention$mayBuild(level, pos) && original.call(level, pos, state);
    }

    @Unique
    private static boolean griefPrevention$mayBuild(ServerLevel level, BlockPos pos)
    {
        FabricMutationContext.Context context = FabricMutationContext.current();
        return FabricWorldProtection.mayCreatePortal(level, Compat.listOf(pos), context == null ? null : context.actor());
    }
}
