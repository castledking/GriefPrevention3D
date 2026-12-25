package com.griefprevention.fabric.legacy.since1_16_2.before1_18_2;

import com.griefprevention.fabric.legacy.MissingTags;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase")
    static final class BlockStates
    {
        static boolean is(BlockBehaviour.BlockStateBase state, Identifier id)
        {
            Tag<Block> tag = BlockTags.getAllTags().getTag(id);
            if (tag != null)
            {
                return tag.contains(state.getBlock());
            }
            Identifier block = Registry.BLOCK.getKey(state.getBlock());
            return MissingTags.contains(id.getPath(), block.getNamespace(), block.getPath());
        }
    }

    @ShimFor("net.minecraft.world.item.ItemStack")
    static final class ItemStacks
    {
        static boolean is(ItemStack stack, Identifier id)
        {
            Tag<Item> tag = ItemTags.getAllTags().getTag(id);
            if (tag != null)
            {
                return tag.contains(stack.getItem());
            }
            Identifier item = Registry.ITEM.getKey(stack.getItem());
            return MissingTags.contains(id.getPath(), item.getNamespace(), item.getPath());
        }
    }
}
