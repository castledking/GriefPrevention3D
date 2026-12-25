package com.griefprevention.fabric;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.NotNull;

/** Undoing what a client did to an inventory before the server refused it. */
final class FabricInventories
{
    private FabricInventories()
    {
    }

    static void resend(@NotNull ServerPlayer player, @NotNull AbstractContainerMenu menu)
    {
        menu.sendAllDataToRemote();
    }
}
