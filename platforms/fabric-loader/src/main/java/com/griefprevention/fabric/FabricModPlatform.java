package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimSnapshot;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * {@link ModPlatform} implementation backed by Fabric Loader and Fabric API.
 */
final class FabricModPlatform implements ModPlatform
{
    @Override
    public @NotNull String loaderName()
    {
        return "Fabric";
    }

    @Override
    public @NotNull Path gameDir()
    {
        return FabricLoader.getInstance().getGameDir();
    }

    @Override
    public @NotNull Path configDir()
    {
        return FabricLoader.getInstance().getConfigDir();
    }

    @Override
    public boolean isModLoaded(@NotNull String modId)
    {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    @Override
    public @Nullable String minecraftVersion()
    {
        return FabricLoader.getInstance().getModContainer("minecraft")
                .map(ModContainer::getMetadata)
                .map(metadata -> metadata.getVersion().getFriendlyString())
                .orElse(null);
    }

    @Override
    public @Nullable String loaderVersion()
    {
        String loaderId = isModLoaded("quilt_loader") ? "quilt_loader" : "fabricloader";
        return FabricLoader.getInstance().getModContainer(loaderId)
                .map(ModContainer::getMetadata)
                .map(metadata -> metadata.getVersion().getFriendlyString())
                .orElse(null);
    }

    @Override
    public @Nullable String modVersion()
    {
        return FabricLoader.getInstance().getModContainer(ModPlatform.MOD_ID)
                .map(ModContainer::getMetadata)
                .map(metadata -> metadata.getVersion().getFriendlyString())
                .orElse(null);
    }

    @Override
    public boolean isBefore1_21_11()
    {
        Version version = FabricLoader.getInstance().getModContainer("minecraft")
                .map(ModContainer::getMetadata)
                .map(metadata -> metadata.getVersion())
                .orElse(null);
        if (version == null)
        {
            return false;
        }
        try
        {
            return VersionPredicate.parse("<1.21.11-").test(version);
        }
        catch (VersionParsingException unreadable)
        {
            throw new IllegalStateException(unreadable);
        }
    }

    @Override
    public @NotNull String mapIntermediaryMethod(
            @NotNull String intermediaryOwner,
            @NotNull String intermediaryMethod,
            @NotNull String descriptor,
            @NotNull String mojangFallback)
    {
        MappingResolver mappings = FabricLoader.getInstance().getMappingResolver();
        return mappings.mapMethodName("intermediary", intermediaryOwner, intermediaryMethod, descriptor);
    }

    @Override
    public void onServerStarted(@NotNull Consumer<MinecraftServer> listener)
    {
        FabricServerEvents.onStarted(listener);
    }

    @Override
    public void onServerStopping(@NotNull Consumer<MinecraftServer> listener)
    {
        FabricServerEvents.onStopping(listener);
    }

    @Override
    public void onServerStopped(@NotNull Consumer<MinecraftServer> listener)
    {
        FabricServerEvents.onStopped(listener);
    }

    @Override
    public void onEndServerTick(@NotNull Consumer<MinecraftServer> listener)
    {
        FabricServerEvents.onEndTick(listener);
    }

    @Override
    public void onPlayerJoin(@NotNull BiConsumer<ServerPlayer, MinecraftServer> listener)
    {
        FabricServerEvents.onJoin(listener);
    }

    @Override
    public void onPlayerDisconnect(@NotNull BiConsumer<ServerPlayer, MinecraftServer> listener)
    {
        FabricServerEvents.onDisconnect(listener);
    }

    @Override
    public void onChatMessage(@NotNull BiConsumer<ServerPlayer, String> listener)
    {
        FabricChatEvent.register(listener);
    }

    @Override
    public void onRegisterCommands(@NotNull Consumer<CommandDispatcher<CommandSourceStack>> listener)
    {
        FabricCommandEvent.register(listener);
    }

    @Override
    public void onBlockBreakBefore(@NotNull BlockBreakBeforeListener listener)
    {
        FabricBlockBreakEvents.before(listener);
    }

    @Override
    public void onBlockBreakAfter(@NotNull BlockBreakListener listener)
    {
        FabricBlockBreakEvents.after(listener);
    }

    @Override
    public void onBlockBreakCanceled(@NotNull BlockBreakListener listener)
    {
        FabricBlockBreakEvents.canceled(listener);
    }

    @Override
    public void onAttackBlock(@NotNull AttackBlockListener listener)
    {
        AttackBlockCallback.EVENT.register(listener::onAttackBlock);
    }

    @Override
    public void onUseBlock(@NotNull UseBlockListener listener)
    {
        UseBlockCallback.EVENT.register(listener::onUseBlock);
    }

    @Override
    public void onUseItem(@NotNull UseItemListener listener)
    {
        FabricUseItemEvent.register(listener);
    }

    @Override
    public void onAttackEntity(@NotNull AttackEntityListener listener)
    {
        AttackEntityCallback.EVENT.register(listener::onAttackEntity);
    }

    @Override
    public void onUseEntity(@NotNull UseEntityListener listener)
    {
        FabricUseEntityEvent.register(listener);
    }

    @Override
    public void onClaimCreated(@NotNull BiConsumer<ClaimSnapshot, @Nullable ServerPlayer> listener)
    {
        ClaimCreatedCallback.EVENT.register(listener::accept);
    }

    @Override
    public void onClaimModified(@NotNull ClaimModifiedListener listener)
    {
        ClaimModifiedCallback.EVENT.register(listener::onClaimModified);
    }

    @Override
    public void onClaimDeleted(@NotNull BiConsumer<ClaimSnapshot, @Nullable ServerPlayer> listener)
    {
        ClaimDeletedCallback.EVENT.register(listener::accept);
    }

    @Override
    public void fireClaimCreated(@NotNull ClaimSnapshot claim, @Nullable ServerPlayer actor)
    {
        ClaimCreatedCallback.EVENT.invoker().onClaimCreated(claim, actor);
    }

    @Override
    public void fireClaimModified(
            @NotNull ClaimSnapshot previous,
            @NotNull ClaimSnapshot updated,
            @Nullable ServerPlayer actor)
    {
        ClaimModifiedCallback.EVENT.invoker().onClaimModified(previous, updated, actor);
    }

    @Override
    public void fireClaimDeleted(@NotNull ClaimSnapshot claim, @Nullable ServerPlayer actor)
    {
        ClaimDeletedCallback.EVENT.invoker().onClaimDeleted(claim, actor);
    }

    @Override
    public void fireClaimTransferred(
            @NotNull ClaimSnapshot claim,
            @Nullable UUID newOwnerId,
            @Nullable ServerPlayer actor)
    {
        ClaimTransferredCallback.EVENT.invoker().onClaimTransferred(claim, newOwnerId, actor);
    }

    @Override
    public boolean fireClaimExpiration(@NotNull ClaimSnapshot claim)
    {
        return ClaimExpirationCallback.EVENT.invoker().allowExpiration(claim);
    }
}
