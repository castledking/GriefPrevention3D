package com.griefprevention.fabric.legacy.before1_20_5;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;

@Absent({
        "com.griefprevention.fabric.FabricEffects",
        "com.griefprevention.fabric.mixin.WeavingMobEffectMixin"
})
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.entity.player.Player")
    static final class Players
    {
        /** What the attribute's default and its creative bonus came to be. */
        static double blockInteractionRange(Player player)
        {
            return player.isCreative() ? 5.0D : 4.5D;
        }
    }

    /** Effects are plain objects here, and none of them weaves. */
    @Static
    @ShimFor("com.griefprevention.fabric.FabricEffects")
    static final class Effects
    {
        static boolean isWeaving(MobEffectInstance effect)
        {
            return false;
        }

        static boolean isHarmful(MobEffectInstance effect)
        {
            return !effect.getEffect().isBeneficial();
        }

        static boolean isJumpBoost(MobEffectInstance effect)
        {
            MobEffect type = effect.getEffect();
            return type == MobEffects.JUMP_BOOST;
        }
    }
}
