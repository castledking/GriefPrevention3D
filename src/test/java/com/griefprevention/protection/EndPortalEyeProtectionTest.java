package com.griefprevention.protection;

import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.EndPortalFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The eye that completes an end portal breaks the nine opening blocks with drops. Refusing it only
 * when the placement event fires duplicates those blocks on Paper 26.1 and 26.2, which keep the
 * drops of a cancelled placement while putting the blocks back.
 */
class EndPortalEyeProtectionTest
{
    private static final int Y = 64;
    private static final UUID PLAYER_UUID = UUID.fromString("5f0c1d2e-3b4a-4c5d-8e6f-7a8b9c0d1e2f");

    @AfterEach
    void clearPlugin()
    {
        GriefPrevention.instance = null;
    }

    @Test
    void lastEyeIsRefusedWhenThePortalWouldReachIntoAClaimTheyCannotBuildIn()
    {
        Fixture fixture = new Fixture();
        fixture.claimEastOf(2);

        assertTrue(fixture.fillLastFrame(1, 3).isCancelled());
    }

    @Test
    void buildTrustInTheClaimLetsThePortalOpen()
    {
        Fixture fixture = new Fixture();
        fixture.claimEastOf(2);
        fixture.trust();

        assertFalse(fixture.fillLastFrame(1, 3).isCancelled());
    }

    @Test
    void anEyeThatLeavesAnotherFrameEmptyIsOnlyCheckedAtItsFrame()
    {
        Fixture fixture = new Fixture();
        fixture.claimEastOf(2);
        fixture.eyed.remove(new BlockPoint(-1, Y, 1));

        assertFalse(fixture.fillLastFrame(1, 3).isCancelled());
    }

    @Test
    void unclaimedOpeningsAreLeftToVanilla()
    {
        Fixture fixture = new Fixture();

        assertFalse(fixture.fillLastFrame(1, 3).isCancelled());
    }

    @Test
    void aFrameInsideTheClaimStillNeedsBuildTrust()
    {
        Fixture fixture = new Fixture();
        fixture.claimEastOf(3);

        assertTrue(fixture.fillLastFrame(3, 1).isCancelled());
    }

    private static final class Fixture
    {
        private final World world = mock(World.class);
        private final Player player = mock(Player.class);
        private final DataStore dataStore = mock(DataStore.class);
        private final Claim claim = mock(Claim.class);
        /** Frames around the opening 0..2 x 0..2 that hold an eye. */
        private final Set<BlockPoint> eyed = new HashSet<>();
        private int claimMinX = Integer.MAX_VALUE;

        private Fixture()
        {
            GriefPrevention plugin = mock(GriefPrevention.class);
            plugin.dataStore = dataStore;
            plugin.config_claims_worldModes = new ConcurrentHashMap<>();
            GriefPrevention.instance = plugin;
            when(plugin.claimsEnabledForWorld(world)).thenReturn(true);

            when(player.getUniqueId()).thenReturn(PLAYER_UUID);
            when(dataStore.getPlayerData(PLAYER_UUID)).thenReturn(mock(PlayerData.class));
            when(dataStore.getClaimAt(any(Location.class), eq(false), any()))
                    .thenAnswer(call -> ((Location) call.getArgument(0)).getBlockX() >= claimMinX ? claim : null);
            Supplier<String> denied = () -> "no build trust";
            when(claim.checkPermission(any(Player.class), any(ClaimPermission.class), any())).thenReturn(denied);

            for (int i = 0; i < 3; i++)
            {
                eyed.add(new BlockPoint(i, Y, -1));
                eyed.add(new BlockPoint(i, Y, 3));
                eyed.add(new BlockPoint(-1, Y, i));
                eyed.add(new BlockPoint(3, Y, i));
            }
            when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(call -> block(
                    call.getArgument(0), call.getArgument(1), call.getArgument(2)));
        }

        private void claimEastOf(int minX)
        {
            this.claimMinX = minX;
        }

        private void trust()
        {
            when(claim.checkPermission(eq(player), eq(ClaimPermission.Build), any())).thenReturn(null);
        }

        private PlayerInteractEvent fillLastFrame(int x, int z)
        {
            eyed.remove(new BlockPoint(x, Y, z));
            PlayerInteractEvent event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
                    new ItemStack(Material.ENDER_EYE), block(x, Y, z), BlockFace.UP, EquipmentSlot.HAND);
            new InteractionProtectionHandler().onEndPortalFrameInteract(event);
            return event;
        }

        private Block block(int x, int y, int z)
        {
            Block block = mock(Block.class);
            when(block.getWorld()).thenReturn(world);
            when(block.getX()).thenReturn(x);
            when(block.getY()).thenReturn(y);
            when(block.getZ()).thenReturn(z);
            when(block.getLocation()).thenReturn(new Location(world, x, y, z));
            boolean ringFrame = y == Y && ((x >= 0 && x <= 2 && (z == -1 || z == 3)) || (z >= 0 && z <= 2 && (x == -1 || x == 3)));
            if (ringFrame)
            {
                EndPortalFrame data = mock(EndPortalFrame.class);
                when(data.hasEye()).thenReturn(eyed.contains(new BlockPoint(x, y, z)));
                when(block.getType()).thenReturn(Material.END_PORTAL_FRAME);
                when(block.getBlockData()).thenReturn(data);
            }
            else
            {
                when(block.getType()).thenReturn(Material.DIAMOND_BLOCK);
            }
            return block;
        }
    }
}
