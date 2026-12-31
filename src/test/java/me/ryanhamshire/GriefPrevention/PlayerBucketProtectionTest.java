package me.ryanhamshire.GriefPrevention;

import com.griefprevention.test.ServerMocks;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Slab;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.mockito.Mockito.*;

class PlayerBucketProtectionTest {
    private final World world = mock(World.class);
    private final Block clicked = mock(Block.class);
    private final Block adjacent = mock(Block.class);
    private final Player player = mock(Player.class);
    private final DataStore store = mock(DataStore.class);
    private final PlayerBucketEmptyEvent event = mock(PlayerBucketEmptyEvent.class);
    private final Slab slab = mock(Slab.class);
    private PlayerEventHandler handler;

    @BeforeAll
    static void startServer() {
        Bukkit.setServer(ServerMocks.newServer());
    }

    @AfterAll
    static void stopServer() {
        GriefPrevention.instance = null;
        ServerMocks.unsetBukkitServer();
    }

    @BeforeEach
    void setupEdge() {
        GriefPrevention plugin = mock(GriefPrevention.class);
        GriefPrevention.instance = plugin;
        plugin.dataStore = store;
        plugin.config_pvp_blockedCommands = new ArrayList<>();
        plugin.config_claims_commandsRequiringAccessTrust = new ArrayList<>();
        plugin.config_spam_monitorSlashCommands = new ArrayList<>();
        plugin.config_eavesdrop_whisperCommands = new ArrayList<>();
        plugin.config_claims_worldModes = new ConcurrentHashMap<>();
        plugin.config_claims_worldModes.put(world, ClaimsMode.Survival);
        when(plugin.getLogger()).thenReturn(mock(Logger.class));
        when(plugin.claimsEnabledForWorld(world)).thenReturn(true);
        when(plugin.getSeaLevel(world)).thenReturn(100);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(store.getPlayerData(player.getUniqueId())).thenReturn(new PlayerData());
        handler = new PlayerEventHandler(store, plugin);

        when(clicked.getWorld()).thenReturn(world);
        when(clicked.getLocation()).thenReturn(new Location(world, 5, 64, 5));
        when(clicked.getRelative(BlockFace.EAST)).thenReturn(adjacent);
        when(adjacent.getLocation()).thenReturn(new Location(world, 6, 64, 5));
        when(adjacent.getWorld()).thenReturn(world);
        when(clicked.getBlockData()).thenReturn(slab);
        when(slab.getType()).thenReturn(Slab.Type.BOTTOM);
        when(event.getPlayer()).thenReturn(player);
        when(event.getBucket()).thenReturn(Material.WATER_BUCKET);
        when(event.getBlockClicked()).thenReturn(clicked);
        when(event.getBlockFace()).thenReturn(BlockFace.EAST);
    }

    @AfterEach
    void clearCooldown() {
        GriefPrevention.clearErrorMessageCooldowns(player.getUniqueId());
    }

    private void denyBuildAt(Block block) {
        Claim claim = mock(Claim.class);
        when(store.getClaimAt(eq(block.getLocation()), eq(false), any())).thenReturn(claim);
        when(claim.checkPermission(player, ClaimPermission.Build, event)).thenReturn(() -> "No build trust");
    }

    @Test
    void drySlabOnClaimEdgeRequiresBuildTrustAtTheSlab() {
        when(event.getBlock()).thenReturn(clicked);
        denyBuildAt(clicked);
        handler.onPlayerBucketEmpty(event);
        verify(event).setCancelled(true);
    }

    @Test
    void serverReportedDestinationTakesPrecedenceOverTheSlabState() {
        when(event.getBlock()).thenReturn(adjacent);
        denyBuildAt(adjacent);
        handler.onPlayerBucketEmpty(event);
        verify(event).setCancelled(true);
        verify(clicked, never()).getBlockData();
    }

    @Test
    void pouringBesideAWetSlabRequiresBuildTrustAtTheDestination() {
        when(slab.isWaterlogged()).thenReturn(true);
        when(event.getBlock()).thenReturn(adjacent);
        denyBuildAt(adjacent);
        handler.onPlayerBucketEmpty(event);
        verify(event).setCancelled(true);
    }

    @Test
    void anUnrelatedClaimOnTheOtherSideOfTheFaceDoesNotBlockWaterlogging() {
        when(event.getBlock()).thenReturn(clicked);
        denyBuildAt(adjacent);
        handler.onPlayerBucketEmpty(event);
        verify(event, never()).setCancelled(true);
    }

    @ParameterizedTest
    @EnumSource(value = Material.class, names = {"WATER_BUCKET", "COD_BUCKET"})
    void earlyWaterloggingServersOnlyReportTheClickedBlockAndFace(Material bucket) {
        when(event.getBlock()).thenThrow(new NoSuchMethodError());
        when(event.getBucket()).thenReturn(bucket);
        denyBuildAt(clicked);
        handler.onPlayerBucketEmpty(event);
        verify(event).setCancelled(true);
    }

    @Test
    void legacyDoubleSlabDoesNotAcceptWater() {
        when(event.getBlock()).thenThrow(new NoSuchMethodError());
        when(slab.getType()).thenReturn(Slab.Type.DOUBLE);
        denyBuildAt(adjacent);
        handler.onPlayerBucketEmpty(event);
        verify(event).setCancelled(true);
    }

    @Test
    void legacyWetSlabDivertsWaterToTheNextBlock() {
        when(event.getBlock()).thenThrow(new NoSuchMethodError());
        when(slab.isWaterlogged()).thenReturn(true);
        denyBuildAt(adjacent);
        handler.onPlayerBucketEmpty(event);
        verify(event).setCancelled(true);
    }

    @Test
    void legacyLavaUsesTheAdjacentBlock() {
        when(event.getBlock()).thenThrow(new NoSuchMethodError());
        when(event.getBucket()).thenReturn(Material.LAVA_BUCKET);
        denyBuildAt(adjacent);
        handler.onPlayerBucketEmpty(event);
        verify(event).setCancelled(true);
    }

    @Test
    void versionsWithoutBlockDataStillProtectTheAdjacentBlock() {
        when(event.getBlock()).thenThrow(new NoSuchMethodError());
        when(clicked.getBlockData()).thenThrow(new NoSuchMethodError());
        denyBuildAt(adjacent);
        handler.onPlayerBucketEmpty(event);
        verify(event).setCancelled(true);
    }
}
