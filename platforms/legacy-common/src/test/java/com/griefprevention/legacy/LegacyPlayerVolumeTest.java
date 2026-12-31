package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.protection.BlockPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class LegacyPlayerVolumeTest
{
    @TempDir Path data;
    private final UUID alice = LegacyClaims.nameId("Alice");
    private final UUID bob = LegacyClaims.nameId("Bob");
    private final AtomicBoolean permitted = new AtomicBoolean(true);
    private final List<String> replies = new ArrayList<>();
    private final List<BlockPoint> markers = new ArrayList<>();
    private LegacyClaims claims;
    private LegacyMessages messages;

    private void start(String... settings) throws IOException
    {
        LegacyClaims.checkIdentityMode(data, false);
        if (settings.length != 0)
        {
            String yaml = "GriefPrevention:\n  Claims:\n    " + String.join("\n    ", settings) + "\n";
            Files.write(data.resolve("config.yml"), yaml.getBytes(StandardCharsets.UTF_8));
        }
        claims = new LegacyClaims(data, 0, 127);
        messages = LegacyMessages.load(data);
        claims.commands.enableShovelModes();
        claims.join(alice, "Alice", () -> false, () -> true, permitted::get);
        claims.join(bob, "Bob");
    }

    private boolean run(UUID player, int y, String line)
    {
        replies.clear();
        markers.clear();
        String[] parts = line.split(" ");
        String[] args = claims.commands.resolve(parts[0], Arrays.copyOfRange(parts, 1, parts.length), 0, 0);
        assertNotNull(args, line);
        return claims.command(player, player.equals(alice), "world", 0, y, 0, args, replies::add, markers::add);
    }

    private boolean click(LegacySelection tool, int x, int y, int z)
    {
        return tool.click(claims, messages, alice, false, "world", new BlockPoint(x, y, z),
                replies::add, points -> {}, ignored -> {});
    }

    private void balance(UUID player, int expected)
    {
        assertTrue(run(player, 64, "claim blocks"));
        assertTrue(replies.toString().contains("up to " + expected + " more blocks"), replies::toString);
    }

    @Test void defaultOffCoversLegacyRadiusButLeavesRectanglesAvailable() throws IOException
    {
        start();
        assertTrue(claims.tools.allowBasicClaims);
        assertFalse(claims.tools.allow3DClaims);
        assertEquals(5, claims.tools.minimum3DClaimSize);
        assertEquals(0, claims.tools.maximum3DClaimHeight);
        assertTrue(new String(Files.readAllBytes(data.resolve("config.yml")), StandardCharsets.UTF_8)
                .contains("Use2DClaimBlockCostFor3DClaims: true"));
        for (String request : Arrays.asList("3dc", "claim mode basic3d", "claim 3d 2 5", "claim create 5 5 5"))
        {
            assertFalse(run(bob, 64, request), request);
            assertTrue(replies.get(0).contains("3D player claims are disabled"), replies::toString);
        }
        assertFalse(run(bob, 64, "claim create 5 5"));
        assertFalse(run(bob, 64, "claim create 4 25"));
        assertFalse(run(bob, 64, "claim create 10 11"));
        assertTrue(run(bob, 64, "claim create 5 20"));
        assertEquals(12, markers.size());
        ClaimSnapshot root = claims.at("world", 0, 0, 0);
        assertEquals(ClaimBounds.rectangle(-2, 0, -9, 2, 127, 10), root.bounds());
        assertFalse(root.threeDimensional());
        balance(bob, 0);
        start("Allow3DClaims: true");
        assertFalse(run(alice, 76, "claim create 5 5 5"));
    }

    @Test void requiredVolumesApplyToBareRadiusAndExactCommandsWithoutAnOptIn() throws IOException
    {
        start("AllowBasicClaims: false", "Maximum3DClaimHeight: 6");
        assertTrue(claims.tools.allow3DClaims);
        assertEquals(LegacyShovelMode.BASIC_3D, claims.shovelMode(bob));
        assertTrue(run(bob, 64, "claim"));
        ClaimSnapshot lower = claims.at("world", 0, 64, 0);
        assertTrue(lower.threeDimensional());
        assertEquals(ClaimBounds.rectangle(-4, 64, -4, 5, 68, 5), lower.bounds());
        balance(bob, 0);
        assertTrue(run(alice, 69, "claim 2"));
        assertEquals(ClaimBounds.rectangle(-2, 69, -2, 2, 73, 2), claims.at("world", 0, 69, 0).bounds());
        assertTrue(run(alice, 126, "claim create 5 6"));
        assertEquals(ClaimBounds.rectangle(-2, 123, -2, 2, 127, 3), claims.at("world", 0, 127, 0).bounds());
        assertNull(claims.at("world", 0, 122, 0));
        assertFalse(run(alice, 128, "claim 2"));
        assertFalse(run(alice, -1, "claim create 5 5"));
        assertFalse(run(alice, 80, "claim create 4 5"));
        assertTrue(replies.get(0).contains("at least 5"), replies::toString);
        balance(alice, 45);
    }

    @Test void requiredShovelRechecksPermissionAndEnforcesInclusiveCapInBothDirections() throws IOException
    {
        start("AllowBasicClaims: false", "Maximum3DClaimHeight: 6");
        assertEquals(LegacyShovelMode.BASIC_3D, claims.shovelMode(alice));
        for (String alias : Arrays.asList("basicclaims", "claim mode basic", "3dc"))
        {
            assertTrue(run(alice, 64, "adminclaims"));
            assertTrue(run(alice, 64, alias), replies::toString);
            assertEquals(LegacyShovelMode.BASIC_3D, claims.shovelMode(alice));
            assertEquals("§a" + messages.equipMode(claims.shovelMode(alice), false), replies.get(0));
            assertFalse(replies.get(0).contains("/basicclaims"));
        }
        for (String request : Arrays.asList("shapedclaims", "claim shape 0,0 9,0 9,9 0,9"))
        {
            assertFalse(run(alice, 64, request));
            assertTrue(replies.get(0).contains("Only 3D main claims"), replies::toString);
        }
        assertNull(claims.drawRectangle(alice, false, "world", 0, 0, 9, 9, null, replies::add));
        LegacySelection tool = new LegacySelection();
        assertFalse(click(tool, 2, 69, 2));
        permitted.set(false);
        assertFalse(run(alice, 64, "claim 2"));
        assertFalse(run(alice, 64, "claim create 5 5"));
        assertFalse(click(tool, -2, 64, -2));
        permitted.set(true);
        assertFalse(click(tool, -2, 63, -2));
        assertTrue(replies.toString().contains("at most 6 blocks tall"), replies::toString);
        assertTrue(click(tool, -2, 64, -2));
        assertFalse(click(tool, 2, 69, 2));
        assertFalse(click(tool, 2, 70, 2));
        assertTrue(click(tool, 2, 68, 2));
        assertTrue(run(alice, 64, "claim extend down 1"));
        for (String request : Arrays.asList("claim extend up 1", "claim extend down 1", "claim resize 2 7"))
        {
            assertFalse(run(alice, 64, request));
            assertTrue(replies.get(0).contains("at most 6 blocks tall"), replies::toString);
        }
        assertEquals(ClaimBounds.rectangle(-2, 63, -2, 2, 68, 2), claims.at("world", 0, 64, 0).bounds());
        balance(alice, 75);
    }

    @Test void implicitHeightUsesConfiguredMinimumAndVolumePricing() throws IOException
    {
        start("AllowBasicClaims: false", "Minimum3DClaimSize: 6", "Maximum3DClaimHeight: -1",
                "Use2DClaimBlockCostFor3DClaims: false", "InitialBlocks: 216");
        assertEquals(0, claims.tools.maximum3DClaimHeight);
        assertTrue(run(bob, 64, "claim create 6 6"));
        assertFalse(claims.canBuild(alice, "world", 0, 69, 0));
        assertTrue(claims.canBuild(alice, "world", 0, 70, 0));
        balance(bob, 0);
    }

    @Test void oldColumnsStayProtectedAndCanShrinkOrSubdivideButCannotGrowOrMerge() throws IOException
    {
        start("InitialBlocks: 500");
        assertTrue(run(bob, 64, "claim 6"));
        assertNotNull(claims.drawRectangle(bob, false, "world", 7, -6, 19, 6, null, replies::add));
        start("InitialBlocks: 500", "AllowBasicClaims: false", "Maximum3DClaimHeight: 6");
        assertFalse(claims.canBuild(alice, "world", 0, 0, 0));
        assertFalse(claims.canBuild(alice, "world", 0, 127, 0));
        for (String request : Arrays.asList("claim merge 7 -6", "claim extend west 1"))
        {
            assertFalse(run(bob, 64, request));
            assertTrue(replies.get(0).contains("Only 3D main claims"), replies::toString);
        }
        assertTrue(run(bob, 64, "claim resize 5"));
        assertTrue(run(bob, 64, "ct Alice"));
        assertTrue(claims.canUse(alice, "world", 0, 0, 0));
        assertTrue(run(bob, 64, "claim sub 1 10"));
        assertTrue(claims.at("world", 0, 73, 0).subdivision());
        assertTrue(run(bob, 64, "abandonclaim"));
        assertTrue(run(bob, 64, "abandonclaim"));
        assertTrue(claims.canBuild(alice, "world", 0, 0, 0));
    }

    @Test void maximumAloneLeavesBasicAndAdministrativeClaimsAndAllowsOversizeReductions() throws IOException
    {
        start("Allow3DClaims: true");
        assertTrue(run(bob, 64, "claim create 5 5 10"));
        start("Allow3DClaims: true", "Maximum3DClaimHeight: 6");
        assertFalse(claims.canBuild(alice, "world", 0, 73, 0));
        assertFalse(run(bob, 64, "claim extend west 1"));
        assertTrue(run(bob, 64, "claim resize 2 9"));
        assertTrue(run(bob, 64, "abandonclaim"));
        for (String command : Arrays.asList("claim 3d 2 7", "claim create 5 5 7"))
        {
            assertFalse(run(bob, 64, command));
            assertTrue(replies.get(0).contains("at most 6 blocks tall"), replies::toString);
        }
        assertTrue(run(bob, 64, "claim create 5 20"));
        assertTrue(run(bob, 64, "abandonclaim"));
        start("AllowBasicClaims: false", "Maximum3DClaimHeight: 6");
        assertTrue(run(alice, 64, "adminclaims"));
        assertTrue(run(alice, 64, "claim"));
        assertTrue(claims.at("world", 0, 0, 0).adminClaim());
        assertFalse(run(alice, 64, "aclaim makebasic"));
        assertTrue(run(alice, 64, "deleteclaim"));
        assertTrue(run(alice, 64, "claim 3d 2 9"));
        assertTrue(claims.at("world", 0, 72, 0).adminClaim());
        assertFalse(run(alice, 64, "aclaim makebasic"));
        balance(alice, 100);
    }

    @Test void personalDimensionsAreExactAndChargedEvenInAdminMode() throws IOException
    {
        start("Allow3DClaims: true");
        assertTrue(run(alice, 64, "adminclaims"));
        for (String dims : Arrays.asList("5 5 4", "5 4 5", "4 5 5"))
        {
            assertFalse(run(alice, 64, "claim create " + dims));
            assertTrue(replies.get(0).contains("3D claims must be at least 5"), replies::toString);
        }
        for (String dims : Arrays.asList("5 5 0", "0 5", "-5 10", "2147483647 100 5", "5 5 2147483647",
                "12 9 5", "5 5 5 5", "6 nope 5"))
            assertFalse(run(alice, 64, "claim create " + dims), dims);
        assertFalse(run(alice, 124, "claim create 5 5 5"));
        assertFalse(run(alice, -1, "claim create 5 5 5"));
        assertTrue(run(alice, 123, "claim create 5 5 5"));
        assertTrue(markers.contains(new BlockPoint(-2, 123, -2)));
        assertTrue(markers.contains(new BlockPoint(2, 127, 2)));
        ClaimSnapshot root = claims.at("world", 0, 127, 0);
        assertTrue(root.threeDimensional());
        assertFalse(root.subdivision());
        assertEquals(alice, root.ownerId());
        assertNull(claims.at("world", 0, 122, 0));
        balance(alice, 75);
    }

    @Test void volumePricingChecksShovelAndCommandsAndLeavesSubdivisionsFree() throws IOException
    {
        start("Allow3DClaims: true", "Use2DClaimBlockCostFor3DClaims: false");
        assertFalse(run(alice, 64, "claim create 5 5 5"));
        assertFalse(run(alice, 64, "claim 3d 2 5"));
        assertTrue(run(alice, 64, "3dc"));
        LegacySelection tool = new LegacySelection();
        assertFalse(click(tool, 2, 68, 2));
        assertFalse(click(tool, -2, 64, -2));
        assertNull(claims.at("world", 0, 64, 0));
        assertTrue(run(alice, 64, "acb Alice 50"));
        assertTrue(click(tool, -2, 64, -2), replies::toString);
        balance(alice, 25);
        assertFalse(run(alice, 64, "claim extend down 2"));
        assertTrue(run(alice, 64, "claim extend down 1"));
        balance(alice, 0);
        assertTrue(run(alice, 64, "claim sub 1 2"));
        balance(alice, 0);
        assertTrue(run(alice, 64, "claimslist"));
        assertTrue(replies.toString().contains("(-150 blocks)"), replies::toString);
        assertTrue(run(alice, 64, "abandonclaim"));
        assertTrue(run(alice, 64, "abandonclaim"));
        balance(alice, 150);
        assertTrue(run(bob, 64, "claim create 5 20"));
        balance(bob, 0);
    }

    @Test void switchingPricingRevaluesExistingClaimsAndAllowsShrinkingOverBudget() throws IOException
    {
        start("Allow3DClaims: true");
        assertTrue(run(bob, 64, "claim create 5 5 6"));
        balance(bob, 75);
        start("Allow3DClaims: true", "Use2DClaimBlockCostFor3DClaims: false");
        balance(bob, -50);
        assertFalse(run(bob, 64, "claim extend up 1"));
        assertTrue(run(bob, 64, "claim resize 2 5"));
        balance(bob, -25);
        assertFalse(claims.canBuild(alice, "world", 0, 68, 0));
        assertTrue(claims.canBuild(alice, "world", 0, 69, 0));
        start("Allow3DClaims: true", "Use2DClaimBlockCostFor3DClaims: true");
        balance(bob, 75);
        assertTrue(run(bob, 64, "abandonclaim"));
        balance(bob, 100);
    }

    @Test void administrativeVolumeIsFreeUntilRecipientCanPayForIt() throws IOException
    {
        start("Allow3DClaims: true", "Use2DClaimBlockCostFor3DClaims: false");
        assertTrue(run(alice, 64, "adminclaims"));
        assertTrue(run(alice, 64, "claim 3d 2 5"));
        balance(alice, 100);
        assertFalse(run(alice, 64, "transferclaim Bob"));
        assertFalse(run(alice, 64, "transferclaim Bob confirm"));
        assertTrue(claims.at("world", 0, 64, 0).adminClaim());
        assertTrue(run(alice, 64, "acb Bob 25"));
        assertFalse(run(alice, 64, "transferclaim Bob"));
        assertTrue(run(alice, 64, "transferclaim Bob confirm"), replies::toString);
        balance(bob, 0);
        balance(alice, 100);
    }

    @Test void stackedOwnersKeepIndependentTrustProtectionAndBalancesEvenWhenDisabled() throws IOException
    {
        start("Allow3DClaims: true");
        assertTrue(run(alice, 60, "claim create 5 5 5"));
        assertFalse(run(bob, 64, "claim create 5 5 5"));
        assertFalse(run(bob, 65, "claim create 10 10"));
        assertTrue(run(bob, 65, "claim create 5 5 5"));
        balance(alice, 75);
        balance(bob, 75);
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
        assertFalse(claims.canUse(alice, "world", 0, 65, 0));
        assertTrue(claims.canBuild(alice, "world", 0, 64, 0));
        assertTrue(claims.canBuild(bob, "world", 0, 65, 0));
        assertFalse(claims.canFlow("world", 0, 65, 0, 0, 64, 0));
        assertFalse(claims.piston("world", 0, 64, 0, true, 1, (x, y, z) -> true));
        assertFalse(claims.canExplode("world", 0, 69, 0));
        assertTrue(claims.canExplode("world", 0, 70, 0));
        assertFalse(run(alice, 62, "claim extend up 1"));
        assertFalse(run(alice, 62, "claim extend down -1"));
        assertTrue(run(alice, 62, "claim extend down 3"));
        balance(alice, 75);
        assertTrue(run(alice, 62, "ct Bob"));
        start("Allow3DClaims: false");
        assertEquals(alice, claims.at("world", 0, 57, 0).ownerId());
        assertEquals(bob, claims.at("world", 0, 65, 0).ownerId());
        assertFalse(run(alice, 62, "claim extend down 1"));
        assertTrue(claims.canUse(bob, "world", 0, 64, 0));
        assertTrue(run(alice, 62, "untrust Bob"));
        assertFalse(claims.canUse(bob, "world", 0, 64, 0));
        assertTrue(run(alice, 62, "abandonclaim"));
        balance(alice, 100);
        assertFalse(claims.canUse(alice, "world", 0, 65, 0));
        balance(bob, 75);
    }

    @Test void shovelAliasesUseInclusiveCornersAndRecheckPermissionOnCreationAndResize() throws IOException
    {
        start("Allow3DClaims: true");
        for (String alias : Arrays.asList("claim mode basic3d", "3dc", "3dbasicclaims", "3dclaims", "basicclaims3d"))
        {
            assertTrue(run(alice, 64, alias), alias);
            assertEquals(LegacyShovelMode.BASIC_3D, claims.shovelMode(alice));
            assertEquals("§a" + messages.equipMode(LegacyShovelMode.BASIC_3D), replies.get(0));
        }
        assertEquals(LegacyShovelMode.BASIC, claims.shovelMode(bob));
        assertTrue(claims.suggestions(alice, "claim", new String[]{"mode", "bas"}, false).contains("basic3d"));
        LegacySelection tool = new LegacySelection();
        assertFalse(click(tool, 2, 68, 2));
        assertTrue(replies.toString().contains("3D claim corner set"));
        assertFalse(click(tool, -2, 65, -2));
        permitted.set(false);
        assertFalse(click(tool, -2, 64, -2));
        assertFalse(run(alice, 64, "3dc"));
        assertFalse(run(alice, 64, "claim create 5 5 5"));
        assertFalse(run(alice, 64, "claim 3d 2 5"));
        assertNull(claims.at("world", 0, 64, 0));
        permitted.set(true);
        assertTrue(click(tool, -2, 64, -2), replies::toString);
        assertTrue(run(alice, 64, "ct Bob"));
        assertFalse(click(tool, 2, 68, 2));
        permitted.set(false);
        assertFalse(click(tool, 3, 69, 2));
        assertFalse(run(alice, 64, "claim extend up 2"));
        permitted.set(true);
        assertTrue(click(tool, 3, 69, 2), replies::toString);
        assertEquals(ClaimBounds.rectangle(-2, 64, -2, 3, 69, 2), claims.at("world", 0, 64, 0).bounds());
        assertTrue(claims.canUse(bob, "world", 3, 69, 2));
        balance(alice, 70);
        assertTrue(run(alice, 64, "claim mode 3d"));
        assertEquals(LegacyShovelMode.SUBDIVIDE_3D, claims.shovelMode(alice));
        assertTrue(run(alice, 64, "claim sub 1 2"));
        assertTrue(claims.at("world", 0, 64, 0).subdivision());
        assertFalse(claims.at("world", 0, 66, 0).subdivision());
    }

    @Test void customMinimumAppliesToOldAndNewCommandsWithoutChanging2DMinimum() throws IOException
    {
        start("Allow3DClaims: true", "Minimum3DClaimSize: 6");
        assertFalse(run(bob, 64, "claim 3d 2 6"));
        assertFalse(run(bob, 64, "claim create 6 6 5"));
        assertTrue(replies.get(0).contains("at least 6"));
        assertFalse(run(bob, 64, "claim create 6 6"));
        assertTrue(run(bob, 64, "claim create 6 6 6"));
        balance(bob, 64);
    }
}
