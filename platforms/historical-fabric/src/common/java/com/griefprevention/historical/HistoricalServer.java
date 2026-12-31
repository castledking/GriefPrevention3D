package com.griefprevention.historical;

import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyCommands;
import com.griefprevention.legacy.LegacyDataFolder;
import com.griefprevention.legacy.LegacyKit;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacySurface;
import com.griefprevention.legacy.LegacyScroll;
import com.griefprevention.legacy.LegacyToolSettings;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;
import net.minecraft.block.DispenserBlock;
import net.minecraft.block.FireBlock;
import net.minecraft.block.FlowingLiquidBlock;
import net.minecraft.block.LiquidSourceBlock;
import net.minecraft.block.PistonBaseBlock;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.DispenserBlockEntity;
import net.minecraft.block.entity.FurnaceBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.global.LightningBoltEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.EggEntity;
import net.minecraft.entity.projectile.FireballEntity;
import net.minecraft.entity.projectile.SnowballEntity;
import net.minecraft.inventory.DoubleInventory;
import net.minecraft.inventory.slot.InventorySlot;
import net.minecraft.item.BedItem;
import net.minecraft.item.BucketItem;
import net.minecraft.item.DoorItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.ServerPlayerInteractionManager;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.network.handler.ServerPlayNetworkHandler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.explosion.Explosion;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Dedicated servers only. The server thread owns all sessions and all claim mutations. */
public final class HistoricalServer
{
    private static LegacyClaims claims;
    private static LegacyMessages messages;
    private static boolean authenticated;
    private static Item investigation, modification;
    private static final Map<PlayerEntity, UUID> connected = new IdentityHashMap<>();
    private static final Map<UUID, BlockPoint> lastActive = new HashMap<>();
    private static final Map<UUID, Long> lastDenial = new HashMap<>();
    private static final Map<UUID, Preview> previews = new HashMap<>();
    private static final Map<UUID, HistoricalTools> tools = new HashMap<>();
    private static final Map<UUID, HistoricalScroll> scrolls = new HashMap<>();
    private static final Map<UUID, Integer> scrollClicks = new HashMap<>();
    private static int ticks;

    private HistoricalServer() {}

    public static void start(MinecraftServer server) throws IOException
    {
        // Resolve every target before admitting players. Otherwise a wrong mapping variant
        // can appear to work until the first packet, fire tick, or explosion loads its mixin.
        Class<?>[] targets = {PlayerManager.class, ServerPlayerInteractionManager.class,
                ServerPlayerEntity.class, ServerPlayNetworkHandler.class, PistonBaseBlock.class,
                FireBlock.class, FlowingLiquidBlock.class, Explosion.class, BucketItem.class, DispenserBlock.class,
                LiquidSourceBlock.class, ArrowEntity.class, EggEntity.class, SnowballEntity.class, FireballEntity.class,
                LightningBoltEntity.class, World.class, WorldChunk.class, ChestBlockEntity.class,
                DispenserBlockEntity.class, FurnaceBlockEntity.class, DoubleInventory.class, InventorySlot.class};
        authenticated = Game.authenticated(server);
        Path folder = LegacyDataFolder.resolve(Paths.get(""), Paths.get("config", "GriefPrevention3D"), authenticated);
        LegacyToolSettings.seed(folder);
        messages = LegacyMessages.load(folder);
        claims = new LegacyClaims(folder, 0, Game.MAX_Y, messages);
        claims.commands.enableShovelModes();
        investigation = toolItem(claims.tools.investigationTool);
        modification = toolItem(claims.tools.modificationTool);
        if (investigation == modification) throw new IOException("Claim tools must be different items");
        System.out.println("[GP3D] Historical server ready (" + (targets.length + Game.TARGETS.length) + " targets, max Y " + Game.MAX_Y + ")");
    }

    private static Item toolItem(String name) throws IOException
    {
        Item item = Game.kitItem(name, LegacyKit.itemId(name));
        if (item == null) throw new IOException("Unknown claim tool: " + name);
        return item;
    }

