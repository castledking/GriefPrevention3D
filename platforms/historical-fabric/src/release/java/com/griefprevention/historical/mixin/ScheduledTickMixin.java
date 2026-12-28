package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import com.griefprevention.historical.SavedTick;
import net.minecraft.block.Block;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Random;

@Mixin(ServerWorld.class)
abstract class ScheduledTickMixin
{
    @Inject(method = {"scheduleTick(IIILnet/minecraft/block/Block;II)V", "loadScheduledTick(IIILnet/minecraft/block/Block;II)V"},
            at = @At("HEAD"), cancellable = true, require = 2)
    private void gp3d$queue(int x, int y, int z, Block block, int delay, int priority, CallbackInfo ci)
    {
        World world = (World) (Object) this;
        if (!MachineAccess.canSchedule(world, x, y, z, block) && !SavedTick.consume(world, x, y, z, block)) ci.cancel();
    }

    @Redirect(method = {"scheduleTick(IIILnet/minecraft/block/Block;II)V", "doScheduledTicks(Z)Z", "tickChunks()V"}, require = 3,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;tick(Lnet/minecraft/world/World;IIILjava/util/Random;)V"))
    private void gp3d$blockTick(Block block, World world, int x, int y, int z, Random random)
    {
        MachineAccess.blockTick(block, world, x, y, z, random);
    }
}
