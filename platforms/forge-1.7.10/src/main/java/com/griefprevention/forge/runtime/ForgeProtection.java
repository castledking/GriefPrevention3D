package com.griefprevention.forge.runtime;

import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.protection.BlockPoint;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import io.netty.buffer.Unpooled;
import net.minecraft.block.Block;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.S23PacketBlockChange;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.BonemealEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerOpenContainerEvent;
import net.minecraftforge.event.entity.player.UseHoeEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ExplosionEvent;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Dedicated Forge 10.13.4.1614 server. Method and field names are production FML SRG names. */
@Mod(modid = "griefprevention3d", name = "GriefPrevention3D", version = Version.MOD,
        acceptedMinecraftVersions = "[1.7.10]", acceptableRemoteVersions = "*")
public final class ForgeProtection
{
    static volatile LegacyClaims store;
    private Path folder;
    private boolean authenticated;
    private final Map<EntityPlayer, UUID> connected = new IdentityHashMap<>();
    private final Map<EntityPlayer, Map<BlockPoint, Integer>> markers = new IdentityHashMap<>();
    private final Map<EntityPlayer, BlockPoint> lastActive = new IdentityHashMap<>();

    @Mod.EventHandler public void configure(FMLPreInitializationEvent event)
    {
        folder = event.getModConfigurationDirectory().toPath().resolve("GriefPrevention3D");
    }

    @Mod.EventHandler public void start(FMLServerStartingEvent event) throws IOException
    {
        if (!event.getServer().func_71262_S()) throw new IllegalStateException("GP3D requires a dedicated server.");
        authenticated = event.getServer().func_71266_T();
        LegacyClaims.checkIdentityMode(folder, authenticated);
        store = new LegacyClaims(folder, 0, 255);
        MachineHooks.policy = WorldHooks::machine;
        FMLCommonHandler.instance().bus().register(this);
        MinecraftForge.EVENT_BUS.register(this);
        event.registerServerCommand(new Command());
    }

    @Mod.EventHandler public void stop(FMLServerStoppedEvent event)
    {
        MinecraftForge.EVENT_BUS.unregister(this);
        FMLCommonHandler.instance().bus().unregister(this);
        connected.clear();
        lastActive.clear();
        markers.clear();
        MachineHooks.policy = null;
        store = null;
    }

    static String key(World world)
    {
        return LegacyClaims.dimensionKey(world.field_73011_w.field_76574_g);
    }

    private static int x(Entity e) { return (int) Math.floor(e.field_70165_t); }
    private static int y(Entity e) { return (int) Math.floor(e.field_70163_u); }
    private static int z(Entity e) { return (int) Math.floor(e.field_70161_v); }

    private void bind(EntityPlayer player)
    {
        if (!(player instanceof EntityPlayerMP) || player instanceof FakePlayer
                || ((EntityPlayerMP) player).field_71135_a == null) return;
        String name = player.func_70005_c_();
        UUID id;
        try
        {
            id = authenticated ? player.func_146103_bH().getId() : LegacyClaims.nameId(name);
            if (authenticated && (id == null || id.version() != 4 || id.variant() != 2))
                throw new IllegalArgumentException("Unverified UUID");
        }
        catch (IllegalArgumentException invalid)
        {
            ((EntityPlayerMP) player).field_71135_a.func_147360_c("Invalid claim identity");
            return;
        }
        connected.put(player, id);
        store.join(id, name);
    }

    @SubscribeEvent public void join(PlayerEvent.PlayerLoggedInEvent event) { bind(event.player); }

    @SubscribeEvent public void respawn(PlayerEvent.PlayerRespawnEvent event)
    {
        // Vanilla replaces the player object. A copied profile alone never establishes a session.
        connected.keySet().removeIf(p -> p.func_110124_au().equals(event.player.func_110124_au()));
        markers.keySet().retainAll(connected.keySet());
        lastActive.keySet().retainAll(connected.keySet());
        bind(event.player);
    }

    @SubscribeEvent public void move(PlayerEvent.PlayerChangedDimensionEvent event) { markers.remove(event.player); }

    @SubscribeEvent public void quit(PlayerEvent.PlayerLoggedOutEvent event)
    {
        UUID id = connected.remove(event.player);
        if (id != null) store.quit(id);
        markers.remove(event.player);
        lastActive.remove(event.player);
    }

    private final class Command extends CommandBase
    {
        @Override public int compareTo(Object other) { return super.compareTo((net.minecraft.command.ICommand) other); }
        @Override public String func_71517_b() { return "gp3d"; }
        @Override public String func_71518_a(ICommandSender sender) { return "/gp3d claim | show | trust | blocks"; }
        @Override public boolean func_71519_b(ICommandSender sender) { return connected.containsKey(sender); }

