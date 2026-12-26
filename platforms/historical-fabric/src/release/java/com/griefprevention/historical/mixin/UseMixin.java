package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.ServerPlayerInteractionManager;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerInteractionManager.class)
abstract class UseMixin
{
    @Inject(method = "useBlock(Lnet/minecraft/entity/living/player/PlayerEntity;Lnet/minecraft/world/World;Lnet/minecraft/item/ItemStack;IIIIFFF)Z",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$use(PlayerEntity player, World world, ItemStack stack, int x, int y, int z, int face,
                          float hitX, float hitY, float hitZ, CallbackInfoReturnable<Boolean> ci)
    {
        if (!HistoricalServer.mayUse(player, world, stack, x, y, z, face)) ci.setReturnValue(false);
    }
}
