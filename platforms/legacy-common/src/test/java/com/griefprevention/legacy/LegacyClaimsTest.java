package com.griefprevention.legacy;

import com.griefprevention.protection.BlockPoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LegacyClaimsTest
{
    @TempDir Path root;
    private Path folder;
    private final UUID alice = LegacyClaims.nameId("Alice");
    private final UUID bob = LegacyClaims.nameId("Bob");
    private final List<BlockPoint> markers = new ArrayList<>();
    private final List<String> replies = new ArrayList<>();
    private LegacyClaims claims;

    // The boundary, balance and trust fixtures intentionally use tiny plots and subdivisions.
    // Seed once so restart and migration checks still read the actual persisted configuration.
    static void allowSmallPlots(Path folder) throws IOException
    {
        Path config = folder.resolve("config.yml");
        if (Files.notExists(config))
            Files.write(config, Arrays.asList("GriefPrevention:", "  Claims:",
                    "    Allow3DClaims: true", "    Minimum3DClaimSize: 1",
                    "    MinimumWidth: 1", "    MinimumArea: 1", "    ShapedMinimumArea: 1"));
    }

    @BeforeEach void open() throws IOException
    {
        folder = root.resolve("source");
        LegacyClaims.checkIdentityMode(folder, false);
        allowSmallPlots(folder);
        claims = new LegacyClaims(folder, 0, 127);
        claims.join(alice, "Alice");
        claims.join(bob, "Bob");
    }

    @Test void commandSuggestionsUseCurrentSessionNamesAndPermissions()
    {
        String[] target = {"kit", "b"};
        assertTrue(claims.suggestions(alice, "claim", target, false).isEmpty());
        assertEquals(java.util.Collections.singletonList("Bob"), claims.suggestions(alice, "claim", target, true));
        assertEquals(java.util.Collections.singletonList("Bob"), claims.suggestions(alice, "ct", new String[]{"b"}, false));
        assertEquals(java.util.Collections.singletonList("manager"),
                claims.suggestions(alice, "tr", new String[]{"Bob", "m"}, false));
        assertTrue(claims.suggestions(alice, "aclaim", new String[]{""}, false).isEmpty());
        assertTrue(claims.suggestions(alice, "claimant", new String[]{"kit", ""}, true).isEmpty());
        claims.quit(bob);
        assertTrue(claims.suggestions(alice, "claim", target, true).isEmpty());
        assertTrue(claims.suggestions(bob, "claim", new String[]{""}, true).isEmpty());
    }

    private boolean run(UUID actor, int x, int y, int z, String args)
    {
        return claims.command(actor, false, "world", x, y, z, args.split(" "), replies::add, markers::add);
    }

    private void ok(String args)
    {
        assertTrue(run(alice, 0, 64, 0, args), replies::toString);
    }

    private boolean command(UUID actor, String line)
    {
        return command(actor, false, line);
    }

    private boolean command(UUID actor, boolean staff, String line)
    {
        String[] parts = line.split(" ");
        String[] args = LegacyCommands.parse(parts[0], java.util.Arrays.copyOfRange(parts, 1, parts.length), 0, 0);
        assertNotNull(args, line);
        return claims.command(actor, staff, "world", 0, 64, 0, args, replies::add, markers::add);
    }

    @Test void administrativeCreationDoesNotLeaveTrustAfterStaffPermissionsAreRemoved() throws Exception
    {
        assertTrue(command(alice, true, "aclaim create 3"));
        assertTrue(command(alice, true, "containertrust Bob"));
        claims.quit(alice);
        open();
        assertFalse(claims.canBuild(alice, "world", 0, 64, 0));
        assertFalse(claims.canUse(alice, "world", 0, 64, 0));
        assertTrue(claims.canUse(bob, "world", 0, 64, 0));
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
    }

    @Test void paperCommandsReachTheSameClaimAndPermissionChecks()
    {
        assertFalse(LegacyCommands.names().contains("gp3d"));
        assertNull(LegacyCommands.parse("gp3d", new String[]{"show"}, 0, 0));
        assertNull(LegacyCommands.parse("claimant", new String[0], 0, 0));
        assertTrue(command(alice, "claim 3d 2 5"));
        assertFalse(claims.claimed("world", 0, 69, 0));
        assertFalse(command(bob, "trust Bob"));
        assertFalse(command(bob, "aclaim create"));
        assertTrue(command(alice, "ct Bob"));
        assertTrue(claims.canUse(bob, "world", 0, 64, 0));
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
        assertFalse(command(alice, "containertrust Bob build"));
        assertFalse(command(bob, "trustlist"));
        assertEquals("§cYou don't have Alice's permission to manage permissions here.", replies.get(replies.size() - 1));
        replies.clear();
        assertTrue(command(alice, "claim trustlist"));
        assertEquals(Arrays.asList("§bExplicit permissions here:", "§6>", "§e>", "§a>Bob ", "§9>",
                "§6Manage §eBuild §aContainers §9Access"), replies);
        replies.clear();
        assertTrue(command(alice, "claimslist"));
        assertEquals(Arrays.asList("§e100 blocks from play + 0 bonus = 100 total.", "§eClaims:",
                "§eworld: x-2, z-2(-25 blocks)", "§e = 75 blocks left to spend"), replies);
        assertTrue(command(alice, "claim untrust Bob"));
        assertFalse(claims.canUse(bob, "world", 0, 64, 0));
        assertFalse(command(bob, "unclaim"));
        assertFalse(command(alice, "claim abandon all"));
        assertTrue(command(alice, "abandonclaim"));
        assertTrue(command(alice, "claim create 4"));
        assertTrue(command(bob, "CLAIM SHOW"));
        assertEquals("§bThat block has been claimed by Alice.", replies.get(replies.size() - 1));
        assertEquals(12, markers.size());
    }

    @Test void ignoreIsARevocableSessionPermissionAndNeverGivesManagementRights()
    {
        ok("claim");
        boolean[] allowed = {false};
        claims.join(bob, "Bob", () -> allowed[0]);
        assertFalse(command(bob, "ic"));
        assertFalse(command(bob, true, "ignoreclaims"));
        allowed[0] = true;
        assertFalse(command(bob, "aclaim ignore"));
        assertTrue(command(bob, true, "aclaim ignore"));
        assertTrue(claims.canBuild(bob, "world", 0, 64, 0));
        assertTrue(claims.canUse(bob, "world", 0, 64, 0));
        assertFalse(claims.canUseWithoutStaff(bob, "world", 0, 64, 0));
        assertTrue(claims.canUseWithoutStaff(alice, "world", 0, 64, 0));
        assertFalse(claims.canBuild(null, "world", 0, 64, 0));
        assertFalse(command(bob, true, "trust Bob"));
        assertFalse(command(bob, true, "claim resize 2"));
        assertFalse(command(bob, true, "abandonclaim"));
        allowed[0] = false;
        assertFalse(claims.canUse(bob, "world", 0, 64, 0));
        assertTrue(claims.recheckIgnoring());
        assertFalse(claims.recheckIgnoring());
        allowed[0] = true;
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
        assertTrue(command(bob, true, "ignoreclaims"));
        claims.join(bob, "Bob", () -> true);
        assertFalse(claims.canUse(bob, "world", 0, 64, 0));
        assertTrue(command(bob, true, "ic"));
        claims.quit(bob);
        assertFalse(claims.canUse(bob, "world", 0, 64, 0));
    }

    @Test void staffBalancesPreserveAddonDataAndRejectAmbiguousOrOverflowingAdjustments() throws Exception
    {
        ok("claim 1");
        Path file = folder.resolve("PlayerData").resolve(alice.toString());
        Files.createDirectories(file.getParent());
        Files.write(file, "old\r\n100\r\n5\r\nfalse\r\nextra\r\n".getBytes("UTF-8"));
        assertFalse(command(bob, "claimslist Alice"));
        assertFalse(command(bob, "adjustbonusclaimblocks Alice 2"));
        assertFalse(command(bob, "aclaim blocks accrued Alice 3"));
        assertTrue(command(bob, true, "acb Alice -2"));
        assertTrue(command(bob, true, "aclaim blocks accrued Alice 21"));
        assertFalse(command(bob, true, "scb Alice -1"));
        assertFalse(command(bob, true, "aclaim blocks bonus Alice 2147483647"));
        assertFalse(command(bob, true, "adjustbonusclaimblocks Alice 2147483640"));
        assertFalse(command(bob, true, "adjustbonusclaimblocks alice 5"));
        assertFalse(command(bob, true, "setaccruedclaimblocks Alice 30 extra"));
        assertFalse(command(bob, true, "claim blocks bonus Alice 123"));
        assertEquals("old\r\n21\r\n3\r\nfalse\r\nextra\r\n", new String(Files.readAllBytes(file), "UTF-8"));
        open();
        replies.clear();
        assertTrue(command(bob, true, "claim list Alice"));
        assertEquals(Arrays.asList("§e21 blocks from play + 3 bonus = 24 total.", "§eClaims:",
                "§eworld: x-1, z-1(-9 blocks)", "§e = 15 blocks left to spend"), replies);
        claims.join(UUID.randomUUID(), "Alice");
        assertFalse(command(bob, true, "scb Alice 1"));
    }

    @Test void staffModeIsTemporaryAndDeleteOnlyRemovesTheSelectedLeaf() throws Exception
    {
        boolean[] admin = {true};
        claims.join(alice, "Alice", () -> false, () -> admin[0]);
        assertFalse(command(bob, "adminclaims"));
        assertTrue(command(alice, true, "ac"));
        assertTrue(command(alice, true, "claim 3d 3 5"));
        assertTrue(command(alice, true, "bc"));
        assertFalse(command(bob, "adminclaimslist"));
        replies.clear();
        assertTrue(command(alice, true, "aclaim list"));
        assertEquals(Arrays.asList("§eClaims:", "§eworld: x-3, z-3"), replies);
        assertTrue(claims.canUse(alice, "world", 0, 64, 0));
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
        admin[0] = false;
        assertTrue(claims.recheckIgnoring());
        assertFalse(claims.canUse(alice, "world", 0, 64, 0));
        assertFalse(command(alice, "deleteclaim"));
        assertFalse(command(bob, true, "aclaim delete all"));
        assertTrue(command(bob, true, "deleteclaim"));
        ok("claim 4");
        ok("sub 2");
        assertFalse(claims.command(bob, true, "world", 4, 64, 0,
                new String[]{"staffdelete"}, replies::add, markers::add));
        assertTrue(command(bob, true, "aclaim delete"));
        open();
        assertTrue(claims.canBuild(alice, "world", 0, 64, 0));
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
    }

    @Test void conversionsAndConfirmedTransfersRecheckOwnershipTrustAndTheNewOwnersBudget() throws Exception
    {
        ok("claim 4");
        ok("sub 1");
        assertFalse(command(bob, true, "makeadmin"));
        ok("delete");
        UUID guest = LegacyClaims.nameId("Guest");
        claims.join(guest, "Guest");
        ok("trust Guest container");
        assertFalse(command(alice, "makeadmin"));
        assertTrue(command(bob, true, "aclaim makeadmin"));
        assertFalse(claims.canUse(alice, "world", 0, 64, 0));
        assertTrue(claims.canUse(guest, "world", 0, 64, 0));
        assertTrue(command(bob, true, "makebasic"));
        assertTrue(claims.canBuild(bob, "world", 0, 64, 0));
        assertFalse(command(bob, "giveclaim Alice confirm"));
        assertFalse(command(bob, true, "transferclaim Alice confirm"));
        assertFalse(command(bob, true, "transferclaim Alice"));
        assertFalse(command(bob, true, "transferclaim Guest confirm"));
        assertTrue(command(bob, true, "scb Alice 5"));
        assertFalse(command(bob, true, "transferclaim Alice"));
        assertFalse(command(bob, true, "transferclaim Alice confirm"));
        assertTrue(claims.canBuild(bob, "world", 0, 64, 0));
        assertTrue(command(bob, true, "scb Alice 100"));
        assertFalse(command(bob, true, "transferclaim Alice"));
        assertTrue(command(bob, true, "aclaim transfer Alice confirm"));
        open();
        assertTrue(claims.canBuild(alice, "world", 0, 64, 0));
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
        assertTrue(claims.canUse(guest, "world", 0, 64, 0));
        assertTrue(command(alice, "claim blocks"));
        assertEquals("§eYou may claim up to 19 more blocks.", replies.get(replies.size() - 1));
    }

    @Test void showMarksFourCornersAndOnlyTheirTwoAdjacentNibs()
    {
        ok("claim 4");
        ok("show");
        assertEquals(12, markers.size());
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++)
                assertEquals(Math.abs(x) + Math.abs(z) >= 7, markers.contains(new BlockPoint(x, 63, z)));
    }

    @Test void nearbyOnlyIncludesLocalRootsAndUsesThePlayersVerticalRange()
    {
        ok("claim 2");
        ok("sub 1");
        assertTrue(run(alice, 15, 80, 0, "3d 1 1"));
        assertTrue(run(alice, 23, 81, 0, "3d 1 1"));
        assertTrue(run(alice, 151, 64, 0, "claim 1"));
        assertTrue(run(alice, 154, 64, 0, "claim 1"));
        assertTrue(claims.nearby("world_nether", 0, 64, 0, 150).isEmpty());
        assertEquals(3, claims.nearby("world", 0, 64, 0, 150).size());
        assertEquals(0L, claims.nearby("world", 0, 64, 0, 150).get(0).id());
        assertEquals(2L, claims.nearby("world", 0, 64, 0, 150).get(1).id());
        assertEquals(4L, claims.nearby("world", 0, 64, 0, 150).get(2).id());
        assertEquals(alice, claims.ownerOf(claims.at("world", 0, 64, 0)));
        assertEquals(1, claims.nearby("world", 0, 63, 0, 149).size());
    }

    @Test void shortSubdivisionEdgesCoalesceNibsWithoutReplacingGlowstone()
    {
        assertTrue(command(alice, "claim"));
        assertTrue(command(alice, "claim sub 1"));
        Map<BlockPoint, Integer> blocks = new HashMap<>();
        assertTrue(claims.commandWithMarkers(bob, false, "world", 0, 64, 0, new String[]{"show"},
                replies::add, (point, marker) -> assertNull(blocks.put(point, marker.blockId(89))), null));
        assertEquals(8, blocks.size());
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++)
                if (x != 0 || z != 0)
                    assertEquals(x == 0 || z == 0 ? 41 : 89, blocks.get(new BlockPoint(x, 63, z)));
    }

    @Test void directionalExtensionAndExplicitPvpSettingsUseTheSameClaim()
    {
        assertTrue(command(alice, "create 2"));
        String[] diagonal = LegacyCommands.parse("expandclaim", new String[]{"1"}, -45, 0);
        assertTrue(claims.command(alice, false, "world", 0, 64, 0, diagonal, replies::add, markers::add));
        assertTrue(claims.claimed("world", 3, 64, 3));
        assertFalse(claims.claimed("world", -3, 64, -3));
        assertTrue(command(alice, "claim expand -1"));
        assertFalse(claims.claimed("world", 3, 64, 3));
        assertTrue(claims.claimed("world", 3, 64, 2));
        assertTrue(command(alice, "claimpvp off"));
        assertTrue(command(alice, "claim pvp false"));
        assertFalse(command(bob, "claimpvp on"));
        assertFalse(command(alice, "claim pvp invalid"));
        assertFalse(claims.canPvp("world", 3, 64, 2));
        assertTrue(command(alice, "claimpvp true"));
        assertTrue(claims.canPvp("world", 3, 64, 2));
    }

    @Test void showFindsTheLocalFloorAboveAndBelowFootLevelWithoutClimbingThroughACaveCeiling()
    {
        ok("claim 4");
        assertTrue(claims.command(alice, false, "world", 0, 64, 0, new String[]{"show"},
                replies::add, markers::add, (x, y, z) -> y <= 63 + x || y >= 75));
        assertEquals(12, markers.size());
        for (BlockPoint p : markers) assertEquals(63 + p.x(), p.y());
    }

    @Test void aSingleLayerPlatformIsVisibleFromBothTheClickedBlockAndThePlayersFeet()
    {
        ok("claim 4");
        for (int y : new int[]{63, 64})
        {
            markers.clear();
            assertTrue(claims.command(alice, false, "world", 0, y, 0, new String[]{"show"},
                    replies::add, markers::add, (x, h, z) -> h == 63 || h == 60 || h == 70));
            assertEquals(12, markers.size());
            for (BlockPoint p : markers) assertEquals(63, p.y());
        }
    }

    @Test void largeRectanglesStillUseTwelveMarkers()
    {
        assertTrue(claims.command(alice, true, "world", 0, 64, 0,
                new String[]{"admin", "511"}, replies::add, markers::add));
        ok("show");
        assertEquals(12, markers.size());
        for (int sign : new int[]{-1, 1})
        {
            assertTrue(markers.contains(new BlockPoint(sign * 511, 63, -511)));
            assertTrue(markers.contains(new BlockPoint(sign * 511, 63, 511)));
            assertTrue(markers.stream().anyMatch(p -> p.x() == sign * 511 && Math.abs(p.z()) == 510));
            assertTrue(markers.stream().anyMatch(p -> p.z() == sign * 511 && Math.abs(p.x()) == 510));
        }
    }

    @Test void aOneBlockClaimNeverScansPastWorldHeightOrShowsAnEmptyColumn()
    {
        ok("claim 0");
        LegacySurface terrain = (x, y, z) -> {
            assertTrue(y >= 0 && y <= 127);
            return y == 0 || y >= 126;
        };
        for (int y : new int[]{0, 64, 127})
            assertTrue(claims.command(alice, false, "world", 0, y, 0, new String[]{"show"},
                    replies::add, markers::add, terrain));
        assertEquals(2, markers.size());
        assertEquals(new BlockPoint(0, 0, 0), markers.get(0));
        assertEquals(new BlockPoint(0, 127, 0), markers.get(1));
    }

    @Test void aSingleLayerVolumeKeepsItsExactHeightAndDoesNotQueryTerrain()
    {
        ok("3d 2 1");
        assertTrue(claims.command(alice, false, "world", 0, 64, 0, new String[]{"show"},
                replies::add, markers::add, (x, y, z) -> fail("3D preview queried terrain")));
        assertEquals(16, markers.size());
        for (BlockPoint p : markers) assertEquals(64, p.y());
    }

    @Test void verifiedIdentityIsNeverAssumedFromNames() throws Exception
    {
        assertNotEquals(alice, LegacyClaims.nameId("ALICE"));
        assertNotEquals(alice, UUID.nameUUIDFromBytes("OfflinePlayer:Alice".getBytes("UTF-8")));
        assertThrows(IllegalArgumentException.class, () -> LegacyClaims.nameId("../Alice"));
        assertThrows(IOException.class, () -> LegacyClaims.checkIdentityMode(folder, true));
        ok("claim");
        assertFalse(run(alice, 0, 64, 0, "trust bob"));
        claims.join(UUID.randomUUID(), "Bob");
        assertFalse(run(alice, 0, 64, 0, "trust Bob"));
        Files.delete(folder.resolve("identity.mode"));
        assertThrows(IOException.class, () -> LegacyClaims.checkIdentityMode(folder, false));
    }

    @Test void platformBoundaryCheckRunsAfterValidationAndBeforeCommit() throws Exception
    {
        List<Integer> areas = new ArrayList<>();
        claims = new LegacyClaims(folder, 0, 127, null, proposed -> {
            areas.add(proposed.bounds().area());
            return proposed.bounds().area() == 25 ? null : "Disconnect the hopper first.";
        });
        claims.join(alice, "Alice");
        claims.join(bob, "Bob");
        assertFalse(run(alice, 0, 64, 0, "claim 20")); // exceeds the balance
        assertTrue(areas.isEmpty());
        assertFalse(run(alice, 0, 64, 0, "claim 3"));
        assertEquals("Disconnect the hopper first.", replies.get(replies.size() - 1));
        assertNull(claims.at("world", 0, 64, 0));
        assertTrue(markers.isEmpty());
        ok("claim 2");
        ok("trust Bob container");
        assertFalse(run(bob, 0, 64, 0, "extend west 1"));
        assertEquals(Arrays.asList(49, 25), areas);
        assertFalse(run(alice, 0, 64, 0, "extend west 1"));
        assertEquals(Arrays.asList(49, 25, 30), areas);
        open();
        assertTrue(claims.canUse(bob, "world", -2, 64, 0));
        assertFalse(claims.claimed("world", -3, 64, 0));
        assertEquals(25, claims.at("world", 0, 64, 0).bounds().area());
    }

    @Test void trustIsLiveAndSurvivesRestart() throws Exception
    {
        ok("claim");
        assertFalse(claims.canBuild(bob, "world", 4, 127, 4));
        assertTrue(claims.canBuild(bob, "world", 5, 64, 4));
        assertTrue(claims.canBuild(bob, "world_nether", 4, 64, 4));
        ok("trust Bob access");
        assertTrue(claims.canAccess(bob, "world", 0, 64, 0));
        assertFalse(claims.canUse(bob, "world", 0, 64, 0));
        ok("trust Bob container");
        open();
        assertTrue(claims.canUse(bob, "world", 0, 64, 0));
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
        ok("trust Bob manage");
        assertTrue(claims.canBuild(bob, "world", 0, 64, 0));
        assertFalse(run(bob, 0, 64, 0, "delete"));
        assertFalse(run(bob, 0, 64, 0, "trust Bob manage"));
        claims.quit(bob);
        ok("untrust " + bob);
        open();
        assertFalse(claims.canAccess(bob, "world", 0, 64, 0));
        ok("resize 2");
        ok("extend west 2");
        assertTrue(claims.claimed("world", -4, 0, 0));
        assertFalse(claims.claimed("world", 3, 0, 0));
        ok("delete");
        open();
        assertFalse(claims.claimed("world", 0, 64, 0));
    }

    @Test void subdivisionsRespectParentAndStackedHeights() throws Exception
    {
        ok("claim");
        ok("trust Bob");
        ok("sub 3 6");
        assertTrue(claims.canBuild(bob, "world", 0, 65, 0));
        ok("sub 1 3");
        open();
        assertFalse(claims.canBuild(bob, "world", 0, 66, 0));
        assertTrue(claims.canBuild(bob, "world", 0, 67, 0));
        assertFalse(run(alice, 0, 64, 0, "resize 4"));
        assertFalse(run(alice, 4, 64, 0, "delete"));
        assertFalse(claims.canFlow("world", 0, 67, 0, 0, 66, 0));
        ok("show");
        assertEquals(20, markers.size()); // two 8-block rims, plus the four vertical edges
        assertTrue(markers.contains(new BlockPoint(-1, 66, -1)));
        assertTrue(markers.contains(new BlockPoint(1, 65, -1)));
        assertFalse(markers.contains(new BlockPoint(1, 65, 0)));
    }

    @Test void revokingInheritedTrustAndTogglingPvpAreLocalAndDurable() throws Exception
    {
        ok("claim");
        ok("trust Bob");
        ok("pvp");
        ok("sub 2");
        assertFalse(claims.canPvp("world", 0, 64, 0));
        ok("restrict");
        assertFalse(claims.canAccess(bob, "world", 0, 64, 0));
        ok("restrict");
        assertTrue(claims.canBuild(bob, "world", 0, 64, 0));
        ok("untrust Bob");
        ok("pvp");
        open();
        assertFalse(claims.canAccess(bob, "world", 0, 64, 0));
        assertTrue(claims.canBuild(bob, "world", 4, 64, 0));
        assertTrue(claims.canPvp("world", 0, 64, 0));
        assertFalse(claims.canPvp("world", 4, 64, 0));
        ok("trust Bob container");
        assertTrue(claims.canUse(bob, "world", 0, 64, 0));
        assertFalse(claims.canBuild(bob, "world", 0, 64, 0));
    }

    @Test void importedStaffSpaceCannotBeEditedByParentOwner() throws Exception
    {
        ok("claim");
        ok("sub 2");
        ok("trust Bob");
        Path tree = folder.resolve("ClaimData/0.yml");
        List<String> lines = Files.readAllLines(tree);
        int parent = lines.indexOf("    Parent Claim ID: 0");
        assertTrue(parent >= 0, lines::toString);
        lines.add(parent, "    Admin Subdivision: true");
        Files.write(tree, lines);
        open();
        assertFalse(run(alice, 0, 64, 0, "delete"));
        assertFalse(run(alice, 0, 64, 0, "trust Bob manage"));
        assertFalse(run(alice, 0, 64, 0, "sub 1"));
        assertTrue(run(alice, 4, 64, 0, "untrust Bob"));
        open();
        assertTrue(claims.canBuild(bob, "world", 0, 64, 0));
        assertTrue(claims.command(bob, true, "world", 0, 64, 0, new String[]{"delete"}, replies::add, markers::add));
    }

    @Test void altitudeAndAccounting() throws Exception
    {
        ok("3d 3 2");
        assertFalse(claims.claimed("world", 0, 63, 0));
        assertTrue(claims.claimed("world", 0, 65, 0));
        assertFalse(run(alice, 0, 65, 0, "3d 3 2"));
        assertTrue(run(alice, 0, 66, 0, "3d 3 2"));
        assertFalse(run(alice, 0, 127, 0, "3d 0 2"));
        assertFalse(run(alice, 0, 70, 0, "3d 1 2"));
        for (int i = 0; i < 10; i++) claims.accrue(alice);
        open();
        assertTrue(run(alice, 0, 70, 0, "3d 1 2"));
        assertFalse(run(alice, 0, 70, 0, "extend up 200"));
        assertFalse(run(alice, 0, 70, 0, "resize 2147483647"));
    }

    @Test void concaveGeometryAndContainment() throws Exception
    {
        ok("shape 0,0 8,0 8,3 3,3 3,8 0,8");
        ok("subshape 0,0 6,0 6,1 1,1 1,6 0,6");
        ok("show");
        assertEquals(14, markers.size());
        assertTrue(markers.contains(new BlockPoint(1, 63, 5)));
        assertFalse(markers.contains(new BlockPoint(1, 63, 4)));
        assertFalse(markers.contains(new BlockPoint(6, 63, 4)));
        open();
        assertTrue(claims.claimed("world", 1, 64, 7));
        assertFalse(claims.claimed("world", 7, 64, 7));
        assertFalse(run(alice, 2, 64, 2, "sub 2"));
        assertFalse(run(alice, 0, 64, 0, "shape 0,0 2147483647,0 2,2 0,2"));
        assertFalse(run(alice, 0, 64, 0, "shape 0,0 0,1 3,2 3,0"));
    }

    @Test void boundaryChecksAndAdministrativeTrust() throws Exception
    {
        assertFalse(run(bob, 0, 64, 0, "admin"));
        claims.join(alice, "Alice", () -> true);
        assertTrue(claims.command(alice, true, "world", 0, 64, 0, new String[]{"admin"}, replies::add, markers::add));
        assertTrue(claims.canBuild(alice, "world", 0, 64, 0));
        assertFalse(claims.canBuild(null, "world", 0, 64, 0));
        assertFalse(claims.canExplode("world", 0, 64, 0));
        assertFalse(claims.canFlow("world", 5, 64, 0, 4, 64, 0));
        assertTrue(claims.canFlow("world", 4, 64, 0, 5, 64, 0));
        assertFalse(claims.canCross("world", 4, 64, 0, 5, 64, 0));
        assertTrue(claims.canCross("world", 3, 64, 0, 4, 64, 0));
        assertFalse(run(alice, 0, 64, 0, "delete"));
    }

    @Test void mergeCannotTakeAnAdjacentClaimOrLoseTrust() throws Exception
    {
        ok("claim 1");
        assertTrue(run(bob, 3, 64, 0, "claim 1"));
        assertFalse(run(alice, 0, 64, 0, "merge 1"));
        assertTrue(run(bob, 3, 64, 0, "delete"));
        assertTrue(run(alice, 3, 64, 0, "claim 1"));
        ok("trust Bob");
        assertFalse(run(alice, 0, 64, 0, "merge 2"));
        ok("untrust Bob");
        ok("merge 2");
        ok("pvp");
        open();
        assertFalse(claims.canPvp("world", 4, 64, 0));
        ok("delete");
        assertFalse(claims.claimed("world", 4, 64, 0));
    }

    @Test void malformedStoreDoesNotStartUnprotected() throws IOException
    {
        Files.write(folder.resolve("ClaimData/4.yml"), new byte[]{'!'});
        assertThrows(IllegalStateException.class, this::open);
    }

    @Test void migrationPreservesNestedPermissionsAndBalancesAcrossAccountRenames() throws Exception
    {
        ok("claim");
        ok("trust Bob");
        ok("sub 3 6");
        ok("untrust Bob");
        ok("sub 1 2");
        ok("trust Bob container");
        for (int i = 0; i < 10; i++) claims.accrue(alice);
        ok("blocks");
        String balance = replies.get(replies.size() - 1);
        UUID owner = UUID.randomUUID(), guest = UUID.randomUUID(), namesake = UUID.randomUUID();
        Path mapping = root.resolve("verified.txt");
        Path target = root.resolve("export");
        Path receipts = Files.createDirectories(folder.resolve("ClaimKitData"));
        Files.write(receipts.resolve(alice.toString()), java.util.Collections.singleton("1234567890"));
        Files.write(mapping, java.util.Arrays.asList("Alice=" + owner, "Bob=" + guest));
        IdentityMigration.main(new String[]{folder.toString(), target.toString(), mapping.toString()});

        LegacyClaims.checkIdentityMode(target, true);
        assertArrayEquals(Files.readAllBytes(receipts.resolve(alice.toString())),
                Files.readAllBytes(target.resolve("ClaimKitData").resolve(owner.toString())));
        assertFalse(Files.exists(target.resolve("ClaimKitData").resolve(alice.toString())));
        claims = new LegacyClaims(target, 0, 127);
        claims.join(owner, "RenamedOwner");
        claims.join(guest, "RenamedGuest");
        claims.join(namesake, "Alice");
        assertTrue(run(owner, 0, 64, 0, "blocks"));
        assertEquals(balance, replies.get(replies.size() - 1));
        assertTrue(claims.canBuild(guest, "world", 0, 70, 0));
        assertFalse(claims.canAccess(guest, "world", 0, 66, 0));
        assertTrue(claims.canUse(guest, "world", 0, 65, 0));
        assertFalse(claims.canBuild(guest, "world", 0, 65, 0));
        assertFalse(claims.canUse(bob, "world", 0, 65, 0));
        assertFalse(claims.canBuild(namesake, "world", 0, 70, 0));
        assertFalse(run(namesake, 0, 64, 0, "delete"));
        assertTrue(run(owner, 0, 64, 0, "untrust RenamedGuest"));
        claims = new LegacyClaims(target, 0, 127);
        assertFalse(claims.canUse(guest, "world", 0, 65, 0));
        assertTrue(claims.canBuild(guest, "world", 0, 70, 0));
    }

    @Test void migrationRequiresCompleteVerifiedMappingsWithoutChangingSource() throws Exception
    {
        ok("claim");
        ok("trust Bob manage");
        for (int i = 0; i < 10; i++) claims.accrue(alice);
        Path player = folder.resolve("PlayerData").resolve(alice.toString());
        byte[] original = Files.readAllBytes(player);
        UUID aliceProfile = UUID.randomUUID(), bobProfile = UUID.randomUUID();
        Path target = root.resolve("export");
        Path mapping = root.resolve("verified.txt");
        String[] args = {folder.toString(), target.toString(), mapping.toString()};
        Files.write(mapping, java.util.Arrays.asList("Alice=" + aliceProfile));
        assertThrows(IOException.class, () -> IdentityMigration.main(args));
        assertFalse(Files.exists(target));
        Files.write(mapping, java.util.Arrays.asList("Alice=" + aliceProfile, "Bob=" + aliceProfile));
        assertThrows(IOException.class, () -> IdentityMigration.main(args));
        Files.write(mapping, java.util.Arrays.asList("Alice=" + aliceProfile, "Bob=" + bobProfile));
        IdentityMigration.main(args);
        assertThrows(IOException.class, () -> IdentityMigration.main(args));
        LegacyClaims.checkIdentityMode(target, true);
        LegacyClaims result = new LegacyClaims(target, 0, 127);
        assertTrue(result.canBuild(aliceProfile, "world", 0, 64, 0));
        assertTrue(result.canBuild(bobProfile, "world", 0, 64, 0));
        assertFalse(result.canBuild(alice, "world", 0, 64, 0));
        assertFalse(result.canBuild(bob, "world", 0, 64, 0));
        assertArrayEquals(original, Files.readAllBytes(target.resolve("PlayerData").resolve(aliceProfile.toString())));
        assertArrayEquals(original, Files.readAllBytes(player));
        open();
        assertTrue(claims.canBuild(alice, "world", 0, 64, 0));
    }
}
