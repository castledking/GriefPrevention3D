package com.griefprevention.fabric;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** Inventory operations with different Minecraft signatures before 1.17. */
final class FabricInventories
{
    private FabricInventories()
    {
    }

    static void resend(@NotNull ServerPlayer player, @NotNull AbstractContainerMenu menu)
    {
        menu.sendAllDataToRemote();
    }

    static List<Slot> slots(AbstractContainerMenu menu)
    {
        return menu.slots;
    }
}
