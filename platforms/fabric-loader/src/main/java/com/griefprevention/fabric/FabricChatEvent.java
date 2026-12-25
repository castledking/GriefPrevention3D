package com.griefprevention.fabric;

import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;

import java.util.function.BiConsumer;

/** What players say in chat. Fabric's event, and the message it carries, changed often before 1.19.3. */
final class FabricChatEvent
{
    private FabricChatEvent()
    {
    }

    static void register(@NotNull BiConsumer<ServerPlayer, String> listener)
    {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            String raw = message.signedContent();
            if (raw == null || raw.isEmpty())
            {
                raw = message.decoratedContent().getString();
            }
            listener.accept(sender, raw == null ? "" : raw);
        });
    }
}
