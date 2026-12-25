package com.griefprevention.fabric;

import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import org.jetbrains.annotations.NotNull;

/** What kind of harm a damage source does. Releases before 1.19.4 have flags in place of tags. */
final class FabricDamageKinds
{
    private FabricDamageKinds()
    {
    }

    static boolean isExplosion(@NotNull DamageSource source)
    {
        return source.is(DamageTypeTags.IS_EXPLOSION);
    }

    static boolean isProjectile(@NotNull DamageSource source)
    {
        return source.is(DamageTypeTags.IS_PROJECTILE);
    }

    /** Fire, explosions, falls, drowning and freezing. */
    static boolean isEnvironmental(@NotNull DamageSource source)
    {
        return source.is(DamageTypeTags.IS_FIRE)
                || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypeTags.IS_FALL)
                || source.is(DamageTypeTags.IS_DROWNING)
                || source.is(DamageTypeTags.IS_FREEZING);
    }
}
