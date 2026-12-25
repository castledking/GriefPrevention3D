package com.griefprevention.fabric.legacy.before1_18_2;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.Constants;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.FluidState;

/**
 * A tag was an object that data packs replaced when they were read again, so the shared code holds the
 * tag's id and it is looked up at each use.
 */
@Absent("net.minecraft.tags.TagKey as net.minecraft.resources.Identifier")
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.tags.BlockTags")
    static final class BlockTagIds
    {
        @Constants({})
        static Identifier tag(String field)
        {
            return new Identifier("wool_carpets".equals(field) ? "carpets" : "all_signs".equals(field) ? "signs" : field);
        }
    }

    @ShimFor("net.minecraft.tags.ItemTags")
    static final class ItemTagIds
    {
        @Constants({})
        static Identifier tag(String field)
        {
            return new Identifier(field);
        }
    }

    @ShimFor("net.minecraft.tags.FluidTags")
    static final class FluidTagIds
    {
        @Constants({})
        static Identifier tag(String field)
        {
            return new Identifier(field);
        }
    }

    @ShimFor("net.minecraft.world.level.material.FluidState")
    static final class FluidStates
    {
        /** Lava is all the mod asks about, and servers had no list of the other fluid tags before 1.17. */
        static boolean is(FluidState state, Identifier id)
        {
            return id.getPath().equals("lava") && state.is(FluidTags.LAVA);
        }
    }
}
