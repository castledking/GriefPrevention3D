package com.griefprevention.forge.runtime;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/** Companion to the Bukkit plugin. No second datastore or plugin classes in the FML class loader. */
@Mod(modid = "gp3dcrucible", name = "GP3D Crucible bridge", version = Version.MOD,
        acceptedMinecraftVersions = "[1.7.10]", acceptableRemoteVersions = "*")
public final class CrucibleBridge
{
    private Method world, lookup;
    private Plugin plugin;
    private Object dataStore;

    @Mod.EventHandler public void start(FMLServerStartingEvent event) throws ReflectiveOperationException
    {
        world = World.class.getMethod("getWorld");
        plugin = Bukkit.getPluginManager().getPlugin("GriefPrevention3D");
        if (plugin == null || !plugin.isEnabled())
            throw new IllegalStateException("Enable the GriefPrevention3D Bukkit plugin before the Crucible bridge.");
        dataStore = plugin.getClass().getField("dataStore").get(plugin);
        Class<?> claim = plugin.getClass().getClassLoader().loadClass("me.ryanhamshire.GriefPrevention.Claim");
        lookup = dataStore.getClass().getMethod("getClaimAt", Location.class, boolean.class, claim);
        MachineHooks.policy = this::allows;
    }

    @Mod.EventHandler public void stop(FMLServerStoppedEvent event)
    {
        MachineHooks.policy = null;
        plugin = null;
        dataStore = null;
    }

    private Object claim(World level, int x, int y, int z) throws ReflectiveOperationException
    {
        org.bukkit.World api = (org.bukkit.World) world.invoke(level);
        if (api == null) throw new IllegalStateException("Missing Bukkit world");
        return lookup.invoke(dataStore, new Location(api, x, y, z), false, null);
    }

    private boolean allows(TileEntity tile, World level, int x, int y, int z)
    {
        if (!plugin.isEnabled()) return false;
        try
        {
            Object target = claim(level, x, y, z);
            if (tile.func_145831_w() != level) return target == null;
            return target == claim(level, tile.field_145851_c, tile.field_145848_d, tile.field_145849_e);
        }
        catch (ReflectiveOperationException error)
        {
            throw new IllegalStateException("GP3D Bukkit claim lookup failed", error);
        }
    }
}
