package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.server.command.handler.CommandRegistry;
import net.minecraft.server.command.source.CommandSource;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

@Mixin(CommandRegistry.class)
abstract class CommandSuggestionsMixin
{
    // The server handles plain chat separately and adds the leading slash to command labels itself.
    @Inject(method = "getSuggestions(Lnet/minecraft/server/command/source/CommandSource;Ljava/lang/String;)Ljava/util/List;",
            at = @At("RETURN"), cancellable = true)
    private void gp3d$suggestions(CommandSource source, String input, CallbackInfoReturnable<List<String>> ci)
    {
        if (!(source instanceof ServerPlayerEntity)) return;
        List<String> extra = HistoricalServer.suggestions((ServerPlayerEntity) source, input);
        if (extra.isEmpty()) return;
        List<String> vanilla = ci.getReturnValue();
        List<String> result = vanilla == null ? new ArrayList<>() : new ArrayList<>(vanilla);
        for (String entry : extra)
            if (!result.contains(entry)) result.add(entry);
        ci.setReturnValue(result);
    }
}