        @Override public void func_71515_b(ICommandSender sender, String[] args)
        {
            if (!(sender instanceof EntityPlayerMP) || !connected.containsKey(sender)) return;
            EntityPlayerMP player = (EntityPlayerMP) sender;
            boolean op = MinecraftServer.func_71276_C().func_71203_ab().func_152596_g(player.func_146103_bH());
            store.command(connected.get(player), op, key(player.field_70170_p), x(player), y(player), z(player), args,
                    message -> sender.func_145747_a(new ChatComponentText(message)), point -> show(player, point));
        }
    }

    private void show(EntityPlayerMP player, BlockPoint point)
    {
        World world = player.field_70170_p;
        if (point.y() < 0 || point.y() > 255 || Math.abs(point.x() - x(player)) > 128
                || Math.abs(point.z() - z(player)) > 128 || !world.func_72899_e(point.x(), point.y(), point.z())) return;
        Map<BlockPoint, Integer> pending = markers.computeIfAbsent(player, ignored -> new HashMap<>());
        if (pending.size() >= 512) return;
        // Construct a client-only glowstone change through the packet codec. No world writes.
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try
        {
            buffer.writeInt(point.x()).writeByte(point.y()).writeInt(point.z());
            buffer.func_150787_b(Block.func_149682_b(Blocks.field_150426_aN));
            buffer.writeByte(0);
            S23PacketBlockChange packet = new S23PacketBlockChange();
            packet.func_148837_a(buffer);
            player.field_71135_a.func_147359_a(packet);
            pending.put(point, player.field_70173_aa + 160);
        }
        finally
        {
            buffer.release();
        }
    }

    @SubscribeEvent public void tick(TickEvent.PlayerTickEvent event)
    {
        EntityPlayer player = event.player;
        if (event.phase != TickEvent.Phase.END || !connected.containsKey(player)) return;
        int ticks = player.field_70173_aa;
        if (ticks % 1200 == 0)
        {
            BlockPoint here = new BlockPoint(x(player), y(player), z(player));
            if (!here.equals(lastActive.put(player, here))) store.accrue(connected.get(player));
        }
        Map<BlockPoint, Integer> pending = markers.get(player);
        if (pending == null || pending.isEmpty()) return;
        Iterator<Map.Entry<BlockPoint, Integer>> iterator = pending.entrySet().iterator();
        while (iterator.hasNext())
        {
            Map.Entry<BlockPoint, Integer> entry = iterator.next();
            if (ticks < entry.getValue()) continue;
            BlockPoint p = entry.getKey();
            World world = player.field_70170_p;
            if (world.func_72899_e(p.x(), p.y(), p.z()))
            {
                ((EntityPlayerMP) player).field_71135_a.func_147359_a(new S23PacketBlockChange(p.x(), p.y(), p.z(), world));
            }
            iterator.remove();
        }
    }

