package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimTrustLevel;
import com.griefprevention.claims.ClaimTrustSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LegacyChatTest
{
    private static final String HEADER = "§bExplicit permissions here:";
    private static final String LEGEND = "§6Manage §eBuild §aContainers §9Access";
    private static final String RESTRICTED = "§cThis subclaim does not inherit permissions from the parent";
    @TempDir Path folder;
    private final UUID owner = LegacyClaims.nameId("Owner");
    private final UUID guest = LegacyClaims.nameId("Guest");
    private LegacyClaims claims;
    private final List<String> replies = new ArrayList<>();

    @BeforeEach void open() throws IOException
    {
        LegacyClaims.checkIdentityMode(folder, false);
        LegacyClaimsTest.allowSmallPlots(folder);
        claims = new LegacyClaims(folder, 0, 255);
        claims.join(owner, "Owner");
        claims.join(guest, "Guest");
    }

    private boolean run(UUID actor, int x, String command)
    {
        replies.clear();
        String[] parts = command.split(" ");
        String[] args = claims.commands.resolve(parts[0], Arrays.copyOfRange(parts, 1, parts.length), 0, 0);
        boolean result = claims.command(actor, false, "world", x, 64, 0, args, replies::add, ignored -> {});
        for (String reply : replies) assertFalse(reply.matches("(?i).*claim *# *[0-9]+.*"), reply);
        return result;
    }

    private void ok(String command)
    {
        assertTrue(run(owner, 0, command), replies::toString);
    }

    @Test void trustTracksDirectInheritedAndRevokedPermissionsWithoutChangingThem()
    {
        assertFalse(run(owner, 0, "trustlist"));
        assertEquals(Collections.singletonList("§cStand inside the claim you're curious about."), replies);
        ok("claim 4");
        ok("trustlist");
        assertEquals(Arrays.asList(HEADER, "§6>", "§e>", "§a>", "§9>", LEGEND), replies);
        ok("managetrust Guest");
        ok("trust Guest");
        ok("claim sub 3");
        assertTrue(run(guest, 0, "claim trustlist"));
        assertEquals(Arrays.asList(HEADER, "§6>Guest ", "§e>Guest ", "§a>", "§9>", LEGEND), replies);
        ok("trust Guest");
        ok("trustlist");
        assertEquals("§e>Guest ", replies.get(2));
        ok("restrictsubclaim");
        ok("trustlist");
        assertEquals(Arrays.asList(HEADER, "§6>", "§e>Guest ", "§a>", "§9>", LEGEND, RESTRICTED), replies);
        assertFalse(run(guest, 0, "trustlist"));
        assertEquals(Collections.singletonList("§cYou don't have Owner's permission to manage permissions here."), replies);
        ok("restrictsubclaim");
        ok("untrust Guest");
        ok("trustlist");
        assertEquals(Arrays.asList(HEADER, "§6>", "§e>", "§a>", "§9>", LEGEND), replies);
        assertFalse(claims.canUse(guest, "world", 0, 64, 0));
        assertTrue(claims.canBuild(guest, "world", 4, 64, 0));
        ok("claim sub 1");
        ok("trustlist");
        assertEquals(Arrays.asList(HEADER, "§6>", "§e>", "§a>", "§9>", LEGEND, RESTRICTED), replies);
    }

    @Test void onlyTheOwnerCanRevokeAnInheritedManager() throws IOException
    {
        UUID helper = LegacyClaims.nameId("Helper");
        claims.join(helper, "Helper");
        ok("claim 4");
        ok("managetrust Guest");
        ok("managetrust Helper");
        ok("claim sub 2");
        assertFalse(run(helper, 0, "untrust Guest"));
        assertEquals(Collections.singletonList("§cOnly the claim owner can demote a manager."), replies);
        assertTrue(claims.canBuild(guest, "world", 0, 64, 0));
        assertTrue(run(guest, 0, "trustlist"));

        ok("untrust Guest");
        open();
        assertFalse(run(guest, 0, "trustlist"));
        assertFalse(claims.canAccess(guest, "world", 0, 64, 0));
        assertTrue(claims.canBuild(guest, "world", 4, 64, 0));
        assertTrue(claims.canBuild(guest, "world", 5, 64, 0));
        claims.join(helper, "Helper");
        ok("containertrust Guest");
        assertTrue(claims.canUse(guest, "world", 0, 64, 0));
        assertFalse(claims.canBuild(guest, "world", 0, 64, 0));
        assertTrue(run(helper, 0, "untrust Guest"));
        assertFalse(claims.canUse(guest, "world", 0, 64, 0));
    }

    @Test void peerRevocationCannotPartiallyStripTrustAboveAManagedChild() throws IOException
    {
        UUID helper = LegacyClaims.nameId("Helper");
        claims.join(helper, "Helper");
        ok("claim 4");
        ok("trust Guest");
        ok("managetrust Helper");
        ok("claim sub 2");
        ok("restrictsubclaim");
        ok("managetrust Guest");
        assertFalse(run(helper, 4, "untrust Guest"));
        assertEquals(Collections.singletonList("§cOnly the claim owner can demote a manager."), replies);
        open();
        assertTrue(claims.canBuild(guest, "world", 4, 64, 0));
        assertTrue(run(guest, 0, "trustlist"));
        assertTrue(run(owner, 4, "untrust Guest"));
        assertFalse(claims.canBuild(guest, "world", 4, 64, 0));
        assertFalse(run(guest, 0, "trustlist"));
    }

    @Test void listsOnlyTheUndeniedLevelsFromImportedTrust()
    {
        ClaimTrustSnapshot parent = ClaimTrustSnapshot.empty(owner)
                .grant("public", ClaimTrustLevel.BUILD)
                .grant("[helper]", ClaimTrustLevel.BUILD)
                .grant("member", ClaimTrustLevel.CONTAINER)
                .grant("neighbor", ClaimTrustLevel.NEIGHBOR)
                .grant("staff", ClaimTrustLevel.MANAGE);
        ClaimTrustSnapshot child = new ClaimTrustSnapshot(null, Collections.emptyMap(), Collections.emptySet(),
                Arrays.asList("public#build", "[helper]#build", "[helper]#inventory", "member", "staff#manage"));
        LegacyTrustList rows = new LegacyTrustList(child, parent);
        assertTrue(rows.hasNeighbors());
        rows.send(id -> id, replies::add);
        assertEquals(Arrays.asList("§6>", "§e>", "§a>public ", "§9>[helper] ", "§d>neighbor "), replies);
    }

    @Test void namesAreForDisplayOnlyAndNeverAuthorizeAnOfflineTarget()
    {
        ok("claim 2");
        ok("containertrust Guest");
        claims.quit(guest);
        ok("trustlist");
        assertEquals("§a>Guest ", replies.get(3));
        assertFalse(run(owner, 0, "trust Guest"));
        claims.join(guest, "Renamed");
        ok("trustlist");
        assertEquals("§a>Renamed ", replies.get(3));
        claims.quit(owner);
        assertTrue(run(guest, 0, "claim show"));
        assertEquals(Collections.singletonList("§bThat block has been claimed by Owner."), replies);
    }

    @Test void localizedAndPropertyOverridesNeverGetAnInternalNumberAppended() throws IOException
    {
        Files.write(folder.resolve("messages.yml"), Arrays.asList("Messages:", "  TrustListHeader: 'Trust for {0}'",
                "  Manage: Configure", "  BlockClaimed: 'Owned by {0}.'", "  ContinueBlockMath: ' cost={0}'"),
                StandardCharsets.UTF_8);
        Files.write(folder.resolve("messages.properties"), Arrays.asList("created=Created!", "saved=Changed!",
                "deleted=Gone!", "listed=Here: "), StandardCharsets.UTF_8);
        open();
        ok("claim 2");
        assertEquals(Collections.singletonList("Created!"), replies);
        ok("trust Guest");
        assertEquals(Collections.singletonList("Changed!"), replies);
        ok("claim trustlist");
        assertEquals("§bTrust for Owner", replies.get(0));
        assertEquals("§6Configure §eBuild §aContainers §9Access", replies.get(5));
        ok("claim show");
        assertEquals(Collections.singletonList("§bOwned by Owner."), replies);
        ok("claimslist");
        assertEquals("Here: world: x-2, z-2", replies.get(2));
        Files.write(folder.resolve("messages.properties"), Arrays.asList("show=&bOwner {0}", "trustlist=Names for {0}"),
                StandardCharsets.UTF_8);
        open();
        ok("claim show");
        assertEquals(Collections.singletonList("§bOwner Owner"), replies);
        ok("trustlist");
        assertEquals("Names for Owner", replies.get(0));
        ok("claimslist");
        assertEquals("§eworld: x-2, z-2 cost=25", replies.get(2));
    }

    @Test void listedCoordinatesCanReplaceNumericMergeTargetsWithoutBypassingOwnership() throws IOException
    {
        ok("claim 1");
        assertTrue(run(guest, 3, "claim 1"));
        assertFalse(run(owner, 0, "mergeclaims 2 -1"));
        assertTrue(run(guest, 3, "abandonclaim"));
        assertTrue(run(owner, 3, "claim 1"));
        ok("claimslist");
        assertTrue(replies.contains("§eworld: x2, z-1(-9 blocks)"));
        ok("trust Guest");
        assertFalse(run(owner, 0, "claim merge 2 -1"));
        ok("untrust Guest");
        ok("claim merge 2 -1");
        open();
        ok("claim list");
        assertEquals(Arrays.asList("§e100 blocks from play + 0 bonus = 100 total.", "§eClaims:",
                "§eworld: x-1, z-1(-18 blocks)", "§e = 82 blocks left to spend"), replies);
    }

    @Test void betaCornerInstructionsBreakBetweenWords()
    {
        String first = "§eClaim corner set! Use the shovel again at the opposite corner to claim a rectangle of land. "
                + "To cancel, put your ";
        LegacyMessages.sendBeta(first + "shovel away.", replies::add);
        assertEquals(Arrays.asList(first, "§eshovel away."), replies);
    }

    @Test void betaLongWordsNeverSplitUnicodePairsOrFormattingCodes()
    {
        String prefix = String.join("", Collections.nCopies(118, "x"));
        LegacyMessages.sendBeta(prefix + "\uD83D\uDE00" + prefix + "§ey", replies::add);
        assertEquals(Arrays.asList(prefix, "\uD83D\uDE00" + prefix.substring(1), "x§ey"), replies);
        replies.clear();
        LegacyMessages.sendBeta(prefix + "§ey", replies::add);
        assertEquals(Arrays.asList(prefix, "§ey"), replies);
    }

    @Test void betaTrustRowsCarryColorsAcrossThePacketLimit()
    {
        StringBuilder row = new StringBuilder("§a>");
        for (int i = 0; i < 32; i++) row.append("Guest").append(i).append(' ');
        LegacyMessages.sendBeta(row.toString(), replies::add);
        assertTrue(replies.size() > 1);
        for (String packet : replies) assertTrue(packet.startsWith("§a") && packet.length() <= 119);
        assertEquals(row.substring(2), String.join("", replies).replace("§a", ""));
    }
}
