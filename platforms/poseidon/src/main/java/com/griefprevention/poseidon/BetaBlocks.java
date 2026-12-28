package com.griefprevention.poseidon;

import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;

/**
 * On early CraftBukkit a Block can still read a retired chunk after it reloads.
 * Use the same world lookups as the server's interaction code for both ID and data.
 */
final class BetaBlocks
{
    private BetaBlocks() {}

    static int type(Block block)
    {
        return block.getWorld().getBlockTypeIdAt(block.getX(), block.getY(), block.getZ());
    }

    static byte data(Block block)
    {
        return (byte) ((CraftWorld) block.getWorld()).getHandle().getData(block.getX(), block.getY(), block.getZ());
    }
}