    public static String world(World world)
    {
        return LegacyClaims.dimensionKey(world.dimension.id);
    }

    public static void join(ServerPlayerEntity player)
    {
        if (player == null || player.getClass() != ServerPlayerEntity.class || player.networkHandler == null) return;
        UUID id;
        try
        {
            id = authenticated ? Game.profile(player) : LegacyClaims.nameId(Game.name(player));
        }
        catch (IllegalArgumentException invalidName)
        {
            player.networkHandler.disconnect("GP3D requires a valid player name");
            return;
        }
        if (id == null || (authenticated && (id.version() != 4 || id.variant() != 2)))
        {
            player.networkHandler.disconnect("GP3D requires a verified player profile");
            return;
        }
        // A respawn replaces the player object without opening a new connection.
        if (connected.values().removeIf(id::equals))
        {
            tools.remove(id);
            previews.remove(id);
            scrolls.remove(id);
            scrollClicks.remove(id);
        }
        connected.put(player, id);
        ServerPlayNetworkHandler connection = player.networkHandler;
        BooleanSupplier live = () -> connection == player.networkHandler && id.equals(connected.get(player));
        BooleanSupplier operator = () -> live.getAsBoolean() && Game.admin(player);
        claims.join(id, Game.name(player), operator, operator, () -> live.getAsBoolean() && Game.canClaim3D(player));
    }

    public static void quit(ServerPlayerEntity player)
    {
        UUID id = connected.remove(player);
        if (id == null) return;
        lastActive.remove(id);
        lastDenial.remove(id);
        previews.remove(id);
        tools.remove(id);
        scrolls.remove(id);
        scrollClicks.remove(id);
        claims.quit(id);
    }

    public static void tick(PlayerManager manager)
    {
        recheckStaffAccess();
        ++ticks;
        for (Object entry : manager.players)
        {
            ServerPlayerEntity player = (ServerPlayerEntity) entry;
            UUID id = connected.get(player);
            if (id == null) continue;
            HistoricalScroll active = scrolls.get(id);
            if (active != null)
            {
                if (!active.valid(player, id, claims, modification)) cancelScroll(player);
            }
            else
            {
                HistoricalTools held = equipped(player, id);
                if (held != null) held.tick(claims, messages, id);
            }
            if (ticks % 20 != 0) continue;
            if (ticks % 1200 == 0)
            {
                BlockPoint here = new BlockPoint(floor(player.x), floor(player.y), floor(player.z));
                if (!here.equals(lastActive.put(id, here))) claims.accrue(id);
            }
            Preview preview = previews.get(id);
            if (preview != null && (ticks - preview.start >= claims.tools.visualizationTicks || preview.world != player.world))
            {
                previews.remove(id).restore(player);
            }
        }
    }

    public static void recheckStaffAccess()
    {
        if (claims != null && claims.recheckIgnoring()) recheckWindows();
    }

    private static void recheckWindows()
    {
        connected.forEach((viewer, actor) -> OpenWindows.recheck(claims, (ServerPlayerEntity) viewer, actor));
    }

    public static void checkMovingWindow(ServerPlayerEntity player)
    {
        if (OpenWindows.moving(player)) recheckWindow(player);
    }

    public static boolean recheckWindow(ServerPlayerEntity player)
    {
        return OpenWindows.recheck(claims, player, connected.get(player));
    }

    public static List<String> suggestions(ServerPlayerEntity player, String input)
    {
        if (!connected.containsKey(player)) return Collections.emptyList();
        String[] parts = input.split("\\s+", -1);
        return LegacyScroll.suggest(parts, claims.suggestions(connected.get(player), parts[0],
                Arrays.copyOfRange(parts, 1, parts.length), Game.admin(player)));
    }

