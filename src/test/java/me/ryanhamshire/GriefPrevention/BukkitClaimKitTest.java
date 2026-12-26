package me.ryanhamshire.GriefPrevention;

import com.griefprevention.claims.ClaimKit;
import com.griefprevention.test.ServerMocks;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("null")
class BukkitClaimKitTest
{
    @BeforeAll
    static void setup()
    {
        Server server = ServerMocks.newServer();
        ItemFactory factory = mock(ItemFactory.class);
        when(factory.equals(null, null)).thenReturn(true);
        when(server.getItemFactory()).thenReturn(factory);
        Bukkit.setServer(server);
        when(Material.STICK.asItemType().getMaxStackSize()).thenReturn(64);
        when(Material.GOLDEN_SHOVEL.asItemType().getMaxStackSize()).thenReturn(1);
    }

    @AfterAll
    static void teardown()
    {
        ServerMocks.unsetBukkitServer();
    }

    private static PlayerInventory inventory(ItemStack[] contents)
    {
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(inventory.getSize()).thenReturn(contents.length);
        when(inventory.getMaxStackSize()).thenReturn(64);
        when(inventory.getItem(anyInt())).thenAnswer(call -> contents[call.getArgument(0, Integer.class)]);
        doAnswer(call -> {
            contents[call.getArgument(0, Integer.class)] = call.getArgument(1);
            return null;
        }).when(inventory).setItem(anyInt(), any());
        return inventory;
    }

    @Test
    void validatesEveryEntryAndRecognizesDisabledKit()
    {
        assertThrows(IllegalArgumentException.class, () -> new BukkitClaimKit(
                ClaimKit.parse(Arrays.asList("STICK 3", "INVALID_KIT_ITEM")), 0));
        assertTrue(new BukkitClaimKit(ClaimKit.parse(Collections.emptyList()), 0).disabled());
    }

    @Test
    void mergesBeforeAllocatingSlotsAndSplitsUnstackableTools()
    {
        ItemStack[] slots = new ItemStack[36];
        slots[35] = new ItemStack(Material.STICK, 62);
        BukkitClaimKit kit = new BukkitClaimKit(ClaimKit.parse(Arrays.asList("STICK 3", "GOLDEN_SHOVEL 2")), 0);
        assertTrue(kit.deliver(inventory(slots)));
        assertEquals(64, slots[35].getAmount());
        assertEquals(new ItemStack(Material.STICK), slots[0]);
        assertEquals(new ItemStack(Material.GOLDEN_SHOVEL), slots[1]);
        assertEquals(new ItemStack(Material.GOLDEN_SHOVEL), slots[2]);
        assertNull(slots[3]);
    }

    @Test
    void lateOverflowDoesNotChangePartialStacksOrUseArmorAndOffhandSlots()
    {
        ItemStack[] slots = new ItemStack[41];
        Arrays.fill(slots, 0, 35, new ItemStack(Material.STICK, 64));
        slots[35] = new ItemStack(Material.STICK, 63);
        PlayerInventory inventory = inventory(slots);
        BukkitClaimKit kit = new BukkitClaimKit(ClaimKit.parse(Arrays.asList("STICK", "GOLDEN_SHOVEL")), 0);
        assertFalse(kit.deliver(inventory));
        assertEquals(63, slots[35].getAmount());
        verify(inventory, never()).setItem(anyInt(), any());
        verify(inventory, never()).addItem(any(ItemStack[].class));
    }
}
