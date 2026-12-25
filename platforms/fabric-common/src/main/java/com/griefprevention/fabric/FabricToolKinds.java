package com.griefprevention.fabric;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

/** Items and blocks recognized by tags that older releases lack. */
final class FabricToolKinds
{
    /** By id: the tag and its BlockTags field only exist from 1.21.9; earlier releases have no statues. */
    private static final TagKey<Block> COPPER_GOLEM_STATUES =
            TagKey.create(Registries.BLOCK, Identifier.withDefaultNamespace("copper_golem_statues"));

    private FabricToolKinds()
    {
    }

    /**
     * Axes strip and scrape, hoes till, shovels flatten paths. Looked up by tag: 26.3 turned these
     * tools into plain items with components, removing their classes.
     */
    static boolean reshapesWorld(@NotNull ItemStack stack)
    {
        return stack.is(ItemTags.AXES) || stack.is(ItemTags.HOES) || stack.is(ItemTags.SHOVELS);
    }

    static boolean isCopperGolemStatue(@NotNull BlockState state)
    {
        return state.is(COPPER_GOLEM_STATUES);
    }
}
