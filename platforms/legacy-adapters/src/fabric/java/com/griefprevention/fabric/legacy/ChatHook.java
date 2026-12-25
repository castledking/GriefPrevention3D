package com.griefprevention.fabric.legacy;

import java.util.concurrent.Executor;
import java.util.function.BiConsumer;

/**
 * What players say, as they sent it. Fabric's chat event came with 1.19 and handed over something else
 * in 1.19, 1.19.1 and 1.19.3, so releases before the last of those do without it.
 *
 * @param <P> the player, whose type this class leaves to its callers so that one copy serves all of them
 */
public final class ChatHook<P>
{
    private static volatile ChatHook<Object> current;

    private final BiConsumer<P, String> listener;

    private ChatHook(BiConsumer<P, String> listener)
    {
        this.listener = listener;
    }

    @SuppressWarnings("unchecked")
    public static <P> void listen(BiConsumer<P, String> listener)
    {
        current = (ChatHook<Object>) new ChatHook<>(listener);
    }

    /** Called on the thread the message came in on. Commands were chat messages too, before 1.19. */
    public static void said(Executor server, Object player, String message)
    {
        ChatHook<Object> hook = current;
        if (hook != null && !message.isEmpty() && message.charAt(0) != '/')
        {
            server.execute(() -> hook.listener.accept(player, message));
        }
    }
}
