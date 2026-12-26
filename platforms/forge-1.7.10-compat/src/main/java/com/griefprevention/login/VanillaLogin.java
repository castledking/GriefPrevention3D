package com.griefprevention.login;

import com.google.common.hash.Hashing;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.handshake.NetworkDispatcher;
import cpw.mods.fml.common.network.internal.FMLNetworkHandler;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import cpw.mods.fml.common.registry.FMLControlledNamespacedRegistry;
import cpw.mods.fml.common.registry.GameData;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.C00PacketKeepAlive;
import net.minecraft.network.play.client.C17PacketCustomPayload;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraftforge.common.DimensionManager;

/** Optional native 1614 path for an allowed login waiting for its first FML payload. */
public final class VanillaLogin extends ChannelInboundHandlerAdapter
{
    public interface Finish { void gp3d$finishVanilla(); }

    private static final String DETECTOR = "fml:vanilla_detector";
    private static final Set<String> MODS = new HashSet<>(Arrays.asList("mcp", "FML", "Forge", "griefprevention3d"));
    // Sorted GameData registry names (including the block/item discriminator) and numeric IDs
    // from a fresh 1614 world. A matching namespace alone doesn't guarantee matching IDs.
    private static final String REGISTRY = "8babc2dcbeb42b9efb43a45188e59a674771d526ede850f06066feeddf2973f0";
    private final NetworkDispatcher dispatcher;
    private final AtomicBoolean decided = new AtomicBoolean();
    private ScheduledFuture<?> deadline;

    private VanillaLogin(NetworkDispatcher dispatcher)
    {
        this.dispatcher = dispatcher;
    }

    public static void watch(ChannelPipeline pipeline, NetworkDispatcher dispatcher)
    {
        pipeline.addBefore("fml:packet_handler", "gp3d:vanilla", new VanillaLogin(dispatcher));
    }

    @Override public void handlerAdded(ChannelHandlerContext ctx)
    {
        // No Join Game packet is sent until FML completes, so a plain client can only wait.
        deadline = ctx.executor().schedule(() -> {
            ChannelHandlerContext fml = ctx.pipeline().context(dispatcher);
            if (ctx.channel().isActive() && fml != null && ctx.pipeline().get(DETECTOR) != null)
                fml.fireChannelRead(new Completion());
        }, 5, TimeUnit.SECONDS);
    }

    @Override public void handlerRemoved(ChannelHandlerContext ctx)
    {
        deadline.cancel(false);
    }

    @Override public void channelRead(ChannelHandlerContext ctx, Object message)
    {
        if (message instanceof C17PacketCustomPayload)
        {
            // The first custom payload belongs to Forge, even if the rest of the handshake
            // is slow. It can win up to the moment the server tick takes the queued marker.
            if (decided.compareAndSet(false, true)) ctx.pipeline().remove(this);
            else if ("FML|HS".equals(((C17PacketCustomPayload) message).func_149559_c()))
            {
                dispatcher.rejectHandshake("Late Forge handshake. Please reconnect with Forge 1.7.10.");
                return;
            }
        }
        else if (message instanceof C00PacketKeepAlive && !decided.get())
        {
            // Pass through to the normal play handler without FML's premature packet warning.
            ctx.pipeline().context(dispatcher).fireChannelRead(message);
            return;
        }
        ctx.fireChannelRead(message);
    }

    private static boolean compatible()
    {
        if (!MODS.equals(Loader.instance().getIndexedModList().keySet())
                || !NetworkRegistry.INSTANCE.isVanillaAccepted(Side.CLIENT)
                || FMLNetworkHandler.checkModList(Collections.emptyMap(), Side.CLIENT) != null) return false;
        Integer[] dimensions = DimensionManager.getStaticDimensionIDs();
        Arrays.sort(dimensions);
        if (!Arrays.equals(dimensions, new Integer[]{-1, 0, 1})) return false;
        Map<String, Integer> ids = new TreeMap<>();
        Set<String> substitutions = new HashSet<>();
        for (FMLControlledNamespacedRegistry<?> registry : Arrays.asList(GameData.getBlockRegistry(), GameData.getItemRegistry()))
        {
            if (!registry.getAliases().isEmpty()) return false;
            registry.serializeSubstitutions(substitutions);
            registry.serializeInto(ids);
        }
        return substitutions.isEmpty() && REGISTRY.equals(Hashing.sha256()
                .hashBytes(ids.toString().getBytes(StandardCharsets.UTF_8)).toString());
    }

    // The server admitted this player before negotiation. Recheck on the server tick because a
    // slot, the whitelist or another login for the same player may have changed while waiting.
    static boolean stillAllowed(NetworkDispatcher dispatcher, INetHandler handler)
    {
        if (!(handler instanceof NetHandlerPlayServer) || handler != dispatcher.getNetHandler()) return false;
        EntityPlayerMP joining = ((NetHandlerPlayServer) handler).field_147369_b;
        ServerConfigurationManager players = joining.field_71133_b.func_71203_ab();
        String reason = players.func_148542_a(dispatcher.manager.func_74430_c(), joining.func_146103_bH());
        if (reason == null)
        {
            for (Object online : players.field_72404_b)
                if (joining.func_110124_au().equals(((EntityPlayerMP) online).func_110124_au()))
                {
                    reason = "This player is already connected.";
                    break;
                }
        }
        if (reason == null) return true;
        dispatcher.rejectHandshake(reason);
        return false;
    }

    // Consume on the same server tick queue as DeferredCompletion, never on Netty's event loop.
    private final class Completion extends FMLProxyPacket
    {
        Completion() { super(Unpooled.EMPTY_BUFFER, "FML"); }

        @Override public void func_148833_a(INetHandler handler)
        {
            NetworkDispatcher dispatcher = VanillaLogin.this.dispatcher;
            if (!dispatcher.manager.func_150724_d() || dispatcher.manager.func_150729_e() != handler
                    || !decided.compareAndSet(false, true) || !stillAllowed(dispatcher, handler)) return;
            if (!compatible())
            {
                dispatcher.rejectHandshake("This server requires Forge 1.7.10 and its matching mods.");
                return;
            }
            ((Finish) dispatcher).gp3d$finishVanilla();
        }

        @Override public void func_148837_a(PacketBuffer buffer) { throw new UnsupportedOperationException(); }
        @Override public void func_148840_b(PacketBuffer buffer) { throw new UnsupportedOperationException(); }
    }
}
