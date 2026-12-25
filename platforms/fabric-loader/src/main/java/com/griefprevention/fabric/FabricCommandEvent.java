package com.griefprevention.fabric;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;

/** Command registration, after every other mod's. */
final class FabricCommandEvent
{
    private static final Identifier AFTER_OTHER_MODS =
            Identifier.fromNamespaceAndPath(ModPlatform.MOD_ID, "after_other_mods");

    private FabricCommandEvent()
    {
    }

    static void register(@NotNull Consumer<CommandDispatcher<CommandSourceStack>> listener)
    {
        // Registering after other mods lets install() see their commands and step aside, instead of
        // another mod merging its command into a GriefPrevention name such as /create.
        CommandRegistrationCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_OTHER_MODS);
        CommandRegistrationCallback.EVENT.register(AFTER_OTHER_MODS,
                (dispatcher, buildContext, selection) -> listener.accept(dispatcher));
    }
}
