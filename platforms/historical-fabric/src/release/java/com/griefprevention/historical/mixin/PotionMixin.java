package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.living.effect.StatusEffectInstance;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.projectile.PotionEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import static net.minecraft.entity.living.effect.StatusEffect.*;

/** A single splash can reach different claims, and a custom potion can mix helpful and harmful effects. */
@Mixin(PotionEntity.class)
abstract class PotionMixin
{
    @Redirect(method = "onCollision(Lnet/minecraft/world/HitResult;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/living/effect/StatusEffect;affectHealth(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/entity/living/LivingEntity;ID)V"))
    private void gp3d$instant(StatusEffect effect, LivingEntity source, LivingEntity target, int amplifier, double strength)
    {
        StatusEffect healing = target.isAffectedBySmite() ? INSTANT_DAMAGE : INSTANT_HEALTH;
        if (source == target || effect == healing || HistoricalServer.mayHit(source, target))
            effect.affectHealth(source, target, amplifier, strength);
    }

    @Redirect(method = "onCollision(Lnet/minecraft/world/HitResult;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/living/LivingEntity;addStatusEffect(Lnet/minecraft/entity/living/effect/StatusEffectInstance;)V"))
    private void gp3d$timed(LivingEntity target, StatusEffectInstance instance)
    {
        LivingEntity source = ((PotionEntity) (Object) this).getThrower();
        if (source == target || gp3d$helpful(BY_ID[instance.getId()], target) || HistoricalServer.mayHit(source, target))
            target.addStatusEffect(instance);
    }

    private static boolean gp3d$helpful(StatusEffect effect, LivingEntity target)
    {
        // Jump boost can free fenced animals. Unknown modded effects need the same checks as damage.
        return effect == SPEED || effect == HASTE || effect == STRENGTH || effect == REGENERATION
                || effect == RESISTANCE || effect == FIRE_RESISTANCE || effect == WATER_BREATHING
                || effect == INVISIBILITY || effect == NIGHTVISION || effect == HEALTH_BOOST
                || effect == ABSORPTION || effect == SATURATION || (effect == JUMP_BOOST && target instanceof PlayerEntity);
    }
}
