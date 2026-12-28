import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.Zombie;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;

/** Disposable Classic server fixture. Real potion impacts, plus event-level controls on live entities. */
@SuppressWarnings("deprecation")
public final class ClassicEntities extends JavaPlugin implements Listener
{
    private final List<String> failures = new ArrayList<>();
    private Player owner, guest;
    private Location home, away;
    private World world;
    private ThrownPotion pending;
    private int phase;
    private int impacts;

    public void onEnable() { getServer().getPluginManager().registerEvents(this, this); }

    private void check(boolean pass, String what)
    {
        getServer().getLogger().info("MID ENTITY " + what + " " + pass);
        if (!pass) failures.add(what);
    }

    private void expect(Event event, boolean cancel, String what)
    {
        getServer().getPluginManager().callEvent(event);
        check(((Cancellable) event).isCancelled() == cancel, what);
    }

    private void hit(Entity attacker, Entity target, boolean cancel, String what)
    {
        expect(new EntityDamageByEntityEvent(attacker, target, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 1),
                cancel, what);
    }

    private VehicleDestroyEvent destroy(Boat boat, Player player)
    {
        try
        {
            try
            {
                return VehicleDestroyEvent.class.getConstructor(Vehicle.class, Entity.class).newInstance(boat, player);
            }
            catch (NoSuchMethodException withDrops)
            {
                // CraftBukkit 1.2.3 and 1.2.4 also supplied a mutable list of drops.
                return VehicleDestroyEvent.class.getConstructor(Vehicle.class, Entity.class, List.class)
                        .newInstance(boat, player, new ArrayList<ItemStack>());
            }
        }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private void controls()
    {
        hit(guest, owner, true, "incoming PvP");
        hit(owner, guest, true, "outgoing PvP");
        hit(owner, owner, false, "self damage");
        expect(new EntityCombustByEntityEvent(guest, owner, 5), true, "incoming fire");
        expect(new EntityCombustByEntityEvent(owner, guest, 5), true, "outgoing fire");
        Pig pig = world.spawn(new Location(world, 1024, 64, 1024), Pig.class);
        Zombie monster = world.spawn(new Location(world, 1024, 64, 1025), Zombie.class);
        Boat boat = world.spawn(new Location(world, 1025, 64, 1025), Boat.class);
        try
        {
            hit(guest, pig, true, "guest animal");
            hit(owner, pig, false, "owner animal");
            hit(guest, monster, false, "monster");
            expect(new PlayerInteractEntityEvent(guest, pig), true, "guest animal interaction");
            expect(new PlayerInteractEntityEvent(owner, pig), false, "owner animal interaction");
            expect(new EntityChangeBlockEvent(monster, home.getBlock(), Material.AIR), true, "claimed mob change");
            expect(new EntityChangeBlockEvent(monster, home.clone().add(32, 0, 0).getBlock(), Material.AIR),
                    false, "wilderness mob change");
            expect(new EntityInteractEvent(pig, home.getBlock()), true, "claimed trampling");
            expect(new EntityInteractEvent(pig, home.clone().add(32, 0, 0).getBlock()), false, "wilderness trampling");
            expect(new VehicleEnterEvent(boat, guest), true, "guest vehicle entry");
            expect(new VehicleEnterEvent(boat, owner), false, "owner vehicle entry");
            expect(new VehicleDamageEvent(boat, guest, 1), true, "guest vehicle damage");
            expect(new VehicleDamageEvent(boat, owner, 1), false, "owner vehicle damage");
            expect(destroy(boat, guest), true, "guest vehicle destruction");
            expect(destroy(boat, owner), false, "owner vehicle destruction");
        }
        finally
        {
            boat.remove();
            pig.remove();
            monster.remove();
        }
    }

    // Old Bukkit cannot spawn a potion or change its payload. Use the server's own projectile
    // constructor for both integer-data and ItemStack-era hosts. Vanilla performs the collision.
    private void splash(Player source, int data) throws Exception
    {
        Object level = world.getClass().getMethod("getHandle").invoke(world);
        String nms = level.getClass().getPackage().getName() + ".";
        Class<?> potion = Class.forName(nms + "EntityPotion");
        Class<?> stack = Class.forName(nms + "ItemStack");
        for (Constructor<?> constructor : potion.getConstructors())
        {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length != 5 || types[1] != double.class) continue;
            Object payload = data;
            if (types[4] != int.class)
            {
                try
                {
                    payload = stack.getConstructor(int.class, int.class, int.class).newInstance(373, 1, data);
                }
                catch (NoSuchMethodException namedItems)
                {
                    String craft = world.getClass().getPackage().getName();
                    payload = Class.forName(craft + ".inventory.CraftItemStack")
                            .getMethod("asNMSCopy", ItemStack.class).invoke(null, new ItemStack(373, 1, (short) data));
                }
            }
            Object handle = constructor.newInstance(level, 1029.0, 64.7, 1024.5, payload);
            pending = (ThrownPotion) potion.getMethod("getBukkitEntity").invoke(handle);
            if (source != null) pending.setShooter(source);
            pending.setVelocity(new Vector(0, -.5, 0));
            level.getClass().getMethod("addEntity", Class.forName(nms + "Entity")).invoke(level, handle);
            return;
        }
        throw new AssertionError("No supported potion constructor");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void impact(PotionSplashEvent event)
    {
        if (pending == null || !event.getPotion().equals(pending)) return;
        impacts++;
        check((event.getIntensity(owner) > 0) == (phase == 1 || phase >= 3), "owner intensity " + phase);
        check((event.getIntensity(guest) > 0) == (phase != 1), "guest intensity " + phase);
        pending = null;
    }

    private void next()
    {
        try
        {
            if (phase >= 0)
            {
                check(pending == null && impacts == phase + 1, "impact count " + phase);
                PotionEffectType effect = phase == 3 ? PotionEffectType.SPEED : PotionEffectType.POISON;
                check(owner.hasPotionEffect(effect) == (phase == 1 || phase >= 3), "owner effect " + phase);
                check(guest.hasPotionEffect(effect) == (phase != 1), "guest effect " + phase);
                owner.removePotionEffect(effect);
                guest.removePotionEffect(effect);
            }
            switch (++phase)
            {
                case 0: splash(guest, 16388); break;
                case 1: splash(owner, 16388); break;
                case 2: splash(null, 16388); break;
                case 3: splash(guest, 16386); break;
                case 4:
                    owner.performCommand("claimpvp on");
                    hit(guest, owner, false, "PvP enabled");
                    splash(guest, 16388);
                    break;
                default:
                    owner.teleport(home);
                    guest.teleport(away);
                    getServer().getLogger().info("MID ENTITIES " + (failures.isEmpty() ? "PASS" : "FAIL " + failures));
                    return;
            }
            getServer().getScheduler().scheduleSyncDelayedTask(this, this::next, 10L);
        }
        catch (Exception | AssertionError failure)
        {
            getServer().getLogger().severe("MID ENTITIES FAIL " + failure);
            failure.printStackTrace();
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args)
    {
        if (sender instanceof Player) return false;
        owner = getServer().getPlayerExact("ClaimOwner");
        guest = getServer().getPlayerExact("GuestTester");
        home = owner.getLocation();
        away = guest.getLocation();
        world = owner.getWorld();
        failures.clear();
        phase = -1;
        impacts = 0;
        owner.performCommand("claimpvp off");
        owner.teleport(new Location(world, 1027.5, 64, 1024.5));
        guest.teleport(new Location(world, 1030.5, 64, 1024.5));
        controls();
        next();
        return true;
    }
}
