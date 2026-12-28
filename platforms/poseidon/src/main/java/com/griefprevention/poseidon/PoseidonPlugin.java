package com.griefprevention.poseidon;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/** Standalone entry point for existing Beta installations and the dedicated server probes. */
public final class PoseidonPlugin extends JavaPlugin implements Listener
{
    private BetaRuntime runtime;

    @Override
    public void onEnable()
    {
        runtime = new BetaRuntime(this);
        runtime.enable();
    }

    @Override
    public void onDisable()
    {
        if (runtime != null) runtime.close();
        runtime = null;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args)
    {
        return runtime != null && runtime.onCommand(sender, command, label, args);
    }
}
