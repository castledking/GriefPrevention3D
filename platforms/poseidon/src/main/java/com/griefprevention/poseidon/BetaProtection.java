package com.griefprevention.poseidon;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.messages.MessageKey;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.StorageMinecart;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.PigZapEvent;
import org.bukkit.event.painting.PaintingBreakByEntityEvent;
import org.bukkit.event.painting.PaintingBreakEvent;
import org.bukkit.event.painting.PaintingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerEggThrowEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.material.Dispenser;

import java.util.UUID;
import java.util.function.Predicate;

/** The Event.Type API predates annotations and is also available on Poseidon and UberBukkit. */
final class BetaProtection implements Listener
{
    private static final BlockFace[] HORIZONTAL = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST};
    private final PoseidonPlugin plugin;
    private final LegacyClaims claims;
    private final BetaWindows windows;
    private Egg hatchingEgg;

    BetaProtection(PoseidonPlugin plugin, LegacyClaims claims, BetaWindows windows)
    {
        this.plugin = plugin;
        this.claims = claims;
        this.windows = windows;
    }

    void register()
    {
        protect(Event.Type.BLOCK_PLACE, BlockPlaceEvent.class, e -> edit(e.getPlayer(), e.getBlock()));
        protect(Event.Type.BLOCK_BREAK, BlockBreakEvent.class, e -> edit(e.getPlayer(), e.getBlock()));
        protect(Event.Type.BLOCK_DAMAGE, BlockDamageEvent.class, e -> build(e.getPlayer(), e.getBlock()));
        protect(Event.Type.SIGN_CHANGE, SignChangeEvent.class, e -> build(e.getPlayer(), e.getBlock()));
        protect(Event.Type.PLAYER_INTERACT, PlayerInteractEvent.class, this::interact);
        protect(Event.Type.PLAYER_DROP_ITEM, PlayerDropItemEvent.class, this::drop);
        protect(Event.Type.PLAYER_BUCKET_FILL, PlayerBucketFillEvent.class, e -> build(e.getPlayer(), e.getBlockClicked()));
        protect(Event.Type.PLAYER_BUCKET_EMPTY, PlayerBucketEmptyEvent.class,
                e -> build(e.getPlayer(), e.getBlockClicked().getRelative(e.getBlockFace())));
        protect(Event.Type.BLOCK_FROMTO, BlockFromToEvent.class, this::flow);
        protect(Event.Type.BLOCK_DISPENSE, BlockDispenseEvent.class, e -> {
            // Velocity is randomized and is ignored entirely for projectiles in Beta.
            Block source = e.getBlock();
            Block target = source.getRelative(new Dispenser(23, BetaBlocks.data(source)).getFacing());
            return claims.canCross(world(source), source.getX(), source.getY(), source.getZ(),
                    target.getX(), target.getY(), target.getZ());
        });
        plugin.getServer().getPluginManager().registerEvent(Event.Type.PLAYER_EGG_THROW, this,
                (listener, raw) -> hatch((PlayerEggThrowEvent) raw), Event.Priority.Highest, plugin);
        protect(Event.Type.CREATURE_SPAWN, CreatureSpawnEvent.class, this::spawn);
        protect(Event.Type.BLOCK_PISTON_EXTEND, BlockPistonExtendEvent.class, e -> piston(e, e.getLength() + 1));
        protect(Event.Type.BLOCK_PISTON_RETRACT, BlockPistonRetractEvent.class, e -> piston(e, e.isSticky() ? 2 : 1));
        protect(Event.Type.BLOCK_IGNITE, BlockIgniteEvent.class, e -> build(e.getPlayer(), e.getBlock()));
        protect(Event.Type.BLOCK_BURN, BlockBurnEvent.class, e -> !claimed(e.getBlock()));
        protect(Event.Type.BLOCK_SPREAD, BlockSpreadEvent.class,
                e -> e.getNewState().getTypeId() != 51 || !claimed(e.getBlock()));
        // Beta ignites blocks *before* EntityExplodeEvent. Remove only the incendiary flag at prime time.
        protect(Event.Type.EXPLOSION_PRIME, ExplosionPrimeEvent.class, e -> {
            if (e.getFire() && nearClaim(e.getEntity().getLocation(), e.getRadius(), 0)) e.setFire(false);
            return true;
        });
        // Some early CraftBukkit builds ignore edits to blockList(). Cancel the whole blast.
        protect(Event.Type.ENTITY_EXPLODE, EntityExplodeEvent.class,
                e -> e.blockList().stream().allMatch(b -> claims.canExplode(world(b), b.getX(), b.getY(), b.getZ())));
        protect(Event.Type.ENTITY_INTERACT, EntityInteractEvent.class, e -> !claimed(e.getBlock()));
        protect(Event.Type.ENTITY_DAMAGE, EntityDamageEvent.class, this::damage);
        // Beta replaces a struck pig directly, without firing an entity damage event.
        protect(Event.Type.PIG_ZAP, PigZapEvent.class, e -> build(null, e.getEntity().getLocation()));
        protect(Event.Type.PLAYER_INTERACT_ENTITY, PlayerInteractEntityEvent.class, e -> {
            UUID id = plugin.actor(e.getPlayer());
            Entity entity = e.getRightClicked();
            Location at = entity.getLocation();
            if (!use(id, at)) return false;
            // Even a wilderness cart can teleport into a claim without a movement event.
            if (!(entity instanceof StorageMinecart)) return true;
            windows.openCart(e.getPlayer(), id, (StorageMinecart) entity);
            return false;
        });
        protect(Event.Type.VEHICLE_ENTER, VehicleEnterEvent.class,
                e -> use(actor(e.getEntered()), e.getVehicle().getLocation()));
        protect(Event.Type.VEHICLE_DAMAGE, VehicleDamageEvent.class,
                e -> build(actor(e.getAttacker()), e.getVehicle().getLocation()));
        protect(Event.Type.VEHICLE_DESTROY, VehicleDestroyEvent.class,
                e -> build(actor(e.getAttacker()), e.getVehicle().getLocation()));
        protect(Event.Type.PAINTING_PLACE, PaintingPlaceEvent.class, e -> build(e.getPlayer(), e.getBlock())
                && build(plugin.actor(e.getPlayer()), e.getPainting().getLocation()));
        protect(Event.Type.PAINTING_BREAK, PaintingBreakEvent.class, e -> build(e instanceof PaintingBreakByEntityEvent
                ? actor(((PaintingBreakByEntityEvent) e).getRemover()) : null, e.getPainting().getLocation()));
    }

    private <T extends Event & Cancellable> void protect(Event.Type type, Class<T> eventClass, Predicate<T> allow)
    {
        plugin.getServer().getPluginManager().registerEvent(type, this, (listener, raw) -> {
            T event = eventClass.cast(raw);
            // Bukkit can mark an air click cancelled solely because no block was hit.
            if (event.isCancelled() && !(event instanceof PlayerInteractEvent
                    && ((PlayerInteractEvent) event).getAction() == Action.RIGHT_CLICK_AIR
                    && ((PlayerInteractEvent) event).useItemInHand() != Event.Result.DENY)) return;
            try
            {
                if (!allow.test(event)) event.setCancelled(true);
            }
            catch (RuntimeException | LinkageError failure)
            {
                event.setCancelled(true);
                throw failure;
            }
        }, Event.Priority.Highest, plugin);
    }

    private static String world(Block block)
    {
        return block.getWorld().getName();
    }

    private boolean claimed(Block b)
    {
        return claims.claimed(world(b), b.getX(), b.getY(), b.getZ());
    }

    private boolean build(Player player, Block b)
    {
        if (claims.canBuild(plugin.actor(player), world(b), b.getX(), b.getY(), b.getZ())) return true;
        if (player != null) plugin.denied(player, b.getLocation(), MessageKey.NO_BUILD_PERMISSION);
        return false;
    }

    private boolean build(UUID actor, Location at)
    {
        return claims.canBuild(actor, at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    private boolean use(UUID actor, Location at)
    {
        return claims.canUse(actor, at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    private boolean access(Player player, Block b)
    {
        if (claims.canAccess(plugin.actor(player), world(b), b.getX(), b.getY(), b.getZ())) return true;
        plugin.denied(player, b.getLocation(), MessageKey.NO_ACCESS_PERMISSION);
        return false;
    }

    private boolean container(Player player, Block block)
    {
        if (use(plugin.actor(player), block.getLocation())) return true;
        plugin.denied(player, block.getLocation(), MessageKey.NO_CONTAINERS_PERMISSION);
        return false;
    }

    private boolean ordinaryAccess(UUID id, Block block)
    {
        return claims.canUseWithoutStaff(id, world(block), block.getX(), block.getY(), block.getZ());
    }

    private boolean inventory(PlayerInteractEvent event, Player player, Block block, int type)
    {
        // Also check the protected half when clicking the wilderness side of a double chest.
        boolean chest = type == 54;
        UUID id = plugin.actor(player);
        if (ordinaryAccess(id, block) && (!chest || checkChest(block, other -> ordinaryAccess(id, other)))) return true;
        if (!container(player, block) || (chest && !checkChest(block, other -> container(player, other)))) return false;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return true;
        windows.openBlock(player, id, block, type);
        return false;
    }

    private boolean edit(Player player, Block b)
    {
        if (!build(player, b)) return false;
        // Beta fires a single place event even when a door or bed writes a second block.
        int type = BetaBlocks.type(b);
        if (type == 54) return checkChest(b, other -> build(player, other));
        Block other = partner(b, type);
        return other == null || build(player, other);
    }

    private static Block partner(Block b, int id)
    {
        if (id != 26 && id != 64 && id != 71) return null;
        int data = BetaBlocks.data(b);
        int offset = (data & 8) == 0 ? 1 : -1;
        if (id != 26) return b.getRelative(0, offset, 0);
        switch (data & 3)
        {
            case 0: return b.getRelative(0, 0, offset);
            case 1: return b.getRelative(-offset, 0, 0);
            case 2: return b.getRelative(0, 0, -offset);
            default: return b.getRelative(offset, 0, 0);
        }
    }

    private static boolean checkChest(Block chest, Predicate<Block> allowed)
    {
        for (BlockFace side : HORIZONTAL)
        {
            Block neighbor = chest.getRelative(side);
            if (BetaBlocks.type(neighbor) == 54 && !allowed.test(neighbor)) return false;
        }
        return true;
    }

    private boolean drop(PlayerDropItemEvent event)
    {
        Player player = event.getPlayer();
        if (!plugin.scrollClick(player, false)) return true;
        // Q removes one item from the hand before this event. A cursor drop can contain an
        // entire stack. Original CraftBukkit returns only one item when such a drop is vetoed.
        org.bukkit.inventory.ItemStack dropped = event.getItemDrop().getItemStack();
        if (dropped.getAmount() != 1) return true;
        org.bukkit.inventory.ItemStack hand = player.getItemInHand();
        // Only cancel if the host can put the item back. A full inventory may have no room
        // for an unrelated item dropped from the cursor.
        if (hand == null || hand.getTypeId() == 0) return false;
        return hand.getTypeId() != dropped.getTypeId() || hand.getDurability() != dropped.getDurability()
                || hand.getAmount() >= hand.getMaxStackSize();
    }

    private boolean interact(PlayerInteractEvent event)
    {
        Block b = event.getClickedBlock();
        Player player = event.getPlayer();
        if ((event.getAction() == Action.LEFT_CLICK_BLOCK || event.getAction() == Action.LEFT_CLICK_AIR)
                && plugin.scrollClick(player, false)) return false;
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK || event.getAction() == Action.RIGHT_CLICK_AIR)
        {
            if (plugin.scrollClick(player, true)) return false;
            org.bukkit.inventory.ItemStack hand = player.getItemInHand();
            if (hand != null && plugin.useTool(player, b == null ? null : b.getLocation(), hand.getTypeId()))
                return false;
        }
        if (b == null) return true;
        if (event.getAction() == Action.LEFT_CLICK_BLOCK)
        {
            // Beta opens doors and punches out fire before it calls BlockBreakEvent.
            Block adjacent = b.getRelative(event.getBlockFace());
            if (BetaBlocks.type(adjacent) == 51 && !build(player, adjacent)) return false;
        }
        int type = BetaBlocks.type(b);
        switch (type)
        {
            case 54: case 23: case 61: case 62: // chest, dispenser, furnaces
                return inventory(event, player, b, type);
            case 84: case 92: // jukebox, cake
                return container(player, b);
            case 26:
                // Nether beds explode without a prime event. The center can be two blocks
                // beyond the clicked half, and the blast has strength five.
                if (event.getAction() == Action.RIGHT_CLICK_BLOCK && b.getWorld().getEnvironment() != World.Environment.NORMAL
                        && nearClaim(b.getLocation(), 5, 2)) return false;
                return access(player, b) && access(player, partner(b, type));
            case 64: case 71: // doors
                return access(player, b) && access(player, partner(b, type));
            case 69: case 70: case 72: case 77: case 96: // lever, plates, button, trapdoor
                return access(player, b);
            default:
                // Includes trampling soil, tuning note blocks and changing repeater delay.
                return build(player, b);
        }
    }

    private boolean nearClaim(Location at, float strength, int offset)
    {
        // In air each ray spends 0.75 energy per block and starts at up to 1.3 times
        // the blast strength. Bound the query even for a plugin-supplied explosion.
        if (!Float.isFinite(strength) || strength < 0 || strength > 64) return true;
        int r = (int) Math.ceil(2 * strength) + offset;
        int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
        return claims.intersects(at.getWorld().getName(), ClaimBounds.rectangle(
                x - r, y - r, z - r, x + r, y + r, z + r));
    }

    private boolean flow(BlockFromToEvent event)
    {
        Block from = event.getBlock();
        Block to = event.getToBlock();
        return claims.canFlow(world(from), from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ());
    }

    // PlayerEggThrowEvent is skipped for dispenser eggs. The host synchronously spawns each
    // chick at the egg position, then kills the egg. Retain only that live egg for this tick.
    private void hatch(PlayerEggThrowEvent event)
    {
        if (!event.isHatching()) return;
        Egg egg = event.getEgg();
        event.setHatching(false);
        if (!build(plugin.actor(event.getPlayer()), egg.getLocation())) return;
        hatchingEgg = egg;
        plugin.getServer().getScheduler().scheduleSyncDelayedTask(plugin, () -> {
            if (hatchingEgg == egg) hatchingEgg = null;
        }, 1);
        event.setHatching(true);
    }

    private boolean spawn(CreatureSpawnEvent event)
    {
        if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.EGG) return true;
        Location at = event.getLocation();
        Egg egg = hatchingEgg;
        UUID shooter = egg != null && !egg.isDead() && egg.getWorld() == at.getWorld()
                && egg.getLocation().distanceSquared(at) == 0 ? actor(egg) : null;
        return build(shooter, at);
    }

    private boolean piston(BlockPistonEvent event, int distance)
    {
        Block b = event.getBlock();
        BlockFace face = event.getDirection();
        if (face == BlockFace.SELF) return false;
        for (int i = 1; i <= distance; i++)
        {
            int y = b.getY() + i * face.getModY();
            // CraftWorld masks y with 0x7f, so never look up a block beyond the build range.
            if (y < 0 || y > 127) break;
            if (!claims.canCross(world(b), b.getX(), b.getY(), b.getZ(),
                    b.getX() + i * face.getModX(), y, b.getZ() + i * face.getModZ())) return false;
        }
        return true;
    }

    private UUID actor(Entity entity)
    {
        if (entity instanceof Projectile) entity = ((Projectile) entity).getShooter();
        return entity instanceof Player ? plugin.actor((Player) entity) : null;
    }

    private boolean damage(EntityDamageEvent event)
    {
        Entity victim = event.getEntity();
        Entity attacker = event instanceof EntityDamageByEntityEvent
                ? ((EntityDamageByEntityEvent) event).getDamager() : null;
        if (victim instanceof Player)
        {
            if (attacker instanceof Projectile)
            {
                attacker = ((Projectile) attacker).getShooter();
                // Dispenser arrows have no shooter. A dispenser can be well beyond the boundary.
                if (attacker == null) return pvp(victim.getLocation());
            }
            return !(attacker instanceof Player) || (pvp(attacker.getLocation()) && pvp(victim.getLocation()));
        }
        if (victim instanceof Monster) return true;
        if (attacker == null && !event.getCause().name().endsWith("_EXPLOSION")) return true;
        return build(actor(attacker), victim.getLocation());
    }

    private boolean pvp(Location at)
    {
        return claims.canPvp(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }
}