    public static boolean command(ServerPlayerEntity player, String message)
    {
        if (!message.startsWith("/")) return false;
        String[] parts = message.trim().split("\\s+");
        int length = LegacyScroll.commandLength(parts);
        if (length > 0)
        {
            UUID id = connected.get(player);
            if (id == null) return true;
            if (length == parts.length)
            {
                HistoricalScroll active = HistoricalScroll.start(player, id, modification, claims, messages);
                if (active != null)
                {
                    tools.remove(id);
                    scrolls.put(id, active);
                }
            }
            else if (length + 1 == parts.length && "cancel".equalsIgnoreCase(parts[length]))
            {
                if (!cancelScroll(player)) Game.message(player, "§e" + messages.text(MessageKey.SCROLL_RESIZE_CANCELLED));
            }
            else Game.message(player, "§e/sr [cancel]");
            return true;
        }
        String[] args = claims.commands.resolve(parts[0].substring(1), Arrays.copyOfRange(parts, 1, parts.length),
                player.yaw, player.pitch);
        if (args == null) return false;
        execute(player, floor(player.x), floor(player.y), floor(player.z), args);
        return true;
    }

    private static final LegacyKit<ItemStack> KIT = new LegacyKit<ItemStack>()
    {
        @Override protected ItemStack resolve(String name)
        {
            Item item = Game.kitItem(name, itemId(name));
            return item == null ? null : new ItemStack(item);
        }

        @Override protected int count(ItemStack stack) { return stack.size; }
        @Override protected int limit(ItemStack stack) { return stack.getMaxSize(); }

        @Override protected boolean matches(ItemStack current, ItemStack item)
        {
            return current.getItem() == item.getItem() && current.getDamage() == 0 && Game.plain(current);
        }

        @Override protected ItemStack copy(ItemStack item, int count)
        {
            ItemStack result = item.copy();
            result.size = count;
            return result;
        }
    };

    private static void execute(ServerPlayerEntity player, int x, int y, int z, String[] args)
    {
        UUID id = connected.get(player);
        if (id == null) return;
        if (args.length > 0 && "kit".equals(args[0]))
        {
            boolean op = Game.admin(player);
            Game.message(player, claims.giveKit(player, connected, args, op, op, KIT,
                    target -> target.inventory.items, target -> {
                        target.inventory.markDirty();
                        target.menu.updateListeners();
                    }, (target, message) -> Game.message((ServerPlayerEntity) target, message)));
            return;
        }
        Preview previous = previews.remove(id);
        if (previous != null) previous.restore(player);
        Preview preview = new Preview(player.world);
        boolean success = claims.commandWithMarkers(id, Game.admin(player), world(player.world), x, y, z, args,
                message -> Game.message(player, message), (point, marker) -> preview.show(player, point, marker), preview);
        if (success && args.length > 0 && ("mode".equals(args[0]) || "adminmode".equals(args[0])
                || "basicmode".equals(args[0])))
        {
            tools.remove(id);
            scrolls.remove(id);
        }
        if (success && LegacyCommands.changesAccess(args)) recheckWindows();
        if (!preview.points.isEmpty()) previews.put(id, preview);
    }

    private static int floor(double d)
    {
        return (int) Math.floor(d);
    }

    // A non-network player (including mod-created players) never inherits an owner's name.
    private static UUID actor(PlayerEntity player)
    {
        return connected.get(player);
    }

    public static boolean claimed(World level, int x, int y, int z)
    {
        return claims.claimed(world(level), x, y, z);
    }

    public static boolean canFlow(World level, int x, int y, int z, int tx, int ty, int tz)
    {
        return claims.canFlow(world(level), x, y, z, tx, ty, tz);
    }

    // Notify live players about direct actions only. Holding a button can produce several denials per tick.
    private static void denied(PlayerEntity player, String world, int x, int y, int z, MessageKey reason)
    {
        UUID id = actor(player);
        if (id == null) return;
        long now = System.nanoTime();
        Long last = lastDenial.get(id);
        if (last != null && now - last < 500_000_000L) return;
        ClaimSnapshot claim = claims.at(world, x, y, z);
        if (claim == null) return;
        lastDenial.put(id, now);
        Game.message((ServerPlayerEntity) player, "§c" + messages.text(reason, claims.ownerName(claim)));
    }

