package com.griefprevention.forge.runtime;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyChatPart;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyCommands;
import com.griefprevention.legacy.LegacyDataFolder;
import com.griefprevention.legacy.LegacyKit;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacyOutline;
import com.griefprevention.legacy.LegacyScroll;
import com.griefprevention.legacy.LegacySurface;
import com.griefprevention.legacy.LegacyToolSettings;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.FMLLog;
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
import net.minecraft.block.material.Material;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.entity.projectile.EntityPotion;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.server.S23PacketBlockChange;
import net.minecraft.network.play.server.S2FPacketSetSlot;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.EntityStruckByLightningEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerOpenContainerEvent;
import net.minecraftforge.event.world.ExplosionEvent;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Dedicated Forge 10.13.4.1614 server. Method and field names are production FML SRG names. */
@Mod(modid = "griefprevention3d", name = "GriefPrevention3D", version = Version.MOD,
        acceptedMinecraftVersions = "[1.7.10]", acceptableRemoteVersions = "*")
public final class ForgeProtection extends BlockGuards
{
    static volatile LegacyClaims store;
    private static ForgeProtection active;
    private Path config;
    private LegacyMessages messages;
    private boolean authenticated;
    private Item investigation, modification;
    private int ticks;
    private final Map<EntityPlayerMP, ForgeTools> tools = new IdentityHashMap<>();
    private final Map<EntityPlayer, UUID> connected = new IdentityHashMap<>();
    private final Map<EntityPlayer, Long> lastDenial = new IdentityHashMap<>();
    private final Map<EntityPlayerMP, Preview> markers = new IdentityHashMap<>();
    private final Map<EntityPlayer, BlockPoint> lastActive = new IdentityHashMap<>();

    @Mod.EventHandler public void configure(FMLPreInitializationEvent event)
    {
        config = event.getModConfigurationDirectory().toPath().toAbsolutePath().normalize();
    }

    @Mod.EventHandler public void start(FMLServerStartingEvent event) throws IOException
    {
        if (!event.getServer().func_71262_S()) throw new IllegalStateException("GP3D requires a dedicated server.");
        authenticated = event.getServer().func_71266_T();
        Path folder = LegacyDataFolder.resolveForge(config.getParent(), config.resolve("GriefPrevention3D"), authenticated);
        LegacyToolSettings.seed(folder);
        messages = LegacyMessages.load(folder);
        store = new LegacyClaims(folder, 0, 255, messages);
        store.commands.enableShovelModes();
        investigation = tool(store.tools.investigationTool);
        modification = tool(store.tools.modificationTool);
        if (investigation == modification) throw new IOException("Claim tools must be different items");
        active = this;
        MachineHooks.policy = WorldHooks::machine;
        FMLCommonHandler.instance().bus().register(this);
        MinecraftForge.EVENT_BUS.register(this);
        // CommandHandler replaces existing commands silently, including another mod's aliases.
        Map<?, ?> registered = event.getServer().func_71187_D().func_71555_a();
        Set<String> labels = new LinkedHashSet<>(store.commands.registeredNames());
        labels.addAll(LegacyScroll.LABELS);
        for (String label : labels)
        {
            if (registered.containsKey(label))
                FMLLog.warning("GriefPrevention3D skipped /%s because it is already registered.", label);
            else event.registerServerCommand(new Command(label));
        }
    }

    @Mod.EventHandler public void stop(FMLServerStoppedEvent event)
    {
        MinecraftForge.EVENT_BUS.unregister(this);
        FMLCommonHandler.instance().bus().unregister(this);
        connected.clear();
        lastDenial.clear();
        lastActive.clear();
        markers.clear();
        tools.clear();
        MachineHooks.policy = null;
        active = null;
        store = null;
    }

    static String key(World world)
    {
        return LegacyClaims.dimensionKey(world.field_73011_w.field_76574_g);
    }

    private static int x(Entity e) { return (int) Math.floor(e.field_70165_t); }
    private static int y(Entity e) { return (int) Math.floor(e.field_70163_u); }
    private static int z(Entity e) { return (int) Math.floor(e.field_70161_v); }

    private static boolean hasConnection(EntityPlayer player)
    {
        // The respawn event precedes the handler switching its player reference.
        return player instanceof EntityPlayerMP && !(player instanceof FakePlayer)
                && ((EntityPlayerMP) player).field_71135_a != null;
    }

