package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.BucketItem;
import net.minecraft.item.ItemStack;
import net.minecraft.world.HitResult;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(BucketItem.class)
abstract class BucketMixin
{
    // Buckets also work via right-click in air. Keep the server's own raycast.
    @ModifyVariable(method = "startUsing(Lnet/minecraft/item/ItemStack;Lnet/minecraft/world/World;Lnet/minecraft/entity/living/player/PlayerEntity;)Lnet/minecraft/item/ItemStack;",
            at = @At("STORE"), ordinal = 0)
    private HitResult gp3d$bucket(HitResult hit, ItemStack stack, World level, PlayerEntity player)
    {
        if (hit == null) return null;
        if (hit.entity != null)
            return HistoricalServer.claimed(level, (int) Math.floor(hit.entity.x),
                    (int) Math.floor(hit.entity.y), (int) Math.floor(hit.entity.z)) ? null : hit;
        return HistoricalServer.mayBuild(player, level, hit.x, hit.y, hit.z, hit.face) ? hit : null;
    }
}