    private static boolean build(PlayerEntity player, String world, int x, int y, int z)
    {
        if (claims.canBuild(actor(player), world, x, y, z)) return true;
        denied(player, world, x, y, z, MessageKey.NO_BUILD_PERMISSION);
        return false;
    }

    public static boolean mayMine(PlayerEntity player, int x, int y, int z)
    {
        if (build(player, world(player.world), x, y, z)) return true;
        if (player instanceof ServerPlayerEntity && player.world.isChunkLoaded(x, y, z))
            Game.update((ServerPlayerEntity) player, new BlockPoint(x, y, z), null);
        return false;
    }

    private static final int[] BED_FACE = {3, 4, 2, 5};
    private static final int[] DX = {0, 0, 0, 0, -1, 1};
    private static final int[] DY = {-1, 1, 0, 0, 0, 0};
    private static final int[] DZ = {0, 0, -1, 1, 0, 0};

    public static boolean mayBuild(PlayerEntity player, World level, int x, int y, int z, int face)
    {
        if (face < 0 || face >= DX.length) return false;
        String world = world(level);
        return build(player, world, x, y, z)
                && build(player, world, x + DX[face], y + DY[face], z + DZ[face]);
    }

    public static boolean mayUse(PlayerEntity player, World level, ItemStack item, int x, int y, int z, int face)
    {
        UUID id = actor(player);
        if (item != null && item.getItem() == investigation && id != null)
        {
            execute((ServerPlayerEntity) player, x, y, z, new String[]{"show"});
            return false;
        }
        // A held item may still open a chest. Validate the other half before either action.
        int chest = Game.chestId(level, x, y, z);
        if (chest != 0)
        {
            for (int side = 2; side < 6; side++)
            {
                int tx = x + DX[side], tz = z + DZ[side];
                if (Game.blockId(level, tx, y, tz) != chest || claims.canUse(id, world(level), tx, y, tz)) continue;
                denied(player, world(level), tx, y, tz, MessageKey.NO_CONTAINERS_PERMISSION);
                return false;
            }
        }
        // Use the weaker trust levels only when no held item can fall through to placement.
        if (item == null && Game.container(level, x, y, z))
        {
            if (claims.canUse(id, world(level), x, y, z)) return true;
            denied(player, world(level), x, y, z, MessageKey.NO_CONTAINERS_PERMISSION);
            return false;
        }
        if (item == null && Game.access(level, x, y, z))
        {
            if (claims.canAccess(id, world(level), x, y, z)) return true;
            denied(player, world(level), x, y, z, MessageKey.NO_ACCESS_PERMISSION);
            return false;
        }
        if (!mayBuild(player, level, x, y, z, face)) return false;
        if (item == null) return true;
        if (item.getItem() instanceof DoorItem) return build(player, world(level), x, y + 2, z);
        if (item.getItem() instanceof BedItem)
        {
            int direction = floor(player.yaw * 4.0 / 360.0 + 0.5) & 3;
            int bedFace = BED_FACE[direction];
            return build(player, world(level), x + DX[bedFace], y + 1, z + DZ[bedFace]);
        }
        return true;
    }

    // Automation has no viewer trust. A combined inventory must stay within one claim.
    static boolean safeChest(World level, int x, int y, int z)
    {
        int chest = Game.chestId(level, x, y, z);
        return chest == 0 || claims.safeChest(world(level), x, y, z, (tx, ty, tz) -> Game.blockId(level, tx, ty, tz) == chest);
    }

    public static boolean transfer(World level, int x, int y, int z, int face)
    {
        if (face < 0 || face >= DX.length) return false;
        int tx = x + DX[face], ty = y + DY[face], tz = z + DZ[face];
        return claims.canCross(world(level), x, y, z, tx, ty, tz) && safeChest(level, tx, ty, tz);
    }

    static boolean sameClaim(World level, int x, int y, int z, int tx, int ty, int tz)
    {
        return claims.canCross(world(level), x, y, z, tx, ty, tz);
    }

    public static boolean sameClaim(World level, double x, double y, double z, Entity entity)
    {
        return level == entity.world && claims.canCross(world(level),
                floor(x), floor(y), floor(z), floor(entity.x), floor(entity.y), floor(entity.z));
    }