    boolean isOperator(EntityPlayer player)
    {
        return connected.containsKey(player) && hasConnection(player)
                && ((EntityPlayerMP) player).field_71135_a.field_147369_b == player
                && MinecraftServer.func_71276_C().func_71203_ab().func_152596_g(player.func_146103_bH());
    }

    private void bind(EntityPlayer player)
    {
        if (!hasConnection(player)) return;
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
        store.join(id, name, () -> isOperator(player));
    }

    @SubscribeEvent public void join(PlayerEvent.PlayerLoggedInEvent event) { bind(event.player); }

    @SubscribeEvent public void respawn(PlayerEvent.PlayerRespawnEvent event)
    {
        // A replacement gets a fresh staff session. A copied profile cannot evict the real connection.
        if (!hasConnection(event.player)) return;
        connected.keySet().removeIf(p -> p.func_110124_au().equals(event.player.func_110124_au()));
        markers.keySet().retainAll(connected.keySet());
        tools.keySet().retainAll(connected.keySet());
        lastActive.keySet().retainAll(connected.keySet());
        lastDenial.keySet().retainAll(connected.keySet());
        bind(event.player);
    }

    @SubscribeEvent public void move(PlayerEvent.PlayerChangedDimensionEvent event)
    {
        markers.remove(event.player);
        tools.remove(event.player);
    }

    @SubscribeEvent public void quit(PlayerEvent.PlayerLoggedOutEvent event)
    {
        UUID id = connected.remove(event.player);
        if (id != null) store.quit(id);
        markers.remove(event.player);
        tools.remove(event.player);
        lastActive.remove(event.player);
        lastDenial.remove(event.player);
    }

    private final class Command extends CommandBase
    {
        private final String label;

        Command(String label)
        {
            this.label = label;
        }

        @Override public int compareTo(Object other) { return super.compareTo((net.minecraft.command.ICommand) other); }
        @Override public String func_71517_b() { return label; }
        @Override public String func_71518_a(ICommandSender sender) { return "/" + label; }
        @Override public boolean func_71519_b(ICommandSender sender) { return connected.containsKey(sender); }

        @Override public List<String> func_71516_a(ICommandSender sender, String[] input)
        {
            if (!(sender instanceof EntityPlayerMP) || !connected.containsKey(sender) || input.length == 0)
                return Collections.emptyList();
            return LegacyScroll.suggest(parts(input), store.suggestions(connected.get(sender), label, input,
                    isOperator((EntityPlayerMP) sender)));
        }

        private String[] parts(String[] input)
        {
            String[] parts = new String[input.length + 1];
            parts[0] = label;
            System.arraycopy(input, 0, parts, 1, input.length);
            return parts;
        }

        @Override public void func_71515_b(ICommandSender sender, String[] input)
        {
            if (!(sender instanceof EntityPlayerMP) || !connected.containsKey(sender)) return;
            EntityPlayerMP player = (EntityPlayerMP) sender;
            String[] parts = parts(input);
            int length = LegacyScroll.commandLength(parts);
            if (length > 0)
            {
                ForgeTools tool = equipped(player);
                if (parts.length == length)
                {
                    if (tool == null || player.func_71045_bC().func_77973_b() != modification)
                        send(player, "§c" + messages.text(MessageKey.SCROLL_RESIZE_NEED_TOOL));
                    else tool.start();
                }
                else if (parts.length == length + 1 && "cancel".equalsIgnoreCase(parts[length]))
                {
                    if (tool == null || !tool.cancel()) send(player, "§e" + messages.text(MessageKey.SCROLL_RESIZE_CANCELLED));
                }
                else send(player, "§e/sr [cancel]");
                return;
            }
            String[] args = store.commands.resolve(label, input, player.field_70177_z, player.field_70125_A);
            if (args == null) return;
            boolean success = execute(player, isOperator(player), x(player), y(player), z(player), args);
            if (success && args.length > 0 && ("mode".equals(args[0]) || "adminmode".equals(args[0])
                    || "basicmode".equals(args[0]))) discard(player);
            if (success && LegacyCommands.changesAccess(args)) recheckWindows();
        }
    }

    public static void operatorsChanged()
    {
        if (active != null && store.recheckIgnoring()) active.recheckWindows();
    }

