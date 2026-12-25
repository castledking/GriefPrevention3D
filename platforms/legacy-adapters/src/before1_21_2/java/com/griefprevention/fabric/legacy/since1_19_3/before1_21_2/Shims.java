package com.griefprevention.fabric.legacy.since1_19_3.before1_21_2;

import com.griefprevention.fabric.legacy.annotation.ShimFor;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

/** Of the releases before 1.21.2, those that already have {@code BuiltInRegistries}. */
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.core.Registry")
    static final class RegistryLookups
    {
        static Object getValue(Registry<?> registry, Identifier id)
        {
            return registry.get(id);
        }
    }
}