    private boolean build(EntityPlayer player, World world, int x, int y, int z)
    {
        return store.canBuild(connected.get(player), key(world), x, y, z);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void breaking(BlockEvent.BreakEvent e)
    {
        if (!build(e.getPlayer(), e.world, e.x, e.y, e.z) || !WorldHooks.safeChest(e.world, e.x, e.y, e.z))
            e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void placing(BlockEvent.PlaceEvent e)
    {
        if (!build(e.player, e.world, e.x, e.y, e.z) || !WorldHooks.safeChest(e.world, e.x, e.y, e.z))
            e.setCanceled(true);
        if (e instanceof BlockEvent.MultiPlaceEvent)
        {
            for (BlockSnapshot b : ((BlockEvent.MultiPlaceEvent) e).getReplacedBlockSnapshots())
            {
                if (!build(e.player, b.world, b.x, b.y, b.z) || !WorldHooks.safeChest(b.world, b.x, b.y, b.z))
                    e.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent e)
    {
        if (e.action == PlayerInteractEvent.Action.RIGHT_CLICK_AIR) return;
        UUID id = connected.get(e.entityPlayer);
        String world = key(e.world);
        ItemStack held = e.entityPlayer.func_71045_bC();
        if (e.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK && id != null && held != null
                && held.func_77973_b() == Items.field_151055_y)
        {
            e.setCanceled(true);
            store.command(id, false, world, e.x, e.y, e.z, new String[]{"show"},
                    m -> e.entityPlayer.func_145747_a(new ChatComponentText(m)), p -> show((EntityPlayerMP) e.entityPlayer, p));
            return;
        }
        Block block = e.world.func_147439_a(e.x, e.y, e.z);
        boolean allow = store.canBuild(id, world, e.x, e.y, e.z);
        if (e.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK)
        {
            // Do not classify arbitrary mod tile entities as chests: a use may configure a machine.
            if (block == Blocks.field_150486_ae || block == Blocks.field_150447_bR || block == Blocks.field_150477_bB)
                allow = store.canUse(id, world, e.x, e.y, e.z);
            if (block == Blocks.field_150466_ao || block == Blocks.field_150396_be
                    || block == Blocks.field_150442_at || block == Blocks.field_150430_aB || block == Blocks.field_150471_bO)
                allow = store.canAccess(id, world, e.x, e.y, e.z);
            ForgeDirection face = ForgeDirection.getOrientation(e.face);
            if (held != null && (!build(e.entityPlayer, e.world, e.x, e.y, e.z)
                    || !build(e.entityPlayer, e.world, e.x + face.offsetX, e.y + face.offsetY, e.z + face.offsetZ)))
                e.useItem = Event.Result.DENY;
        }
        if (!allow || !WorldHooks.safeChest(e.world, e.x, e.y, e.z)) e.setCanceled(true);
    }

    // A mod can offer a remote GUI without ever firing a block interaction. Recheck tile-backed
    // slots every tick, including after trust is revoked. A machine requires build trust.
    @SubscribeEvent public void inventory(PlayerOpenContainerEvent e)
    {
        EntityPlayer player = e.entityPlayer;
        if (player.field_71070_bA == player.field_71069_bz) return;
        TileEntity last = null;
        for (Object raw : player.field_71070_bA.field_75151_b)
        {
            Object inventory = ((Slot) raw).field_75224_c;
            if (!(inventory instanceof TileEntity) || inventory == last) continue;
            last = (TileEntity) inventory;
            World world = last.func_145831_w();
            if (world == null) continue;
            int x = last.field_145851_c, y = last.field_145848_d, z = last.field_145849_e;
            Block block = world.func_147439_a(x, y, z);
            boolean chest = block == Blocks.field_150486_ae || block == Blocks.field_150447_bR;
            boolean allowed = chest ? store.canUse(connected.get(player), key(world), x, y, z)
                    && WorldHooks.safeChest(world, x, y, z) : build(player, world, x, y, z);
            if (!allowed)
            {
                e.setResult(Event.Result.DENY);
                return;
            }
        }
    }

    @SubscribeEvent public void hoe(UseHoeEvent e)
    {
        if (!build(e.entityPlayer, e.world, e.x, e.y, e.z)) e.setCanceled(true);
    }

    @SubscribeEvent public void meal(BonemealEvent e)
    {
        if (!build(e.entityPlayer, e.world, e.x, e.y, e.z)) e.setCanceled(true);
    }

    @SubscribeEvent public void bucket(FillBucketEvent e)
    {
        MovingObjectPosition p = e.target;
        if (p == null) return;
        ForgeDirection face = ForgeDirection.getOrientation(p.field_72310_e);
        if (!build(e.entityPlayer, e.world, p.field_72311_b, p.field_72312_c, p.field_72309_d)
                || !build(e.entityPlayer, e.world, p.field_72311_b + face.offsetX, p.field_72312_c + face.offsetY,
                p.field_72309_d + face.offsetZ)) e.setCanceled(true);
    }

    @SubscribeEvent public void explosion(ExplosionEvent.Detonate e)
    {
        String world = key(e.world);
        e.getAffectedBlocks().removeIf(p -> !store.canExplode(world, p.field_151329_a, p.field_151327_b, p.field_151328_c));
        e.getAffectedEntities().removeIf(t -> !(t instanceof EntityPlayer) && store.claimed(world, x(t), y(t), z(t)));
    }

    @SubscribeEvent public void entity(EntityInteractEvent e)
    {
        Entity t = e.target;
        if (!build(e.entityPlayer, t.field_70170_p, x(t), y(t), z(t))) e.setCanceled(true);
    }

    private boolean mayAttack(EntityPlayer attacker, Entity target)
    {
        if (target instanceof EntityPlayer && connected.containsKey(attacker))
        {
            return store.canPvp(key(target.field_70170_p), x(target), y(target), z(target))
                    && store.canPvp(key(attacker.field_70170_p), x(attacker), y(attacker), z(attacker));
        }
        return build(attacker, target.field_70170_p, x(target), y(target), z(target));
    }

    @SubscribeEvent public void attack(AttackEntityEvent e)
    {
        if (!mayAttack(e.entityPlayer, e.target)) e.setCanceled(true);
    }

    @SubscribeEvent public void damage(LivingAttackEvent e)
    {
        Entity source = e.source.func_76346_g();
        if (source instanceof EntityPlayer && !mayAttack((EntityPlayer) source, e.entityLiving)) e.setCanceled(true);
    }
}
