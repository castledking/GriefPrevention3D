package com.griefprevention.fabric;

import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/** The questions potion protection asks about an effect. Effects are held differently before 1.20.5. */
@ApiStatus.Internal
public final class FabricEffects
{
    private FabricEffects()
    {
    }

    public static boolean isWeaving(@NotNull MobEffectInstance effect)
    {
        return effect.getEffect().equals(MobEffects.WEAVING);
    }

    static boolean isHarmful(@NotNull MobEffectInstance effect)
    {
        return !effect.getEffect().value().isBeneficial();
    }

    static boolean isJumpBoost(@NotNull MobEffectInstance effect)
    {
        // By id: the MobEffects field was JUMP before 1.21.5 and JUMP_BOOST after.
        return effect.getEffect().is(Identifier.withDefaultNamespace("jump_boost"));
    }
}
