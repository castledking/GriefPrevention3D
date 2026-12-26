package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LegacyRectangleTest
{
    @TempDir Path folder;
    private final UUID alice = LegacyClaims.nameId("Alice");
    private final UUID bob = LegacyClaims.nameId("Bob");
    private LegacyClaims claims;
    private String reply;

    @BeforeEach void open() throws IOException
    {
        LegacyClaims.checkIdentityMode(folder, false);
        LegacyClaimsTest.allowSmallPlots(folder);
        // Check rejection reasons and balances independently of the platform's translations.
        claims = new LegacyClaims(folder, 0, 127, (key, fallback, args) ->
                "blocks".equals(key) ? Integer.toString((Integer) args[0]) : key);
        claims.join(alice, "Alice");
        claims.join(bob, "Bob");
    }

    private ClaimSnapshot draw(ClaimSnapshot selected, int x, int z, int otherX, int otherZ)
    {
        reply = null;
        ClaimSnapshot result = claims.drawRectangle(alice, false, "world", x, z, otherX, otherZ, selected, s -> reply = s);
        assertNotNull(result, reply);
        assertEquals(selected == null ? "created" : "saved", reply);
        return result;
    }

    private void rejected(String reason, ClaimSnapshot selected, int x, int z, int otherX, int otherZ)
    {
        reply = null;
        assertNull(claims.drawRectangle(alice, false, "world", x, z, otherX, otherZ, selected, s -> reply = s));
        assertEquals(reason, reply);
    }

    private void command(String... args)
    {
        reply = null;
        assertTrue(claims.command(alice, false, "world", 0, 64, 0, args, s -> reply = s, point -> {}), reply);
    }

    private void balance(int expected)
    {
        command("blocks");
        assertEquals(Integer.toString(expected), reply);
    }

    @Test void reversedCornersCreateAnInclusiveNonSquareAcrossTheFullHeight() throws IOException
    {
        ClaimSnapshot claim = draw(null, 2, 1, -3, -2);
        assertEquals(alice, claim.ownerId());
        assertEquals(ClaimBounds.rectangle(-3, 0, -2, 2, 127, 1), claim.bounds());
        assertEquals(24, claim.bounds().area());
        assertFalse(claim.threeDimensional());
        assertFalse(claim.subdivision());
        open();
        assertEquals(claim, claims.at("world", -3, 0, 1));
        assertEquals(claim, claims.at("world", 2, 127, -2));
        assertNull(claims.at("world", 3, 64, 0));
        assertNull(claims.at("world", 0, 64, -3));
        assertNull(claims.at("world_nether", 0, 64, 0));
        balance(76);
    }

    @Test void resizingPreservesIdentityAndCurrentTrustAndChargesOnlyTheAreaChange() throws IOException
    {
        ClaimSnapshot original = draw(null, -2, -1, 2, 2);
        balance(80);
        command("trust", "Bob", "container");
        command("pvp", "off");
        ClaimSnapshot larger = draw(original, -2, -1, 5, 2);
        assertEquals(original.id(), larger.id());
        balance(68);
        open();
        assertEquals(larger, claims.at("world", 5, 64, 2));
        assertTrue(claims.canUse(bob, "world", 5, 64, 2));
        assertFalse(claims.canBuild(bob, "world", 5, 64, 2));
        assertFalse(claims.canPvp("world", 5, 64, 2));
        ClaimSnapshot smaller = draw(larger, 2, 1, -2, -1);
        assertEquals(original.id(), smaller.id());
        open();
        assertNull(claims.at("world", 5, 64, 2));
        assertEquals(smaller, claims.at("world", 0, 64, 0));
        assertTrue(claims.canUse(bob, "world", 0, 64, 0));
        balance(85);
    }

    @Test void overBudgetCreationAndExpansionLeaveTheBalanceAndNextIdIntact() throws IOException
    {
        ClaimSnapshot full = draw(null, 0, 0, 9, 9);
        rejected("budget", null, 20, 20, 20, 20);
        rejected("budget", full, 0, 0, 10, 9);
        open();
        assertEquals(full, claims.at("world", 9, 64, 9));
        assertNull(claims.at("world", 10, 64, 9));
        assertNull(claims.at("world", 20, 64, 20));
        balance(0);
        draw(full, 0, 0, 8, 9);
        ClaimSnapshot single = draw(null, 20, 20, 20, 20);
        assertEquals(full.id() + 1, single.id().longValue());
        balance(9);
    }

    @Test void adjacencyIsAllowedButEvenOneSharedColumnRejectsCreationAndResize() throws IOException
    {
        ClaimSnapshot original = draw(null, -2, -2, 2, 2);
        ClaimSnapshot neighbor = claims.drawRectangle(bob, false, "world", 3, 2, 5, 4, null, s -> reply = s);
        assertNotNull(neighbor, reply);
        rejected("overlap", null, 5, 4, 7, 6);
        rejected("overlap", original, -2, -2, 3, 2);
        open();
        assertEquals(original, claims.at("world", 2, 64, 2));
        assertEquals(neighbor, claims.at("world", 3, 64, 2));
        assertNull(claims.at("world", 3, 64, 1));
        balance(75);
    }

    @Test void shrinkingCannotCutThroughAChildOrTurnItIntoARoot() throws IOException
    {
        ClaimSnapshot parent = draw(null, -3, -3, 3, 3);
        command("sub", "1");
        ClaimSnapshot child = claims.at("world", 0, 64, 0);
        assertEquals(parent.id(), child.parentId());
        rejected("children", parent, -3, -3, 0, 3);
        rejected("shape", child, -1, -1, 2, 1);
        open();
        assertEquals(parent, claims.at("world", 3, 64, 3));
        assertEquals(child, claims.at("world", 1, 64, 0));
        balance(51);
    }

    @Test void staleWrongWorldAndUnauthorizedSelectionsCannotReplaceAClaim() throws IOException
    {
        ClaimSnapshot initial = draw(null, -1, -1, 1, 1);
        ClaimSnapshot current = draw(initial, -1, -1, 3, 1);
        rejected("owner", initial, -1, -1, 2, 1);
        assertNull(claims.drawRectangle(alice, false, "world_nether", -1, -1, 4, 1, current, s -> reply = s));
        command("trust", "Bob");
        assertTrue(claims.canBuild(bob, "world", 0, 64, 0));
        assertNull(claims.drawRectangle(bob, false, "world", -1, -1, 4, 1, current, s -> reply = s));
        assertNull(claims.drawRectangle(bob, true, "world", -1, -1, 4, 1, current, s -> reply = s));
        claims.quit(alice);
        rejected("identity", current, -1, -1, 4, 1);
        open();
        assertEquals(current, claims.at("world", 3, 64, 1));
        assertNull(claims.at("world_nether", 0, 64, 0));
        command("delete");
        rejected("owner", current, -1, -1, 4, 1);
        assertNull(claims.at("world", 0, 64, 0));
        balance(100);
    }

    @Test void selectedVolumesAndShapesCannotBeFlattenedIntoRectangles()
    {
        command("3d", "1", "4");
        ClaimSnapshot volume = claims.at("world", 0, 64, 0);
        rejected("shape", volume, -1, -1, 1, 1);
        assertNull(claims.at("world", 0, 68, 0));
        command("delete");
        command("shape", "0,0", "6,0", "6,2", "2,2", "2,5", "0,5");
        ClaimSnapshot shape = claims.at("world", 0, 64, 0);
        rejected("shape", shape, 0, 0, 6, 5);
        assertEquals(shape, claims.at("world", 1, 64, 4));
        assertNull(claims.at("world", 4, 64, 4));
    }

    @Test void administrativeCreationAndResizeRequirePermissionAndUseNoPersonalBlocks() throws IOException
    {
        claims.join(alice, "Alice", () -> true);
        assertTrue(claims.command(alice, true, "world", 0, 64, 0,
                new String[]{"adminmode"}, s -> reply = s, point -> {}));
        rejected("owner", null, 0, 0, 3, 4);
        ClaimSnapshot admin = claims.drawRectangle(alice, true, "world", 0, 0, 10, 10, null, s -> reply = s);
        assertNotNull(admin, reply);
        assertTrue(admin.adminClaim());
        ClaimSnapshot larger = claims.drawRectangle(alice, true, "world", 0, 0, 12, 10, admin, s -> reply = s);
        assertNotNull(larger, reply);
        assertTrue(larger.adminClaim());
        balance(100);
        open();
        assertFalse(claims.adminMode(alice));
        rejected("owner", larger, 0, 0, 2, 2);
        assertEquals(larger, claims.at("world", 12, 64, 10));
        balance(100);
    }
}
