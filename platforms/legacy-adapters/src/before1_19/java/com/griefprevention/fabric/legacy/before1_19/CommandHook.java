package com.griefprevention.fabric.legacy.before1_19;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;

import java.util.function.Consumer;

/**
 * Hands over the server's commands once vanilla and every other mod have added theirs. Fabric's event
 * has no way to run last on most of these releases, and has another name on all of them.
 */
public final class CommandHook
{
    private static Consumer<CommandDispatcher<CommandSourceStack>> listener;
    private static CommandDispatcher<CommandSourceStack> waiting;

    private CommandHook()
    {
    }

    /** The first set of commands may have been built before the mod was started. */
    static synchronized void register(Consumer<CommandDispatcher<CommandSourceStack>> listener)
    {
        CommandHook.listener = listener;
        if (waiting != null)
        {
            listener.accept(waiting);
            waiting = null;
        }
    }

    public static synchronized void built(CommandDispatcher<CommandSourceStack> dispatcher)
    {
        if (listener == null)
        {
            waiting = dispatcher;
        }
        else
        {
            listener.accept(dispatcher);
        }
    }
}