    public static boolean mayInteract(ServerPlayerEntity player, Entity target)
    {
        if (target == null || mayHit(player, target)) return true;
        MessageKey reason = MessageKey.NO_DAMAGE_CLAIMED_ENTITY;
        if (target instanceof PlayerEntity)
        {
            if (pvp(target))
            {
                target = player;
                reason = MessageKey.CANT_FIGHT_WHILE_IMMUNE;
            }
            else reason = MessageKey.PLAYER_IN_PVP_SAFE_ZONE;
        }
        denied(player, world(target.world), floor(target.x), floor(target.y), floor(target.z), reason);
        return false;
    }

    public static boolean hatch(Entity source, World level, Entity chick)
    {
        // The block struck by the egg may be across the claim edge from the hatch.
        return mayBuild(source, level, floor(chick.x), floor(chick.y), floor(chick.z)) && level.addEntity(chick);
    }

    public static boolean mayBuild(Entity source, World level, int x, int y, int z)
    {
        UUID id = source instanceof PlayerEntity ? actor((PlayerEntity) source) : null;
        return claims.canBuild(id, world(level), x, y, z);
    }

    public static boolean mayHit(Entity source, Entity target)
    {
        UUID id = source instanceof PlayerEntity ? actor((PlayerEntity) source) : null;
        if (target instanceof PlayerEntity)
        {
            // Preserve ordinary hostile mob combat. Unknown owners (including dispensers
            // and disconnected players) have no permission to injure a claimed target.
            if (source != null && !(source instanceof PlayerEntity)) return true;
            if (id != null) return pvp(source) && pvp(target);
        }
        return claims.canBuild(id, world(target.world), floor(target.x), floor(target.y), floor(target.z));
    }

    private static boolean pvp(Entity target)
    {
        return claims.canPvp(world(target.world), floor(target.x), floor(target.y), floor(target.z));
    }

    public static boolean piston(World level, int x, int y, int z, int action, int face)
    {
        if (face < 0 || face >= DX.length) return false;
        if (action == 1 && Game.normalPiston(level, x, y, z))
        {
            // Only the vanilla regular piston is known to retract without pulling.
            return claims.canCross(world(level), x, y, z, x + DX[face], y + DY[face], z + DZ[face]);
        }
        return claims.piston(world(level), x, y, z, action == 0, face, level::isAir);
    }

    public static boolean exposedToExplosion(Entity entity)
    {
        return claims.canExplode(world(entity.world), floor(entity.x), floor(entity.y), floor(entity.z));
    }

    public static void filter(Explosion explosion, World world)
    {
        String key = world(world);
        Iterator<?> positions = explosion.damagedBlocks.iterator();
        while (positions.hasNext())
        {
            BlockPos pos = (BlockPos) positions.next();
            if (!claims.canExplode(key, pos.x, pos.y, pos.z)) positions.remove();
        }
    }

    private static HistoricalTools equipped(ServerPlayerEntity player, UUID id)
    {
        ItemStack stack = player.getItemInHand();
        boolean shovel = stack != null && stack.getItem() == modification;
        boolean holding = player.isAlive() && (shovel || (stack != null && stack.getItem() == investigation));
        HistoricalTools held = tools.get(id);
        if (held != null && (!holding || !held.equipped(player, shovel)))
        {
            tools.remove(id);
            held.cancel(id);
            held = null;
        }
        if (held == null && holding)
        {
            held = new HistoricalTools(player, shovel);
            tools.put(id, held);
        }
        return held;
    }

    public static boolean cancelScroll(ServerPlayerEntity player)
    {
        UUID id = connected.get(player);
        HistoricalScroll active = scrolls.remove(id);
        if (active == null) return false;
        active.cancel(player, id, messages);
        return true;
    }

