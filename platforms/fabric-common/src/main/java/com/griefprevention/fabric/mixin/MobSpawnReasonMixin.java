package com.griefprevention.fabric.mixin;
import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.EntitySpawnReason;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Mob.class)
abstract class MobSpawnReasonMixin {
    @Inject(method = "finalizeSpawn", at = @At("HEAD"))
    private void griefPrevention$reason(CallbackInfoReturnable<SpawnGroupData> cir, @Local(argsOnly = true) EntitySpawnReason reason) {
        FabricWorldProtection.rememberSpawnReason((Mob)(Object)this, reason.name());
    }
}
