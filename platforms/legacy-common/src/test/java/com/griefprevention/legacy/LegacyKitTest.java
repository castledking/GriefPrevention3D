package com.griefprevention.legacy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LegacyKitTest
{
    @TempDir Path data;
    private final UUID player = LegacyClaims.nameId("Player");
    private int syncs;
    private static final String[] KIT = {"kit"};

    private static final class Stack
    {
        final int id, count;
        final boolean tagged;

        Stack(int id, int count, boolean tagged)
        {
            this.id = id;
            this.count = count;
            this.tagged = tagged;
        }
    }

    private static final LegacyKit<Stack> ITEMS = new LegacyKit<Stack>()
    {
        @Override protected Stack resolve(String name)
        {
            int id = itemId(name);
            return id == 280 || id == 284 ? new Stack(id, 1, false) : null;
        }

        @Override protected int count(Stack stack) { return stack.count; }
        @Override protected int limit(Stack stack) { return stack.id == 284 ? 1 : 64; }
        @Override protected boolean matches(Stack current, Stack item) { return current.id == item.id && !current.tagged; }
        @Override protected Stack copy(Stack original, int count) { return new Stack(original.id, count, false); }
    };

    private LegacyClaims open() throws IOException
    {
        LegacyClaims claims = new LegacyClaims(data, 0, 127);
        claims.join(player, "Player");
        return claims;
    }

    private String grant(LegacyClaims claims, Stack[] inventory, String... args)
    {
        return claims.giveKit(player, Collections.singletonMap(player, player), args, false, false,
                ITEMS, id -> inventory, id -> ++syncs, (id, msg) -> fail(msg));
    }

    private void config(String entries) throws IOException
    {
        Files.write(data.resolve("config.yml"), Collections.singletonList("GriefPrevention:\n  Claims:\n    " + entries));
    }

    @Test void staffDeliveriesUseTheRecipientsInventoryAndPreserveReceiptsOnBypass() throws Exception
    {
        LegacyClaims claims = open();
        UUID guest = LegacyClaims.nameId("Guest");
        claims.join(guest, "Guest");
        java.util.Map<UUID, UUID> connected = new java.util.HashMap<>();
        connected.put(player, player);
        connected.put(guest, guest);
        Stack[] slots = new Stack[6];
        String[] args = {"kit", "Guest"};
        java.util.function.BiFunction<Boolean, Boolean, String> deliver = (others, bypass) ->
                claims.giveKit(player, connected, args, others, bypass, ITEMS, target -> {
                    assertEquals(guest, target);
                    return slots;
                }, id -> ++syncs, (id, msg) -> {
                    assertEquals(guest, id);
                    assertEquals("§aYou received your claim kit.", msg);
                });
        assertEquals("§cYou don't have permission to do that.", deliver.apply(false, true));
        assertEquals(0, syncs);
        assertEquals("§aGave a claim kit to Guest.", deliver.apply(true, true));
        assertFalse(Files.exists(data.resolve("ClaimKitData").resolve(guest.toString())));
        assertEquals("§aGave a claim kit to Guest.", deliver.apply(true, false));
        Path receipt = data.resolve("ClaimKitData").resolve(guest.toString());
        Files.write(receipt, Collections.singletonList(Long.toString(System.currentTimeMillis() / 1000 - 300)));
        byte[] before = Files.readAllBytes(receipt);
        assertTrue(deliver.apply(true, false).startsWith("§cGuest can receive another kit in "));
        assertEquals("§aGave a claim kit to Guest.", deliver.apply(true, true));
        assertArrayEquals(before, Files.readAllBytes(receipt));
        assertFalse(Files.exists(data.resolve("ClaimKitData").resolve(player.toString())));
        assertEquals(3, syncs);
        claims.quit(guest);
        assertTrue(deliver.apply(true, true).startsWith("§cUse the exact name"));
        assertEquals(3, syncs);
    }

    @Test void spellingsShareOneAccountAndOnePersistentCooldown() throws Exception
    {
        String[] shortcut = LegacyCommands.parse("ClaimKit", new String[0], 0, 0);
        String[] action = LegacyCommands.parse("claim", new String[]{"KIT"}, 0, 0);
        assertArrayEquals(KIT, shortcut);
        assertArrayEquals(KIT, action);
        assertFalse(LegacyCommands.changesAccess(action));
        assertNull(LegacyCommands.staffPermission(action));
        LegacyClaims claims = open();
        Stack[] inventory = new Stack[4];
        assertTrue(grant(claims, inventory, LegacyCommands.parse("claimkit", new String[]{"more", "extra"}, 0, 0)).startsWith("§eUsage"));
        assertTrue(grant(claims, inventory, LegacyCommands.parse("claim", new String[]{"kit", "more", "extra"}, 0, 0)).startsWith("§eUsage"));
        assertEquals(0, syncs);
        assertEquals("§aYou received your claim kit.", grant(claims, inventory, shortcut));
        assertEquals(284, inventory[0].id);
        assertEquals(280, inventory[1].id);
        assertTrue(grant(claims, inventory, action).startsWith("§cYou can claim another kit in "));
        assertTrue(grant(open(), inventory, action).matches("§cYou can claim another kit in [0-9]+h( [0-9]+m)?\\."));
        assertEquals(1, syncs);
        assertEquals(1, inventory[1].count);
        assertNull(inventory[2]);
        claims.quit(player);
        assertTrue(grant(claims, inventory, action).startsWith("§cUse the exact name"));
        UUID other = LegacyClaims.nameId("Other");
        claims.join(other, "Other");
        assertEquals("§aYou received your claim kit.", claims.giveKit(other, Collections.singletonMap(other, other),
                action, false, false, ITEMS, id -> inventory, id -> ++syncs, (id, msg) -> fail(msg)));
        assertEquals(2, syncs);
    }

    @Test void overflowCannotMutateStacksOrUseArmorOrConsumeCooldown() throws Exception
    {
        config("ClaimKit: ['280 4', 'GOLD_SPADE 2']");
        Stack[] inventory = new Stack[40];
        Arrays.fill(inventory, 1, 35, new Stack(284, 1, false));
        inventory[0] = new Stack(280, 62, false);
        Stack[] before = inventory.clone();
        LegacyClaims claims = open();
        assertTrue(grant(claims, inventory, KIT).startsWith("§cMake room"));
        assertArrayEquals(before, inventory);
        assertEquals(62, inventory[0].count);
        assertEquals(0, syncs);
        inventory[33] = inventory[34] = null;
        assertEquals("§aYou received your claim kit.", grant(claims, inventory, KIT));
        assertEquals(64, inventory[0].count);
        assertEquals(2, inventory[33].count);
        assertEquals(284, inventory[34].id);
        assertEquals(284, inventory[35].id);
        assertEquals(1, syncs);
    }

    @Test void customKitsRespectTagsAndZeroDelayAndLegacyTranslations() throws Exception
    {
        config("ClaimKit: ['minecraft:stick 3']\n    ClaimKitDelay: 0");
        Files.write(data.resolve("messages.properties"), Collections.singletonList("kitreceived=Done"));
        Stack[] inventory = {new Stack(280, 10, true), null};
        LegacyClaims claims = open();
        assertEquals("Done", grant(claims, inventory, KIT));
        assertEquals("Done", grant(claims, inventory, KIT));
        assertEquals(10, inventory[0].count);
        assertEquals(6, inventory[1].count);
        assertEquals(2, syncs);
    }

    @Test void badListsMissingItemsDisabledKitsAndUnreadableReceiptAreSafe() throws Exception
    {
        Stack[] inventory = new Stack[2];
        for (String invalid : Arrays.asList("ClaimKit: ['STICK 1', 'UNKNOWN 1']", "ClaimKit: ['STICK 0']",
                "ClaimKit: [123]", "ClaimKitDelay: -1"))
        {
            config(invalid);
            assertTrue(grant(open(), inventory, KIT).contains("configured incorrectly"));
        }
        config("ClaimKit: []");
        assertTrue(grant(open(), inventory, KIT).contains("disabled"));
        config("InitialBlocks: 150");
        Files.createDirectories(data.resolve("ClaimKitData"));
        Files.write(data.resolve("ClaimKitData").resolve(player.toString()), Collections.singletonList("broken"));
        assertTrue(grant(open(), inventory, KIT).startsWith("§cCould not save"));
        assertNull(inventory[0]);
        assertNull(inventory[1]);
        assertEquals(0, syncs);
    }
}