    private void recheckWindows()
    {
        // A click can follow a permission change before Forge's next container event.
        // Closing a disallowed window invalidates its ID immediately.
        for (EntityPlayer viewer : new ArrayList<>(connected.keySet()))
        {
            if (!mayKeepOpen(viewer)) ((EntityPlayerMP) viewer).func_71053_j();
        }
    }

    private static Item tool(String name) throws IOException
    {
        Item item = item(name);
        if (item == null || Item.func_150891_b(item) <= 0) throw new IOException("Unknown claim tool: " + name);
        return item;
    }

    private static Item item(String name)
    {
        int id = LegacyKit.itemId(name);
        return id > 0 ? Item.func_150899_d(id) : (Item) Item.field_150901_e.func_82594_a(name.toLowerCase(Locale.ROOT));
    }

    private static final LegacyKit<ItemStack> KIT = new LegacyKit<ItemStack>()
    {
        @Override protected ItemStack resolve(String name)
        {
            Item item = item(name);
            return item == null ? null : new ItemStack(item);
        }

        @Override protected int count(ItemStack stack) { return stack.field_77994_a; }
        @Override protected int limit(ItemStack stack) { return stack.func_77976_d(); }

        @Override protected boolean matches(ItemStack current, ItemStack item)
        {
            return current.func_77973_b() == item.func_77973_b() && current.func_77960_j() == 0 && !current.func_77942_o();
        }

        @Override protected ItemStack copy(ItemStack item, int count)
        {
            ItemStack result = item.func_77946_l();
            result.field_77994_a = count;
            return result;
        }
    };

    static void send(EntityPlayer player, String message)
    {
        for (String line : message.split("\\r?\\n"))
        {
            List<LegacyChatPart> parts = LegacyChatPart.parse(line);
            // A neutral parent keeps later siblings from inheriting the first run's formatting.
            ChatComponentText root = parts.size() > 1 ? new ChatComponentText("") : null;
            for (LegacyChatPart part : parts)
            {
                ChatComponentText run = new ChatComponentText(part.text);
                ChatStyle style = run.func_150256_b();
                if (part.color != 0)
                    for (EnumChatFormatting color : EnumChatFormatting.values())
                        if (color.func_96298_a() == part.color) style.func_150238_a(color);
                if (part.bold) style.func_150227_a(true);
                if (part.italic) style.func_150217_b(true);
                if (part.underlined) style.func_150228_d(true);
                if (part.strikethrough) style.func_150225_c(true);
                if (part.obfuscated) style.func_150237_e(true);
                if (root == null) root = run;
                else root.func_150257_a(run);
            }
            if (root != null) player.func_145747_a(root);
        }
    }

    private void denied(EntityPlayer player, String world, int x, int y, int z, MessageKey reason)
    {
        // One click can fire interaction, placement and multiple block events.
        if (!connected.containsKey(player)) return;
        long now = System.nanoTime();
        Long last = lastDenial.get(player);
        if (last != null && now - last < 500_000_000L) return;
        ClaimSnapshot claim = store.at(world, x, y, z);
        if (claim == null) return;
        lastDenial.put(player, now);
        send(player, "§c" + messages.text(reason, store.ownerName(claim)));
    }

    private boolean execute(EntityPlayerMP player, boolean op, int x, int y, int z, String[] args)
    {
        if (args.length > 0 && "kit".equals(args[0]))
        {
            String reply = store.giveKit(player, connected, args, op, op, KIT,
                    target -> target.field_71071_by.field_70462_a, target -> {
                        target.field_71071_by.func_70296_d();
                        target.field_71070_bA.func_75142_b();
                    }, ForgeProtection::send);
            send(player, reply);
            return true;
        }
        if (args.length > 0 && "show".equalsIgnoreCase(args[0])) restore(player, markers.remove(player));
        return store.commandWithMarkers(connected.get(player), op, key(player.field_70170_p), x, y, z, args,
                message -> send(player, message), (point, marker) -> show(player, point, marker), surface(player));
    }

    private static LegacySurface surface(EntityPlayerMP player)
    {
        return (bx, by, bz) -> {
            if (!visible(player, bx, by, bz)) return false;
            Material material = player.field_70170_p.func_147439_a(bx, by, bz).func_149688_o();
            return material.func_76230_c() || material.func_76224_d(); // Blocks movement or is liquid.
        };
    }

    void clearPreview(EntityPlayerMP player)
    {
        restore(player, markers.remove(player));
    }

