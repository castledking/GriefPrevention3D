package com.griefprevention.forge.runtime;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.world.World;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/** Companion to the Bukkit plugin. No second datastore or plugin classes in the FML class loader. */
@Mod(modid = "gp3dcrucible", name = "GP3D Crucible bridge", version = Version.MOD,
        acceptedMinecraftVersions = "[1.7.10]", acceptableRemoteVersions = "*")
public final class CrucibleBridge extends BlockGuards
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
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Mod.EventHandler public void stop(FMLServerStoppedEvent event)
    {
        MinecraftForge.EVENT_BUS.unregister(this);
        MachineHooks.policy = null;
        plugin = null;
        dataStore = null;
    }

    // A hybrid can report the real owner's UUID to Bukkit for a Forge FakePlayer. Only
    // connected human players may rely on that permission path. Never un-cancel Bukkit denials.
    private static boolean synthetic(EntityPlayer player)
    {
        return player instanceof FakePlayer || !(player instanceof EntityPlayerMP)
                || ((EntityPlayerMP) player).field_71135_a == null;
    }

    private boolean protectedAt(World level, int x, int y, int z)
    {
        return !plugin.isEnabled() || claim(level, x, y, z) != null;
    }

    @Override protected boolean build(EntityPlayer player, World level, int x, int y, int z)
    {
        return !synthetic(player) || !protectedAt(level, x, y, z);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent e)
    {
        if (e.action == PlayerInteractEvent.Action.RIGHT_CLICK_AIR || !synthetic(e.entityPlayer)) return;
        if (protectedAt(e.world, e.x, e.y, e.z)) e.setCanceled(true);
        ForgeDirection face = ForgeDirection.getOrientation(e.face);
        if (protectedAt(e.world, e.x + face.offsetX, e.y + face.offsetY, e.z + face.offsetZ))
            e.useItem = Event.Result.DENY;
    }

    private Object claim(World level, int x, int y, int z)
    {
        try
        {
            org.bukkit.World api = (org.bukkit.World) world.invoke(level);
            if (api == null) throw new IllegalStateException("Missing Bukkit world");
            return lookup.invoke(dataStore, new Location(api, x, y, z), false, null);
        }
        catch (ReflectiveOperationException error)
        {
            throw new IllegalStateException("GP3D Bukkit claim lookup failed", error);
        }
    }

    private boolean allows(TileEntity tile, World level, int x, int y, int z)
    {
        if (!plugin.isEnabled()) return false;
        Object target = claim(level, x, y, z);
        if (tile.func_145831_w() != level) return target == null;
        return target == claim(level, tile.field_145851_c, tile.field_145848_d, tile.field_145849_e);
    }
}
