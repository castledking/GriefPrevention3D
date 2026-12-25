package com.griefprevention.fabric;

import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import org.jetbrains.annotations.NotNull;

/** Players breaking blocks: before, after, and when it was refused. */
final class FabricBlockBreakEvents
{
    private FabricBlockBreakEvents()
    {
    }

    static void before(@NotNull ModPlatform.BlockBreakBeforeListener listener)
    {
        PlayerBlockBreakEvents.BEFORE.register(listener::allowBlockBreak);
    }

    static void after(@NotNull ModPlatform.BlockBreakListener listener)
    {
        PlayerBlockBreakEvents.AFTER.register(listener::onBlockBreak);
    }

    static void canceled(@NotNull ModPlatform.BlockBreakListener listener)
    {
        PlayerBlockBreakEvents.CANCELED.register(listener::onBlockBreak);
    }
}