    boolean outline(EntityPlayerMP player, ClaimSnapshot claim, int y)
    {
        LegacyOutline.show(claim, y, (point, marker) -> show(player, point, marker), surface(player));
        Preview preview = markers.get(player);
        return preview == null || preview.points.size() < LegacyOutline.MAX_MARKERS;
    }

    void inspect(EntityPlayerMP player, int x, int y, int z)
    {
        restore(player, markers.remove(player));
        ClaimSnapshot claim = store.at(key(player.field_70170_p), x, y, z);
        if (claim == null)
        {
            send(player, "§b" + messages.text(MessageKey.BLOCK_NOT_CLAIMED));
            return;
        }
        send(player, "§b" + messages.text(MessageKey.BLOCK_CLAIMED, store.ownerName(claim)));
        ClaimBounds bounds = claim.bounds();
        send(player, "§b  " + bounds.xLength() + "x" + bounds.zLength() + "=" + bounds.area());
        outline(player, claim, y);
    }

    private static boolean visible(EntityPlayerMP player, int bx, int by, int bz)
    {
        return by >= 0 && by <= 255 && Math.abs((long) bx - x(player)) <= 128
                && Math.abs((long) bz - z(player)) <= 128 && player.field_70170_p.func_72899_e(bx, by, bz);
    }

    private static final class Preview
    {
        final World world;
        int ticksRemaining = store.tools.visualizationTicks;
        final Map<BlockPoint, LegacyMarker> points = new HashMap<>();
        final Set<BlockPoint> corrections = new HashSet<>();

        // Forge sends the real clicked block and the block against its face after
        // a cancelled use. Redraw only affected markers still active at tick end.
        void correct(int x, int y, int z)
        {
            BlockPoint point = new BlockPoint(x, y, z);
            if (points.containsKey(point)) corrections.add(point);
        }

        Preview(EntityPlayerMP player)
        {
            world = player.field_70170_p;
        }
    }

    private static void restore(EntityPlayerMP player, Preview previous)
    {
        if (previous == null || previous.world != player.field_70170_p) return;
        for (BlockPoint p : previous.points.keySet())
        {
            if (previous.world.func_72899_e(p.x(), p.y(), p.z()))
                player.field_71135_a.func_147359_a(new S23PacketBlockChange(p.x(), p.y(), p.z(), previous.world));
        }
    }

    void show(EntityPlayerMP player, BlockPoint point, LegacyMarker marker)
    {
        if (!visible(player, point.x(), point.y(), point.z())) return;
        Preview pending = markers.computeIfAbsent(player, ignored -> new Preview(player));
        if (pending.points.size() >= LegacyOutline.MAX_MARKERS || pending.points.putIfAbsent(point, marker) != null) return;
        sendMarker(player, point, marker);
    }

