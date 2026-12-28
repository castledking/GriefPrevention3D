package com.griefprevention.poseidon;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.painting.PaintingBreakByEntityEvent;
import org.bukkit.event.painting.PaintingBreakEvent;
import org.bukkit.event.painting.PaintingPlaceEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.PluginManager;
import org.bukkit.potion.PotionEffect;

import java.lang.reflect.Method;
import java.util.ArrayList;

import static org.bukkit.event.EventPriority.HIGHEST;

/** Classic Bukkit uses two projectile APIs and added general hanging events with item frames. */
@SuppressWarnings("deprecation")
final class ClassicEntityProtection implements Listener
{
    private final ClassicRuntime plugin;
    private final ClassicProtection blocks;
    private final Method shooter;

    ClassicEntityProtection(ClassicRuntime plugin, ClassicProtection blocks)
    {
        this.plugin = plugin;
        this.blocks = blocks;
        try
        {
            // Originally returned LivingEntity. ProjectileSource arrived in 1.7.
            shooter = Projectile.class.getMethod("getShooter");
        }
        catch (NoSuchMethodException failure)
        {
            throw new IllegalStateException("Missing Bukkit projectile source", failure);
        }
    }

    void register()
    {
        PluginManager manager = plugin.host.getServer().getPluginManager();
        manager.registerEvents(this, plugin.host);
        try
        {
            Class.forName("org.bukkit.event.hanging.HangingBreakEvent", false, getClass().getClassLoader());
            manager.registerEvents(new Hangings(), plugin.host);
        }
        catch (ClassNotFoundException beforeItemFrames)
        {
            manager.registerEvents(new Paintings(), plugin.host);
        }
    }

    private Entity source(Entity direct)
    {
        if (!(direct instanceof Projectile)) return direct;
        try
        {
            Object origin = shooter.invoke(direct);
            return origin instanceof Entity ? (Entity) origin : null;
        }
        catch (ReflectiveOperationException unknown) { return null; }
    }

    private Player player(Entity direct)
    {
        Entity origin = source(direct);
        return origin instanceof Player ? (Player) origin : null;
    }

    private boolean pvp(Location at)
    {
        return plugin.claims.canPvp(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    private boolean mayHit(Entity origin, Entity victim)
    {
        if (origin == victim || victim instanceof Monster) return true;
        if (victim instanceof Player)
        {
            // Keep mob combat working. Dispensers have no player source.
            if (origin == null) return pvp(victim.getLocation());
            return !(origin instanceof Player) || (pvp(origin.getLocation()) && pvp(victim.getLocation()));
        }
        return blocks.build(origin instanceof Player ? (Player) origin : null, victim.getLocation().getBlock());
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event)
    {
        if (event instanceof EntityDamageByEntityEvent)
        {
            Entity attacker = ((EntityDamageByEntityEvent) event).getDamager();
            if (!mayHit(source(attacker), event.getEntity())) event.setCancelled(true);
        }
        else if (!(event.getEntity() instanceof Player) && event.getCause().name().endsWith("_EXPLOSION")
                && !mayHit(null, event.getEntity())) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void combust(EntityCombustByEntityEvent event)
    {
        if (!mayHit(source(event.getCombuster()), event.getEntity())) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void splash(PotionSplashEvent event)
    {
        Entity origin = source(event.getPotion());
        // setIntensity(..., 0) can remove the victim from the event's live collection.
        for (LivingEntity target : new ArrayList<>(event.getAffectedEntities()))
        {
            for (PotionEffect effect : event.getPotion().getEffects())
            {
                if (helpful(effect, target)) continue;
                if (!mayHit(origin, target)) event.setIntensity(target, 0);
                break;
            }
        }
    }

    private static boolean helpful(PotionEffect effect, LivingEntity target)
    {
        // Numeric effect IDs are stable here. Later Bukkit constants do not exist on 1.1.
        switch (effect.getType().getId())
        {
            case 1: case 3: case 5: case 6: case 10: case 11: case 12: case 13:
            case 14: case 16: case 21: case 22: case 23:
                return true;
            case 8: return target instanceof Player; // Jump boost can free fenced animals.
            default: return false;
        }
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void change(EntityChangeBlockEvent event)
    {
        if (!blocks.build(player(event.getEntity()), event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void interact(EntityInteractEvent event)
    {
        if (!blocks.build(player(event.getEntity()), event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void zap(PigZapEvent event)
    {
        if (!blocks.build(null, event.getEntity().getLocation().getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void use(PlayerInteractEntityEvent event)
    {
        Entity target = event.getRightClicked();
        Block block = target.getLocation().getBlock();
        if (!(target instanceof Player) && !(target instanceof InventoryHolder ? blocks.use(event.getPlayer(), block)
                : blocks.build(event.getPlayer(), block))) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void enter(VehicleEnterEvent event)
    {
        if (!blocks.use(player(event.getEntered()), event.getVehicle().getLocation().getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void damage(VehicleDamageEvent event)
    {
        if (!blocks.build(player(event.getAttacker()), event.getVehicle().getLocation().getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void destroy(VehicleDestroyEvent event)
    {
        if (!blocks.build(player(event.getAttacker()), event.getVehicle().getLocation().getBlock())) event.setCancelled(true);
    }

    private final class Hangings implements Listener
    {
        @EventHandler(priority = HIGHEST, ignoreCancelled = true)
        public void place(HangingPlaceEvent event)
        {
            if (!blocks.build(event.getPlayer(), event.getBlock())
                    || !blocks.build(event.getPlayer(), event.getEntity().getLocation().getBlock())) event.setCancelled(true);
        }

        @EventHandler(priority = HIGHEST, ignoreCancelled = true)
        public void destroy(HangingBreakEvent event)
        {
            Player actor = event instanceof HangingBreakByEntityEvent
                    ? player(((HangingBreakByEntityEvent) event).getRemover()) : null;
            if (!blocks.build(actor, event.getEntity().getLocation().getBlock())) event.setCancelled(true);
        }
    }

    private final class Paintings implements Listener
    {
        @EventHandler(priority = HIGHEST, ignoreCancelled = true)
        public void place(PaintingPlaceEvent event)
        {
            if (!blocks.build(event.getPlayer(), event.getBlock())
                    || !blocks.build(event.getPlayer(), event.getPainting().getLocation().getBlock())) event.setCancelled(true);
        }

        @EventHandler(priority = HIGHEST, ignoreCancelled = true)
        public void destroy(PaintingBreakEvent event)
        {
            Player actor = event instanceof PaintingBreakByEntityEvent
                    ? player(((PaintingBreakByEntityEvent) event).getRemover()) : null;
            if (!blocks.build(actor, event.getPainting().getLocation().getBlock())) event.setCancelled(true);
        }
    }
}
