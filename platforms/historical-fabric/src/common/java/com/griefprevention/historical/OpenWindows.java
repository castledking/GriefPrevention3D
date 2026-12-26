package com.griefprevention.historical;

import com.griefprevention.historical.mixin.DoubleInventoryAccessor;
import com.griefprevention.historical.mixin.InventorySlotAccessor;
import com.griefprevention.legacy.LegacyClaims;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.inventory.DoubleInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import java.util.UUID;

/** A claim edit can revoke access before the next packet in the same tick. */
final class OpenWindows
{
    private OpenWindows() {}

    static void recheck(LegacyClaims claims, ServerPlayerEntity player, UUID id)
    {
        if (player.menu == player.playerMenu) return;
        Inventory previous = null;
        for (Object slot : player.menu.slots)
        {
            Inventory inventory = ((InventorySlotAccessor) slot).gp3d$inventory();
            if (inventory == previous) continue;
            previous = inventory;
            if (allowed(claims, inventory, id)) continue;

            // Preserve any authorized transfer already on the cursor. A vanilla
            // close drops only the remainder if the player's inventory is full.
            ItemStack carried = player.inventory.getCursorItem();
            if (carried != null)
            {
                player.inventory.addItem(carried);
                if (carried.size == 0) player.inventory.setCursorItem(null);
            }
            player.closeMenu();
            return;
        }
    }

    private static boolean allowed(LegacyClaims claims, Inventory inventory, UUID id)
    {
        if (inventory instanceof DoubleInventory)
        {
            DoubleInventoryAccessor halves = (DoubleInventoryAccessor) inventory;
            return allowed(claims, halves.gp3d$first(), id) && allowed(claims, halves.gp3d$second(), id);
        }
        if (inventory instanceof BlockEntity)
        {
            BlockEntity tile = (BlockEntity) inventory;
            World level = Game.world(tile);
            if (level == null || !HistoricalServer.safeChest(level, tile.x, tile.y, tile.z)) return false;
            String world = HistoricalServer.world(level);
            return Game.container(level, tile.x, tile.y, tile.z)
                    ? claims.canUse(id, world, tile.x, tile.y, tile.z)
                    : claims.canBuild(id, world, tile.x, tile.y, tile.z);
        }
        if (inventory instanceof Entity)
        {
            Entity entity = (Entity) inventory;
            return claims.canBuild(id, HistoricalServer.world(entity.world), (int) Math.floor(entity.x),
                    (int) Math.floor(entity.y), (int) Math.floor(entity.z));
        }
        return true;
    }
}
