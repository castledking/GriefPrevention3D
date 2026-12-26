package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.QuiltPlatform;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Commands.class)
abstract class QuiltCommandsMixin
{
    @Inject(method = "registerVanillaCommands", at = @At("RETURN"))
    private static void gp3d$commands(CommandDispatcher<CommandSourceStack> dispatcher, Commands.CommandSelection selection,
                                      CommandBuildContext context, CallbackInfo ci)
    {
        QuiltPlatform.current().commands.fire(listener -> listener.accept(dispatcher));
    }
}
