package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyDrawing;
import com.griefprevention.legacy.LegacyShovelMode;
import com.griefprevention.protection.BlockPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BetaMessagesTest
{
    @TempDir Path data;

    @Test
    void playerVolumesRequireOptInForNewAndLegacyCommands() throws Exception
    {
        LegacyClaims claims = new LegacyClaims(data, 0, 127, BetaSettings.load(data).messages);
        UUID owner = LegacyClaims.nameId("Owner");
        claims.join(owner, "Owner");
        assertTrue(claims.tools.allowBasicClaims);
        assertFalse(claims.tools.allow3DClaims);
        assertEquals(5, claims.tools.minimum3DClaimSize);
        assertEquals(0, claims.tools.maximum3DClaimHeight);
        assertTrue(new String(Files.readAllBytes(data.resolve("config.yml")), StandardCharsets.UTF_8)
                .contains("Use2DClaimBlockCostFor3DClaims: true"));
        String disabled = "§c3D player claims are disabled on this server.";
        assertEquals(disabled, command(claims, owner, "mode", "basic3d"));
        assertEquals(disabled, command(claims, owner, "claim", "5", "5", "5"));
        assertEquals(disabled, command(claims, owner, "3d", "2", "5"));
        assertEquals(LegacyShovelMode.BASIC, claims.shovelMode(owner));
        assertEquals("§eYou may claim up to 100 more blocks.", command(claims, owner, "blocks"));
    }

    @Test
    void reportsCommittedStateWithPaperColors() throws Exception
    {
        BetaSmoke.allowSmallPlots(data);
        LegacyClaims claims = new LegacyClaims(data, 0, 127, BetaSettings.load(data).messages);
        UUID owner = LegacyClaims.nameId("Owner");
        claims.join(owner, "Owner");
        claims.join(LegacyClaims.nameId("Guest"), "Guest");
        assertEquals("\u00a7aClaim created! Use /trust to share it with friends.", command(claims, owner, "claim", "3"));
        assertEquals("\u00a7eYou may claim up to 51 more blocks.", command(claims, owner, "blocks"));
        assertEquals("\u00a7e = 51 blocks left to spend", command(claims, owner, "list"));
        assertEquals("\u00a7cYour selected area overlaps an existing claim.", command(claims, owner, "claim", "2"));
        assertEquals("\u00a7aSubdivision created! Use /trust to share it with friends.", command(claims, owner, "sub", "1"));
        assertEquals("\u00a7aPvP enabled in this subdivision.", command(claims, owner, "pvp", "on"));
        assertEquals("\u00a7aThis subclaim's permissions will no longer inherit from the parent claim",
                command(claims, owner, "restrict"));
        assertEquals("\u00a7aThis subclaim's permissions will now inherit from the parent claim",
                command(claims, owner, "restrict"));
        assertEquals("\u00a7aGranted Guest permission to manage permissions in this claim.",
                command(claims, owner, "trust", "Guest", "MANAGE"));
        List<String> trust = new ArrayList<>();
        claims.command(owner, false, "world", 0, 64, 0, new String[]{"trustlist"}, trust::add, point -> {});
        assertEquals(Arrays.asList("§bExplicit permissions here:", "§6>Guest ", "§e>", "§a>", "§9>",
                "§6Manage §eBuild §aContainers §9Access"), trust);
        assertEquals("\u00a7aRevoked Guest's access to this claim.", command(claims, owner, "untrust", "Guest"));
        assertEquals("\u00a7aClaim abandoned. You now have 51 available claim blocks.", command(claims, owner, "delete"));
        assertEquals("\u00a7aClaim abandoned. You now have 100 available claim blocks.", command(claims, owner, "delete"));
    }

    @Test
    void localizedHeightSelectionPersistsDownwardWithIndependentTrust() throws Exception
    {
        BetaSmoke.allowSmallPlots(data);
        Files.write(data.resolve("messages.yml"), ("Messages:\n"
                + "  ShapedSubdivisionMode3D: 'Draw a room.'\n"
                + "  ShapedSubdivisionHeight: 'Other floor from {0}?'\n"
                + "  ShapedSubdivisionSuccess: 'Room saved.'\n").getBytes(StandardCharsets.UTF_8));
        BetaSettings settings = BetaSettings.load(data);
        LegacyClaims claims = new LegacyClaims(data, 0, 127, settings.messages);
        UUID owner = LegacyClaims.nameId("Owner");
        UUID guest = LegacyClaims.nameId("Guest");
        claims.join(owner, "Owner");
        claims.join(guest, "Guest");
        command(claims, owner, "claim", "3");
        assertEquals("§eDraw a room.", command(claims, owner, "mode", "3dshaped"));
        LegacyDrawing drawing = new LegacyDrawing(claims.shovelMode(owner));
        List<String> replies = new ArrayList<>();
        for (int[] corner : new int[][]{{-2, 2}, {-2, -2}, {2, -2}, {2, 2}, {-2, 2}})
            drawing.click(claims, settings.messages, owner, false, "world", new BlockPoint(corner[0], 64, corner[1]),
                    replies::add, ignored -> {});
        assertEquals("§eOther floor from 64?", replies.get(replies.size() - 1));
        drawing.click(claims, settings.messages, owner, false, "world", new BlockPoint(3, 60, 3),
                replies::add, ignored -> {});
        assertEquals("§aRoom saved.", replies.get(replies.size() - 1));
        command(claims, owner, "trust", "Guest");
        LegacyClaims restored = new LegacyClaims(data, 0, 127, BetaSettings.load(data).messages);
        restored.join(guest, "Guest");
        assertFalse(restored.canBuild(guest, "world", 0, 59, 0));
        assertTrue(restored.canBuild(guest, "world", 0, 60, 0));
        assertTrue(restored.canBuild(guest, "world", 0, 64, 0));
        assertFalse(restored.canBuild(guest, "world", 0, 65, 0));
        assertFalse(restored.canBuild(guest, "world", 3, 60, 3));
    }

    @Test
    void disablingEitherPrerequisiteRejectsTheCombinedMode() throws Exception
    {
        for (String option : new String[]{"Allow3DSubdivisions", "AllowShapedSubClaims"})
        {
            Files.write(data.resolve("config.yml"), ("GriefPrevention:\n  Claims:\n    " + option + ": false\n")
                    .getBytes(StandardCharsets.UTF_8));
            LegacyClaims claims = new LegacyClaims(data, 0, 127, BetaSettings.load(data).messages);
            UUID owner = LegacyClaims.nameId("Owner");
            claims.join(owner, "Owner");
            assertTrue(command(claims, owner, "mode", "3dshaped").startsWith("§c"));
            assertEquals(LegacyShovelMode.BASIC, claims.shovelMode(owner));
        }
    }

    @Test
    void substitutesLocalizedFragmentsAndOmitsUnavailableBalance() throws Exception
    {
        Files.write(data.resolve("messages.yml"), ("Messages:\n"
                + "  GrantPermissionConfirmation: '&6{2} / {1} / {0}'\n"
                + "  ContainersPermission: store\n"
                + "  LocationCurrentClaim: here\n"
                + "  UntrustIndividualSingleClaim: '$bRemoved {0}. Done.'\n"
                + "  AdjustBlocksSuccess: '{0} {1} {2}'\n").getBytes(StandardCharsets.UTF_8));
        LegacyClaims.MessageRenderer messages = BetaSettings.load(data).messages;
        assertEquals("\u00a7a\u00a76here / store / Guest", messages.render("saved", "updated",
                new String[]{"trust", "Guest", "container"}, 1L, null, false, false, false));
        assertEquals("\u00a7a\u00a7bRemoved Guest. Done.", messages.render("saved", "updated",
                new String[]{"untrust", "Guest"}, 1L, null, false, false, false));
        assertEquals("\u00a7aGuest -7 123", messages.render("bonus", "adjusted", "Guest", 123, -7));
        assertEquals("\u00a7aClaim resized.", messages.render("saved", "updated",
                new String[]{"resize", "1"}, 1L, null, false, false, false));
    }

    @Test
    void translatesKitResultsAndCooldownDuration() throws Exception
    {
        Files.write(data.resolve("messages.yml"), ("Messages:\n"
                + "  ClaimKitReceived: Tools delivered.\n"
                + "  ClaimKitCooldown: 'Wait {0}.'\n"
                + "  ClaimKitNoSpace: Inventory full.\n"
                + "  ClaimKitDisabled: Disabled.\n"
                + "  ClaimKitInvalid: Unknown tool.\n").getBytes(StandardCharsets.UTF_8));
        LegacyClaims.MessageRenderer messages = BetaSettings.load(data).messages;
        assertEquals("§aTools delivered.", messages.render("kitreceived", ""));
        assertEquals("§cWait 3m 20s.", messages.render("kitcooldown", "", "3m 20s"));
        assertEquals("§cInventory full.", messages.render("kitspace", ""));
        assertEquals("§cDisabled.", messages.render("kitdisabled", ""));
        assertEquals("§cUnknown tool.", messages.render("kitinvalid", ""));
    }

    private static String command(LegacyClaims claims, UUID owner, String... args)
    {
        List<String> replies = new ArrayList<>();
        claims.command(owner, false, "world", 0, 64, 0, args, replies::add, point -> {});
        return replies.get(replies.size() - 1);
    }
}