    /** Consume the whole interaction, including a possible use-in-air fallback on the same click. */
    public static boolean cancelScrollInteraction(ServerPlayerEntity player)
    {
        if (!cancelScroll(player)) return false;
        scrollClicks.put(connected.get(player), ticks);
        player.onSlotChanged(player.playerMenu, 36 + player.inventory.selectedSlot, player.getItemInHand());
        return true;
    }

    /** Consume only adjacent wheel steps. A number-key jump ends the preview and changes slots normally. */
    public static boolean scroll(ServerPlayerEntity player, int next)
    {
        UUID id = connected.get(player);
        HistoricalScroll active = scrolls.get(id);
        if (active == null) return false;
        if (next < 0 || next > 8) return true;
        // A 1.7.10 client echoes the server's correction. It is not a reverse wheel step.
        if (next == player.inventory.selectedSlot) return false;
        if (!active.valid(player, id, claims, modification) || !active.step(player, id, next, messages))
        {
            cancelScroll(player);
            return false;
        }
        return true;
    }

    public static boolean tool(ServerPlayerEntity player, int x, int y, int z, int face)
    {
        UUID id = connected.get(player);
        if (id == null) return false;
        // A block use can be followed by use-in-air for the same click. Consume both, even
        // when Beta's client now highlights an ordinary item instead of the original shovel.
        Integer previous = scrollClicks.remove(id);
        if (face == 255 && previous != null && ticks - previous <= 1) return true;
        HistoricalScroll active = scrolls.get(id);
        if (active != null)
        {
            if (face != 255) scrollClicks.put(id, ticks);
            // Beta scrolls to a real hotbar slot. Undo any local item and placement prediction
            // before drawing the new markers, without ever invoking the highlighted item's use.
            if (player.getItemInHand() != null && player.getItemInHand().getItem() != modification)
            {
                player.onSlotChanged(player.playerMenu, 36 + player.inventory.selectedSlot, player.getItemInHand());
                if (face >= 0 && face < DX.length && Math.abs(x - player.x) <= 6
                        && Math.abs(y - player.y) <= 6 && Math.abs(z - player.z) <= 6)
                {
                    restore(player, x, y, z);
                    restore(player, x + DX[face], y + DY[face], z + DZ[face]);
                }
            }
            if (!active.valid(player, id, claims, modification)) cancelScroll(player);
            else if (active.apply(player, id, claims, messages))
            {
                scrolls.remove(id);
                recheckWindows();
            }
            return true;
        }
        HistoricalTools held = equipped(player, id);
        if (held == null) return false;
        if (held.click(claims, messages, id, ticks, x, y, z, face)) recheckWindows();
        return true;
    }

    private static void restore(ServerPlayerEntity player, int x, int y, int z)
    {
        if (y >= 0 && y <= Game.MAX_Y && player.world.isChunkLoaded(x, y, z))
            Game.update(player, new BlockPoint(x, y, z), null);
    }

    static Preview preview(ServerPlayerEntity player, UUID id)
    {
        Preview preview = new Preview(player.world);
        Preview previous = previews.put(id, preview);
        if (previous != null) previous.restore(player);
        return preview;
    }

    static void clearPreview(ServerPlayerEntity player, UUID id, Preview preview)
    {
        if (preview != null && previews.remove(id, preview)) preview.restore(player);
    }

    static final class Preview implements LegacySurface
    {
        final World world;
        final int start = ticks;
        final Set<BlockPoint> points = new HashSet<>();

        Preview(World world)
        {
            this.world = world;
        }

        @Override
        public boolean solid(int x, int y, int z)
        {
            return Game.solid(world, x, y, z);
        }

        void show(ServerPlayerEntity player, BlockPoint point, LegacyMarker marker)
        {
            if (point.y() >= 0 && point.y() <= Game.MAX_Y && points.size() < 512
                    && world.isChunkLoaded(point.x(), point.y(), point.z()) && points.add(point))
                Game.update(player, point, marker);
        }

        void restore(ServerPlayerEntity player)
        {
            if (world != player.world) return;
            for (BlockPoint point : points)
                if (world.isChunkLoaded(point.x(), point.y(), point.z())) Game.update(player, point, null);
        }
    }
}