    private static void sendMarker(EntityPlayerMP player, BlockPoint point, LegacyMarker marker)
    {
        // Construct a client-only marker through the packet codec. No world writes.
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try
        {
            buffer.writeInt(point.x()).writeByte(point.y()).writeInt(point.z());
            buffer.func_150787_b(marker.blockId(89)); // Keep the Forge 3D frame glowstone.
            buffer.writeByte(0);
            S23PacketBlockChange packet = new S23PacketBlockChange();
            packet.func_148837_a(buffer);
            player.field_71135_a.func_147359_a(packet);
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
        if (player.field_70173_aa % 1200 == 0)
        {
            BlockPoint here = new BlockPoint(x(player), y(player), z(player));
            if (!here.equals(lastActive.put(player, here))) store.accrue(connected.get(player));
        }
    }

    @SubscribeEvent public void serverTick(TickEvent.ServerTickEvent event)
    {
        if (event.phase != TickEvent.Phase.END) return;
        operatorsChanged();
        ++ticks;
        for (EntityPlayer player : connected.keySet())
        {
            ForgeTools held = equipped((EntityPlayerMP) player);
            if (held != null) held.tick();
        }
        if (markers.isEmpty()) return;
        // Player ticks on 1.7.10 can depend on movement packets. Idle viewers still need restoration.
        markers.entrySet().removeIf(entry -> {
            Preview preview = entry.getValue();
            EntityPlayerMP player = entry.getKey();
            if (--preview.ticksRemaining > 0 && player.field_70170_p == preview.world)
            {
                if (!preview.corrections.isEmpty())
                {
                    for (BlockPoint point : preview.corrections)
                        if (visible(player, point.x(), point.y(), point.z())) sendMarker(player, point, preview.points.get(point));
                    preview.corrections.clear();
                }
                return false;
            }
            restore(player, preview);
            return true;
        });
    }

    private void discard(EntityPlayerMP player)
    {
        ForgeTools previous = tools.remove(player);
        if (previous != null) previous.discard();
    }

    private ForgeTools equipped(EntityPlayerMP player)
    {
        ForgeTools held = tools.get(player);
        if (held != null && held.equipped()) return held;
        if (held != null) discard(player);
        ItemStack stack = player.func_71045_bC();
        if (stack == null || stack.field_77994_a <= 0 || !player.func_70089_S()) return null;
        Item item = stack.func_77973_b();
        if (item != modification && item != investigation) return null;
        held = new ForgeTools(this, messages, player, connected.get(player), item == modification);
        tools.put(player, held);
        return held;
    }

    // Forge 1614 has no cancellable slot-change event. Let vanilla validate non-scroll packets.
    public static boolean passSlot(NetHandlerPlayServer connection, C09PacketHeldItemChange packet)
    {
        EntityPlayerMP player = connection.field_147369_b;
        int next = packet.func_149614_c();
        if (active == null || next < 0 || next > 8 || player == null || player.field_71135_a != connection
                || next == player.field_71071_by.field_70461_c) return true;
        ForgeTools held = active.tools.get(player);
        if (held != null && held.step(next)) return false;
        if (held != null) active.discard(player);
        return true;
    }

    public static boolean passDig(NetHandlerPlayServer connection, C07PacketPlayerDigging packet)
    {
        int action = packet.func_149506_g(); // start digging, drop stack, drop one
        if (active == null || (action != 0 && action != 3 && action != 4)) return true;
        EntityPlayerMP player = connection.field_147369_b;
        ForgeTools held = active.tools.get(player);
        if (held == null || player.field_71135_a != connection || !held.cancel()) return true;
        if (action != 0)
            connection.func_147359_a(new S2FPacketSetSlot(0, 36 + player.field_71071_by.field_70461_c, player.func_71045_bC()));
        else if (visible(player, packet.func_149505_c(), packet.func_149503_d(), packet.func_149502_e()))
            connection.func_147359_a(new S23PacketBlockChange(packet.func_149505_c(), packet.func_149503_d(),
                    packet.func_149502_e(), player.field_70170_p));
        return false;
    }

    private boolean canBuild(EntityPlayer player, World world, int x, int y, int z)
    {
        return store.canBuild(connected.get(player), key(world), x, y, z);
    }

    @Override protected boolean build(EntityPlayer player, World world, int x, int y, int z)
    {
        if (canBuild(player, world, x, y, z)) return true;
        denied(player, key(world), x, y, z, MessageKey.NO_BUILD_PERMISSION);
        return false;
    }

    @Override protected boolean replace(EntityPlayer player, World world, int x, int y, int z)
    {
        return build(player, world, x, y, z) && WorldHooks.safeChest(world, x, y, z);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent e)
    {
        UUID id = connected.get(e.entityPlayer);
        boolean air = e.action == PlayerInteractEvent.Action.RIGHT_CLICK_AIR;
        if (id != null && (air || e.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK))
        {
            EntityPlayerMP player = (EntityPlayerMP) e.entityPlayer;
            if (player.field_70170_p == e.world && player.field_71135_a.field_147369_b == player)
            {
                ForgeTools held = equipped(player);
                if (held != null)
                {
                    e.setCanceled(true);
                    if (held.click(e.x, e.y, e.z, air, ticks)) recheckWindows();
                    Preview preview = markers.get(player);
                    if (!air && preview != null)
                    {
                        ForgeDirection face = ForgeDirection.getOrientation(e.face);
                        preview.correct(e.x, e.y, e.z);
                        preview.correct(e.x + face.offsetX, e.y + face.offsetY, e.z + face.offsetZ);
                    }
                    return;
                }
            }
        }
        if (air) return;
        String world = key(e.world);
        ItemStack held = e.entityPlayer.func_71045_bC();
        Block block = e.world.func_147439_a(e.x, e.y, e.z);
        boolean allow = store.canBuild(id, world, e.x, e.y, e.z);
        MessageKey reason = MessageKey.NO_BUILD_PERMISSION;
        if (e.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK)
        {
            // Do not classify arbitrary mod tile entities as chests: a use may configure a machine.
            if (block == Blocks.field_150486_ae || block == Blocks.field_150447_bR || block == Blocks.field_150477_bB)
            {
                allow = store.canUse(id, world, e.x, e.y, e.z);
                reason = MessageKey.NO_CONTAINERS_PERMISSION;
            }
            if (block == Blocks.field_150466_ao || block == Blocks.field_150396_be
                    || block == Blocks.field_150442_at || block == Blocks.field_150430_aB || block == Blocks.field_150471_bO)
            {
                allow = store.canAccess(id, world, e.x, e.y, e.z);
                reason = MessageKey.NO_ACCESS_PERMISSION;
            }
            ForgeDirection face = ForgeDirection.getOrientation(e.face);
            // A trusted chest click can still suppress the held item. This alone is not a denial.
            if (held != null && (!canBuild(e.entityPlayer, e.world, e.x, e.y, e.z)
                    || !canBuild(e.entityPlayer, e.world, e.x + face.offsetX, e.y + face.offsetY, e.z + face.offsetZ)))
                e.useItem = Event.Result.DENY;
        }
        if (!allow || !WorldHooks.safeChest(e.world, e.x, e.y, e.z)) e.setCanceled(true);
        if (!allow) denied(e.entityPlayer, world, e.x, e.y, e.z, reason);
    }

    // A mod can offer a remote GUI without ever firing a block interaction.
    @SubscribeEvent(priority = EventPriority.LOWEST) public void inventory(PlayerOpenContainerEvent e)
    {
        if (!mayKeepOpen(e.entityPlayer)) e.setResult(Event.Result.DENY);
    }

    private boolean mayKeepOpen(EntityPlayer player)
    {
        if (player.field_71070_bA == player.field_71069_bz) return true;
        Object last = null;
        for (Object raw : player.field_71070_bA.field_75151_b)
        {
            Object inventory = ((Slot) raw).field_75224_c;
            if (inventory == last) continue;
            if (!mayUseInventory(player, inventory)) return false;
            last = inventory;
        }
        return true;
    }

    private boolean mayUseInventory(EntityPlayer player, Object inventory)
    {
        if (inventory instanceof InventoryLargeChest)
            return MachineHooks.CombinedChest.allowed((InventoryLargeChest) inventory, part -> mayUseInventory(player, part));
        if (inventory instanceof Entity)
        {
            Entity entity = (Entity) inventory;
            return entity.field_70170_p != null && canBuild(player, entity.field_70170_p, x(entity), y(entity), z(entity));
        }
        if (!(inventory instanceof TileEntity)) return true;
        TileEntity tile = (TileEntity) inventory;
        World world = tile.func_145831_w();
        if (world == null) return true;
        int x = tile.field_145851_c, y = tile.field_145848_d, z = tile.field_145849_e;
        Block block = world.func_147439_a(x, y, z);
        boolean chest = block == Blocks.field_150486_ae || block == Blocks.field_150447_bR;
        return chest ? store.canUse(connected.get(player), key(world), x, y, z)
                && WorldHooks.safeChest(world, x, y, z) : canBuild(player, world, x, y, z);
    }

    @SubscribeEvent public void explosion(ExplosionEvent.Detonate e)
    {
        String world = key(e.world);
        e.getAffectedBlocks().removeIf(p -> !store.canExplode(world, p.field_151329_a, p.field_151327_b, p.field_151328_c));
        e.getAffectedEntities().removeIf(t -> !(t instanceof EntityPlayer) && store.claimed(world, x(t), y(t), z(t)));
    }

    // Only live server players supply trust. A dispenser, mob or copied owner has no grant.
    private static boolean mayAffect(EntityFireball shot, World world, int x, int y, int z)
    {
        if (active == null || world.field_72995_K) return true;
        EntityPlayer shooter = shot.field_70235_a instanceof EntityPlayer ? (EntityPlayer) shot.field_70235_a : null;
        return active.canBuild(shooter, world, x, y, z);
    }

    public static boolean fireballIgnite(World world, int x, int y, int z, Block fire, EntityFireball shot)
    {
        return mayAffect(shot, world, x, y, z) && world.func_147449_b(x, y, z, fire);
    }

    public static boolean fireballHit(Entity target, DamageSource damage, float amount, EntityFireball shot)
    {
        // Boats and other nonliving targets take the direct hit before explosion filtering.
        // Keep living combat on the existing LivingAttackEvent path.
        if (!(target instanceof EntityLivingBase)
                && !mayAffect(shot, target.field_70170_p, x(target), y(target), z(target))) return false;
        return target.func_70097_a(damage, amount);
    }

    private static boolean maySplash(EntityLivingBase source, EntityLivingBase target)
    {
        if (active == null || target.field_70170_p.field_72995_K || source == target) return true;
        if (source instanceof EntityPlayer) return active.mayAttack((EntityPlayer) source, target);
        // Keep hostile mob combat. Dispensers and unknown throwers have no grant inside claims.
        if (source != null && target instanceof EntityPlayer) return true;
        return active.canBuild(null, target.field_70170_p, x(target), y(target), z(target));
    }

    public static void instantSplash(Potion effect, EntityLivingBase source, EntityLivingBase target,
                                     int amplifier, double strength)
    {
        // Undead reverse the effects of instant health and instant damage.
        Potion healing = target.func_70662_br() ? Potion.field_76433_i : Potion.field_76432_h;
        if (effect == healing || effect == Potion.field_76443_y /* saturation */ || maySplash(source, target))
            effect.func_76402_a(source, target, amplifier, strength);
    }

    public static void timedSplash(EntityLivingBase target, PotionEffect instance, EntityPotion shot)
    {
        Potion effect = Potion.field_76425_a[instance.func_76456_a()];
        if (helpful(effect, target) || maySplash(shot.func_85052_h(), target))
            target.func_70690_d(instance);
    }

    private static boolean helpful(Potion effect, EntityLivingBase target)
    {
        // Unknown effects require trust. Jump boost can let fenced animals escape.
        return effect == Potion.field_76424_c || effect == Potion.field_76422_e // speed, haste
                || effect == Potion.field_76420_g // strength
                || effect == Potion.field_76428_l || effect == Potion.field_76429_m // regeneration, resistance
                || effect == Potion.field_76426_n || effect == Potion.field_76427_o // fire resistance, water breathing
                || effect == Potion.field_76441_p || effect == Potion.field_76439_r // invisibility, night vision
                || effect == Potion.field_76434_w || effect == Potion.field_76444_x // health boost, absorption
                || (effect == Potion.field_76430_j && target instanceof EntityPlayer);
    }

    @SubscribeEvent public void lightning(EntityStruckByLightningEvent e)
    {
        // Vanilla replaces the pig directly, before any damage check can protect it.
        Entity pig = e.entity;
        if (pig instanceof EntityPig && store.claimed(key(pig.field_70170_p), x(pig), y(pig), z(pig)))
            e.setCanceled(true);
    }

    @SubscribeEvent public void entity(EntityInteractEvent e)
    {
        if (!mayAffectEntity(e.entityPlayer, e.target)) e.setCanceled(true);
    }

    private boolean mayAffectEntity(EntityPlayer player, Entity target)
    {
        if (canBuild(player, target.field_70170_p, x(target), y(target), z(target))) return true;
        denied(player, key(target.field_70170_p), x(target), y(target), z(target), MessageKey.NO_DAMAGE_CLAIMED_ENTITY);
        return false;
    }

    private boolean mayAttack(EntityPlayer attacker, Entity target)
    {
        if (target instanceof EntityPlayer && connected.containsKey(attacker))
        {
            if (!store.canPvp(key(target.field_70170_p), x(target), y(target), z(target)))
            {
                denied(attacker, key(target.field_70170_p), x(target), y(target), z(target), MessageKey.PLAYER_IN_PVP_SAFE_ZONE);
                return false;
            }
            if (store.canPvp(key(attacker.field_70170_p), x(attacker), y(attacker), z(attacker))) return true;
            denied(attacker, key(attacker.field_70170_p), x(attacker), y(attacker), z(attacker), MessageKey.CANT_FIGHT_WHILE_IMMUNE);
            return false;
        }
        return mayAffectEntity(attacker, target);
    }

    @SubscribeEvent public void attack(AttackEntityEvent e)
    {
        if (!mayAttack(e.entityPlayer, e.target)) e.setCanceled(true);
    }

    @SubscribeEvent public void damage(LivingAttackEvent e)
    {
        Entity source = e.source.func_76346_g();
        // Instant potions also reach this event. A thrower's own hit is never PvP.
        if (source != e.entityLiving && source instanceof EntityPlayer && !mayAttack((EntityPlayer) source, e.entityLiving))
            e.setCanceled(true);
    }
}
