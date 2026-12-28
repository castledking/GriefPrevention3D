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

/** Check both claim edits and containers whose location can change while open. */
final class OpenWindows
{
    private OpenWindows() {}

    static boolean moving(ServerPlayerEntity player)
    {
        // Vanilla storage carts put their own slots before the player's inventory.
        return player.menu != player.playerMenu && !player.menu.slots.isEmpty()
                && ((InventorySlotAccessor) player.menu.slots.get(0)).gp3d$inventory() instanceof Entity;
    }

    static boolean recheck(LegacyClaims claims, ServerPlayerEntity player, UUID id)
    {
        if (player.menu == player.playerMenu) return true;
        Inventory previous = null;
        for (Object slot : player.menu.slots)
        {
            Inventory inventory = ((InventorySlotAccessor) slot).gp3d$inventory();
            if (inventory == previous) continue;
            previous = inventory;
            if (allowed(claims, player, inventory, id)) continue;

            // Preserve any authorized transfer already on the cursor. A vanilla
            // close drops only the remainder if the player's inventory is full.
            ItemStack carried = player.inventory.getCursorItem();
            if (carried != null)
            {
                player.inventory.addItem(carried);
                if (carried.size == 0) player.inventory.setCursorItem(null);
            }
            player.closeMenu();
            return false;
        }
        return true;
    }

    private static boolean allowed(LegacyClaims claims, ServerPlayerEntity player, Inventory inventory, UUID id)
    {
        if (inventory instanceof DoubleInventory)
        {
            // Check the actual open halves independently. A viewer can have trust on both sides of a border.
            DoubleInventoryAccessor halves = (DoubleInventoryAccessor) inventory;
            return allowed(claims, player, halves.gp3d$first(), id) && allowed(claims, player, halves.gp3d$second(), id);
        }
        if (inventory instanceof BlockEntity)
        {
            BlockEntity tile = (BlockEntity) inventory;
            World level = Game.world(tile);
            if (level == null) return false;
            String world = HistoricalServer.world(level);
            return Game.container(level, tile.x, tile.y, tile.z)
                    ? claims.canUse(id, world, tile.x, tile.y, tile.z)
                    : claims.canBuild(id, world, tile.x, tile.y, tile.z);
        }
        if (inventory instanceof Entity)
        {
            Entity entity = (Entity) inventory;
            if (entity.removed || entity.world != player.world) return false;
            return claims.canBuild(id, HistoricalServer.world(entity.world), (int) Math.floor(entity.x),
                    (int) Math.floor(entity.y), (int) Math.floor(entity.z));
        }
        return true;
    }
}
