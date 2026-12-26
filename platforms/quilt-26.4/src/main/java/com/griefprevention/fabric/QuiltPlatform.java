package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimSnapshot;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** The shared runtime registers in tool, visualization, protection order. Stop on the first handled action. */
public final class QuiltPlatform implements ModPlatform
{
    private final FabricLoader loader = FabricLoader.getInstance();

    public static QuiltPlatform current()
    {
        return (QuiltPlatform) ModPlatform.current();
    }

    @Override public String loaderName() { return "Quilt"; }
    @Override public Path gameDir() { return loader.getGameDir(); }
    @Override public Path configDir() { return loader.getConfigDir(); }
    @Override public boolean isModLoaded(String id) { return loader.isModLoaded(id); }
    @Override public String minecraftVersion() { return version("minecraft"); }
    @Override public String loaderVersion() { return version("quilt_loader"); }
    @Override public String modVersion() { return version(MOD_ID); }
    @Override public boolean isBefore1_21_11() { return false; }

    private String version(String id)
    {
        return loader.getModContainer(id).orElseThrow().getMetadata().getVersion().getFriendlyString();
    }

    @Override public String mapIntermediaryMethod(String owner, String method, String descriptor, String mojangFallback)
    {
        return mojangFallback;
    }

    public static final class Listeners<T>
    {
        private final List<T> registered = new ArrayList<>();

        public void fire(Consumer<T> action)
        {
            registered.forEach(action);
        }

        public InteractionResult interact(Function<T, InteractionResult> action)
        {
            for (T listener : registered)
            {
                InteractionResult result = action.apply(listener);
                if (result != InteractionResult.PASS) return result;
            }
            return InteractionResult.PASS;
        }

        public boolean allow(Predicate<T> action)
        {
            for (T listener : registered) if (!action.test(listener)) return false;
            return true;
        }
    }

    public final Listeners<Consumer<MinecraftServer>> started = new Listeners<>();
    public final Listeners<Consumer<MinecraftServer>> stopping = new Listeners<>();
    public final Listeners<Consumer<MinecraftServer>> stopped = new Listeners<>();
    public final Listeners<Consumer<MinecraftServer>> ticks = new Listeners<>();
    public final Listeners<BiConsumer<ServerPlayer, MinecraftServer>> joins = new Listeners<>();
    public final Listeners<BiConsumer<ServerPlayer, MinecraftServer>> disconnects = new Listeners<>();
    public final Listeners<BiConsumer<ServerPlayer, String>> chat = new Listeners<>();
    public final Listeners<Consumer<CommandDispatcher<CommandSourceStack>>> commands = new Listeners<>();
    public final Listeners<BlockBreakBeforeListener> before = new Listeners<>();
    public final Listeners<BlockBreakListener> after = new Listeners<>();
    public final Listeners<BlockBreakListener> canceled = new Listeners<>();
    public final Listeners<AttackBlockListener> attackBlock = new Listeners<>();
    public final Listeners<UseBlockListener> useBlock = new Listeners<>();
    public final Listeners<UseItemListener> useItem = new Listeners<>();
    public final Listeners<AttackEntityListener> attackEntity = new Listeners<>();
    public final Listeners<UseEntityListener> useEntity = new Listeners<>();

    private final Listeners<BiConsumer<ClaimSnapshot, ServerPlayer>> created = new Listeners<>();
    private final Listeners<ClaimModifiedListener> modified = new Listeners<>();
    private final Listeners<BiConsumer<ClaimSnapshot, ServerPlayer>> deleted = new Listeners<>();
    private final Listeners<TransferListener> transferred = new Listeners<>();
    private final Listeners<Predicate<ClaimSnapshot>> expirations = new Listeners<>();

    public interface TransferListener
    {
        void transferred(ClaimSnapshot claim, UUID newOwner, ServerPlayer actor);
    }

    @Override public void onServerStarted(Consumer<MinecraftServer> listener) { started.registered.add(listener); }
    @Override public void onServerStopping(Consumer<MinecraftServer> listener) { stopping.registered.add(listener); }
    @Override public void onServerStopped(Consumer<MinecraftServer> listener) { stopped.registered.add(listener); }
    @Override public void onEndServerTick(Consumer<MinecraftServer> listener) { ticks.registered.add(listener); }
    @Override public void onPlayerJoin(BiConsumer<ServerPlayer, MinecraftServer> listener) { joins.registered.add(listener); }
    @Override public void onPlayerDisconnect(BiConsumer<ServerPlayer, MinecraftServer> listener) { disconnects.registered.add(listener); }
    @Override public void onChatMessage(BiConsumer<ServerPlayer, String> listener) { chat.registered.add(listener); }
    @Override public void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) { commands.registered.add(listener); }
    @Override public void onBlockBreakBefore(BlockBreakBeforeListener listener) { before.registered.add(listener); }
    @Override public void onBlockBreakAfter(BlockBreakListener listener) { after.registered.add(listener); }
    @Override public void onBlockBreakCanceled(BlockBreakListener listener) { canceled.registered.add(listener); }
    @Override public void onAttackBlock(AttackBlockListener listener) { attackBlock.registered.add(listener); }
    @Override public void onUseBlock(UseBlockListener listener) { useBlock.registered.add(listener); }
    @Override public void onUseItem(UseItemListener listener) { useItem.registered.add(listener); }
    @Override public void onAttackEntity(AttackEntityListener listener) { attackEntity.registered.add(listener); }
    @Override public void onUseEntity(UseEntityListener listener) { useEntity.registered.add(listener); }
    @Override public void onClaimCreated(BiConsumer<ClaimSnapshot, ServerPlayer> listener) { created.registered.add(listener); }
    @Override public void onClaimModified(ClaimModifiedListener listener) { modified.registered.add(listener); }
    @Override public void onClaimDeleted(BiConsumer<ClaimSnapshot, ServerPlayer> listener) { deleted.registered.add(listener); }
    public void onClaimTransferred(TransferListener listener) { transferred.registered.add(listener); }
    public void onClaimExpiration(Predicate<ClaimSnapshot> listener) { expirations.registered.add(listener); }

    @Override public void fireClaimCreated(ClaimSnapshot claim, ServerPlayer actor)
    {
        created.fire(listener -> listener.accept(claim, actor));
    }

    @Override public void fireClaimModified(ClaimSnapshot previous, ClaimSnapshot updated, ServerPlayer actor)
    {
        modified.fire(listener -> listener.onClaimModified(previous, updated, actor));
    }

    @Override public void fireClaimDeleted(ClaimSnapshot claim, ServerPlayer actor)
    {
        deleted.fire(listener -> listener.accept(claim, actor));
    }

    @Override public void fireClaimTransferred(ClaimSnapshot claim, UUID newOwner, ServerPlayer actor)
    {
        transferred.fire(listener -> listener.transferred(claim, newOwner, actor));
    }

    @Override public boolean fireClaimExpiration(ClaimSnapshot claim)
    {
        return expirations.allow(listener -> listener.test(claim));
    }
}
