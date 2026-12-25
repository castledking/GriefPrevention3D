package com.griefprevention.fabric.legacy.since1_18_2.before1_19_3;

import com.griefprevention.fabric.legacy.annotation.Field;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.tags.BlockTags")
    static final class Tags
    {
        /** Hanging signs came with 1.19.3. */
        @Field
        static TagKey<Block> ALL_SIGNS()
        {
            return BlockTags.SIGNS;
        }
    }
}
