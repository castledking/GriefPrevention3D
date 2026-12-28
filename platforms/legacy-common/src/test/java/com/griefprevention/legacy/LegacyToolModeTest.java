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

class LegacyToolModeTest
{
    @TempDir Path data;
    private final UUID owner = LegacyClaims.nameId("Owner");
    private final UUID guest = LegacyClaims.nameId("Guest");
    private final List<String> replies = new ArrayList<>();
    private LegacyClaims claims;

    private void open() throws IOException
    {
        LegacyClaims.checkIdentityMode(data, false);
        LegacyToolSettings.seed(data);
        claims = new LegacyClaims(data, 0, 127);
        claims.commands.enableShovelModes();
        claims.join(owner, "Owner");
        claims.join(guest, "Guest");
    }

    private boolean command(String input)
    {
        replies.clear();
        String[] parts = input.split(" ");
        String[] args = claims.commands.resolve(parts[0], Arrays.copyOfRange(parts, 1, parts.length), 0, 0);
        assertNotNull(args, input);
        return claims.command(owner, false, "world", 0, 64, 0, args, replies::add, ignored -> {});
    }

    private ClaimSnapshot draw(int x, int z, ClaimSnapshot selected)
    {
        replies.clear();
        return claims.drawRectangle(owner, false, "world", 0, 0, x, z, selected, replies::add);
    }

    private void configure(String settings) throws IOException
    {
        Files.write(data.resolve("config.yml"), ("GriefPrevention:\n  Claims:\n" + settings)
                .getBytes(StandardCharsets.UTF_8));
    }

    private final class Shovel
    {
        final LegacySelection selection = new LegacySelection();
        final LegacyMessages messages;
        List<BlockPoint> corners = new ArrayList<>();
        final List<ClaimSnapshot> outlines = new ArrayList<>();

        Shovel() throws IOException
        {
            messages = LegacyMessages.load(data);
        }

        boolean click(int x, int y, int z, boolean admin)
        {
            return selection.click(claims, messages, owner, admin, "world", new BlockPoint(x, y, z),
                    replies::add, points -> corners = new ArrayList<>(points), outlines::add);
        }
    }

    @Test void modeChangeDiscardsTheDraftAndItsMarkersWithoutReusingTheSecondClick() throws IOException
    {
        open();
        Shovel shovel = new Shovel();
        assertFalse(shovel.click(0, 64, 0, false));
        assertTrue(shovel.selection.pending());
        assertEquals(Arrays.asList(new BlockPoint(0, 64, 0)), shovel.corners);
        assertTrue(command("shapedclaim"));
        assertFalse(shovel.click(9, 64, 9, false));
        assertFalse(shovel.selection.pending());
        assertTrue(shovel.corners.isEmpty());
        assertNull(claims.at("world", 0, 64, 0));

        assertFalse(shovel.click(1, 64, 1, false));
        assertEquals(Arrays.asList(new BlockPoint(1, 64, 1)), shovel.corners);
        assertTrue(command("bc"));
        assertFalse(shovel.click(10, 64, 10, false));
        assertFalse(shovel.selection.pending());
        assertTrue(shovel.corners.isEmpty());
        assertTrue(shovel.outlines.isEmpty());
    }

    @Test void duplicateClicksAndInvalidSecondCornerCannotCommitOrChargeTwice() throws IOException
    {
        open();
        Shovel shovel = new Shovel();
        assertFalse(shovel.click(0, 64, 0, false));
        assertFalse(shovel.click(0, 65, 0, false));
        assertFalse(shovel.click(9, 64, 8, false));
        assertTrue(shovel.selection.pending());
        assertTrue(shovel.outlines.isEmpty());
        assertTrue(shovel.click(9, 64, 9, false), replies::toString);
        assertFalse(shovel.selection.pending());
        ClaimSnapshot created = claims.at("world", 0, 64, 0);
        assertEquals(Arrays.asList(created), shovel.outlines);
        // A repeated apply can only start a new corner resize. It cannot confirm one.
        assertFalse(shovel.click(9, 64, 9, false));
        assertFalse(shovel.click(9, 64, 9, false));
        open();
        assertEquals(created, claims.at("world", 9, 64, 9));
        assertTrue(command("claimslist"));
        assertTrue(replies.toString().contains("0 blocks left"), replies::toString);
    }

    @Test void selectedCornerCannotOverwriteAConcurrentResizeWithTheSameArea() throws IOException
    {
        open();
        ClaimSnapshot original = draw(4, 19, null);
        Shovel shovel = new Shovel();
        assertFalse(shovel.click(4, 64, 19, false));
        assertEquals(Arrays.asList(original), shovel.outlines);
        ClaimSnapshot replacement = draw(9, 9, original);
        assertNotNull(replacement, replies::toString);
        assertFalse(shovel.click(19, 64, 4, false));
        assertEquals(Arrays.asList(original), shovel.outlines);
        open();
        assertEquals(replacement, claims.at("world", 9, 64, 9));
        assertNull(claims.at("world", 19, 64, 4));
    }

    private static List<BlockPoint> unevenOutline()
    {
        return Arrays.asList(new BlockPoint(-2, 64, -2), new BlockPoint(2, 68, -2),
                new BlockPoint(2, 66, 0), new BlockPoint(0, 70, 0), new BlockPoint(0, 68, 2), new BlockPoint(-2, 67, 2));
    }

    @Test void closingAnUnevenOutlineLocksItsPlaneAndOnlyTheHeightClickSaves() throws IOException
    {
        open();
        assertTrue(command("claim"));
        ClaimSnapshot parent = claims.at("world", 0, 64, 0);
        assertTrue(command("3dssc"));
        Shovel shovel = new Shovel();
        for (BlockPoint point : unevenOutline())
            assertFalse(shovel.click(point.x(), point.y(), point.z(), false));
        assertFalse(shovel.click(-2, 69, -2, false));
        assertEquals(6, shovel.corners.size());
        assertTrue(shovel.corners.stream().allMatch(point -> point.y() == 64));
        assertTrue(shovel.selection.pending());
        assertTrue(shovel.outlines.isEmpty());
        assertEquals(parent, claims.at("world", -1, 64, -1));

        // A reference outside the claim changes only Y. A rejected height keeps the closed outline.
        assertFalse(shovel.click(20, 128, 20, false));
        assertTrue(shovel.selection.pending());
        assertTrue(shovel.click(20, 61, 20, false), replies::toString);
        assertFalse(shovel.selection.pending());
        assertEquals(1, shovel.outlines.size());
        ClaimSnapshot child = shovel.outlines.get(0);
        assertEquals(parent.id(), child.parentId());
        assertEquals(child, claims.at("world", -1, 61, -1));
        assertEquals(parent, claims.at("world", -1, 65, -1));
        assertEquals(parent, claims.at("world", 1, 62, 1));
        assertNull(claims.at("world", 20, 61, 20));
    }

    @Test void administrativeResizeRechecksPermissionEvenWhenShovelModeStaysBasic() throws IOException
    {
        open();
        AtomicBoolean operator = new AtomicBoolean(true);
        claims.join(owner, "Owner", operator::get);
        assertTrue(claims.command(owner, true, "world", 0, 64, 0,
                new String[]{"admin", "5"}, replies::add, ignored -> {}), replies::toString);
        ClaimSnapshot original = claims.at("world", 5, 64, 5);
        assertNull(original.ownerId());
        Shovel shovel = new Shovel();
        assertFalse(shovel.click(5, 64, 5, operator.get()));
        assertTrue(shovel.selection.pending());
        operator.set(false);
        assertEquals(LegacyShovelMode.BASIC, claims.shovelMode(owner));
        assertFalse(shovel.click(6, 64, 6, operator.get()));
        assertEquals(Arrays.asList(original), shovel.outlines);
        open();
        assertEquals(original, claims.at("world", 5, 64, 5));
        assertNull(claims.at("world", 6, 64, 6));
    }

    @Test void freshDefaultsRequireBothDimensionsAndAreaButNotASquare() throws IOException
    {
        open();
        assertTrue(claims.tools.allow3DSubdivisions);
        assertNull(draw(3, 24, null));
        assertTrue(replies.get(0).contains("5 blocks wide"), replies::toString);
        assertNull(draw(9, 8, null));
        assertTrue(replies.get(0).contains("100 total claim blocks"), replies::toString);
        assertFalse(command("claim create 4"));
        assertFalse(command("claim 3d 4 9"));
        assertFalse(command("claim shape 0,0 8,0 8,8 0,8"), "a rectangular outline still costs 100");
        assertNull(claims.at("world", 0, 64, 0));
        ClaimSnapshot created = draw(4, 19, null);
        assertNotNull(created, replies::toString);
        assertEquals(100, created.bounds().area());
        assertNull(draw(4, 18, created));
        assertNull(draw(3, 24, created));
        open();
        assertEquals(created, claims.at("world", 4, 64, 19));
        assertTrue(command("claimslist"));
        assertTrue(replies.toString().contains("0 blocks left"), replies::toString);
    }

    @Test void limitsDoNotInvalidateOldWorldsOrTrust() throws IOException
    {
        open();
        configure("    MinimumWidth: 1\n    MinimumArea: 1\n");
        open();
        ClaimSnapshot old = draw(6, 6, null);
        assertNotNull(old);
        configure("    MinimumArea: 100\n");
        open();
        assertEquals(old, claims.at("world", 0, 64, 0));
        assertTrue(command("trust Guest"));
        assertFalse(command("claim resize 2"));
        ClaimSnapshot bigger = draw(7, 7, old);
        assertNotNull(bigger, replies::toString);
        assertTrue(claims.canBuild(guest, "world", 7, 64, 7));
        assertNull(draw(6, 6, bigger));
    }

    @Test void paperAliasesChangeOnlyTheCallersModeAndRespectSessionAuthority() throws IOException
    {
        open();
        for (String label : Arrays.asList("subdivideclaim", "subdivideclaims", "sc", "claim mode 2d"))
        {
            assertTrue(command(label), label);
            assertEquals(LegacyShovelMode.SUBDIVIDE, claims.shovelMode(owner));
        }
        for (String label : Arrays.asList("3dsc", "3dsubdivideclaim", "3dsubdivideclaims", "sc3d",
                "subdivide3d", "3dsubdivide", "claim mode 3d"))
        {
            assertTrue(command(label), label);
            assertEquals(LegacyShovelMode.SUBDIVIDE_3D, claims.shovelMode(owner));
        }
        for (String label : Arrays.asList("3dssc", "3dshapedsubdivideclaims", "3dshapedsubdivideclaim",
                "shapedsubdivide3d", "claim mode 3dshaped"))
        {
            assertTrue(command(label), label);
            assertEquals(LegacyShovelMode.SHAPED_SUBDIVIDE_3D, claims.shovelMode(owner));
        }
        assertTrue(command("ssc"));
        assertEquals(LegacyShovelMode.SHAPED_SUBDIVIDE, claims.shovelMode(owner));
        assertTrue(claims.suggestions(owner, "claim", new String[]{"mode", "3ds"}, false).contains("3dshaped"));
        assertEquals(LegacyShovelMode.BASIC, claims.shovelMode(guest));
        assertFalse(command("3dac"));
        assertFalse(command("claim mode admin3d"));
        assertTrue(claims.suggestions(owner, "3ds", new String[0], false).contains("3dsc"));
        assertFalse(claims.suggestions(owner, "3d", new String[0], false).contains("3dac"));
        claims.quit(owner);
        claims.join(owner, "Owner");
        assertEquals(LegacyShovelMode.BASIC, claims.shovelMode(owner));
    }

    @Test void reversedVerticalCornersRespectBothFacesAndWorld() throws IOException
    {
        open();
        assertTrue(command("claim"), replies::toString);
        ClaimSnapshot parent = claims.at("world", 0, 64, 0);
        assertEquals(100, parent.bounds().area());
        assertTrue(command("3dsc"));
        List<BlockPoint> clicks = Arrays.asList(new BlockPoint(2, 65, 2), new BlockPoint(-2, 62, -2));
        LegacyShovelMode mode = claims.shovelMode(owner);
        assertNull(claims.drawSelection(guest, false, "world", mode, parent, clicks, replies::add));
        assertNull(claims.drawSelection(owner, false, "world_nether", mode, parent, clicks, replies::add));
        ClaimSnapshot child = claims.drawSelection(owner, false, "world", mode, parent, clicks, replies::add);
        assertNotNull(child, replies::toString);
        assertTrue(child.threeDimensional());
        assertEquals(parent.id(), child.parentId());
        assertTrue(command("bc"));
        assertTrue(command("trust Guest"));
        open();
        assertTrue(claims.canBuild(guest, "world", -2, 62, -2));
        assertTrue(claims.canBuild(guest, "world", 2, 65, 2));
        assertFalse(claims.canBuild(guest, "world", 2, 66, 2));
        assertFalse(claims.canBuild(guest, "world", 2, 61, 2));
        assertTrue(command("subdivideclaim"));
        assertNull(claims.drawSelection(owner, false, "world", mode, parent, clicks, replies::add));
    }

    @Test void finishingChecksLiveOwnershipAndParent() throws IOException
    {
        open();
        ClaimSnapshot parent = draw(4, 19, null);
        assertNotNull(parent);
        assertTrue(command("sc"));
        String[] mode = {"mode", "2d"};
        assertTrue(claims.command(guest, false, "world", 0, 64, 0, mode, replies::add, ignored -> {}));
        List<BlockPoint> corners = Arrays.asList(new BlockPoint(1, 64, 1), new BlockPoint(3, 66, 3));
        assertNull(claims.drawSelection(guest, false, "world", LegacyShovelMode.SUBDIVIDE,
                parent, corners, replies::add));
        ClaimSnapshot resized = draw(9, 9, parent);
        assertNotNull(resized);
        // Both corners still fit. The parent changed during the selection.
        assertNull(claims.drawSelection(owner, false, "world", LegacyShovelMode.SUBDIVIDE,
                parent, corners, replies::add));
        assertEquals(resized, claims.at("world", 1, 64, 1));
        assertNotNull(claims.drawSelection(owner, false, "world", LegacyShovelMode.SUBDIVIDE,
                resized, corners, replies::add));
    }

    @Test void operatorLosingAuthorityMidSelectionMustReenterAdministrativeMode() throws IOException
    {
        open();
        AtomicBoolean operator = new AtomicBoolean(true);
        claims.join(owner, "Owner", operator::get);
        List<BlockPoint> corners = Arrays.asList(new BlockPoint(1, 64, 1), new BlockPoint(3, 66, 3));
        String[] admin = claims.commands.resolve("3dac", new String[0], 0, 0);
        assertTrue(claims.command(owner, true, "world", 0, 64, 0, admin, replies::add, ignored -> {}));
        operator.set(false);
        assertNull(claims.drawSelection(owner, false, "world_nether", LegacyShovelMode.ADMIN_3D,
                null, corners, replies::add));
        assertNull(claims.at("world_nether", 1, 64, 1));
        operator.set(true);
        assertEquals(LegacyShovelMode.BASIC, claims.shovelMode(owner));
        assertTrue(claims.command(owner, true, "world", 0, 64, 0, admin, replies::add, ignored -> {}));
        ClaimSnapshot volume = claims.drawSelection(owner, true, "world_nether", LegacyShovelMode.ADMIN_3D,
                null, corners, replies::add);
        assertNotNull(volume);
        assertNull(volume.ownerId());
        assertTrue(volume.threeDimensional());
    }

    @Test void shapedShovelCountsOnlyClaimedColumnsAndPersistsTheNotch() throws IOException
    {
        open();
        assertTrue(command("shapedclaim"));
        List<BlockPoint> corners = Arrays.asList(new BlockPoint(0, 64, 0), new BlockPoint(2, 64, 0),
                new BlockPoint(2, 64, 1), new BlockPoint(6, 64, 1), new BlockPoint(6, 64, 3),
                new BlockPoint(0, 64, 3));
        assertNull(claims.drawSelection(owner, false, "world", LegacyShovelMode.SHAPED,
                null, corners, replies::add));
        assertNull(claims.at("world", 0, 64, 0));
        corners.set(1, new BlockPoint(3, 64, 0));
        corners.set(2, new BlockPoint(3, 64, 1));
        ClaimSnapshot accepted = claims.drawSelection(owner, false, "world", LegacyShovelMode.SHAPED,
                null, corners, replies::add);
        assertNotNull(accepted, replies::toString);
        assertEquals(25, accepted.bounds().area());
        open();
        assertEquals(accepted, claims.at("world", 3, 64, 0));
        assertFalse(claims.canBuild(guest, "world", 3, 64, 0));
        assertTrue(claims.canBuild(guest, "world", 4, 64, 0));
        assertFalse(claims.canBuild(guest, "world", 4, 64, 1));
        assertTrue(command("claimslist"));
        assertTrue(replies.toString().contains("75 blocks left"), replies::toString);
    }

    @Test void shapedVolumeRequiresBothSettingsIndependently() throws IOException
    {
        open();
        configure("    AllowShapedSubClaims: false\n");
        open();
        assertTrue(command("3dsc"));
        assertFalse(command("3dssc"));
        assertEquals(LegacyShovelMode.SUBDIVIDE_3D, claims.shovelMode(owner));
        configure("    Allow3DSubdivisions: false\n");
        open();
        assertTrue(command("ssc"));
        assertFalse(command("claim mode 3dshaped"));
        assertEquals(LegacyShovelMode.SHAPED_SUBDIVIDE, claims.shovelMode(owner));
    }

    @Test void shapedVolumeMustStayInParentEvenWhenItsCornersAreInside() throws IOException
    {
        open();
        assertTrue(command("claim shape 0,0 6,0 6,6 4,6 4,2 2,2 2,6 0,6"), replies::toString);
        ClaimSnapshot parent = claims.at("world", 0, 64, 0);
        assertTrue(command("3dssc"));
        List<BlockPoint> corners = Arrays.asList(new BlockPoint(1, 64, 1), new BlockPoint(5, 64, 1),
                new BlockPoint(5, 64, 5), new BlockPoint(1, 64, 5));
        for (BlockPoint p : corners) assertEquals(parent, claims.at("world", p.x(), p.y(), p.z()));
        assertFalse(claims.closeOutline(owner, false, "world", parent, corners, replies::add));
        assertNull(claims.drawSelection(owner, false, "world", claims.shovelMode(owner), parent, corners, 67, replies::add));
        assertNull(claims.at("world", 3, 64, 5));
    }

    @Test void scrollPreviewUsesRealFootprintAndAdapterHeightLimitsWithoutChangingProtection() throws IOException
    {
        open();
        assertTrue(command("claim"));
        ClaimSnapshot parent = claims.at("world", 0, 64, 0);
        assertTrue(command("3dssc"));
        List<BlockPoint> corners = Arrays.asList(new BlockPoint(-2, 124, -2), new BlockPoint(2, 124, -2),
                new BlockPoint(2, 124, 0), new BlockPoint(0, 124, 0), new BlockPoint(0, 124, 2), new BlockPoint(-2, 124, 2));
        ClaimSnapshot child = claims.drawSelection(owner, false, "world", claims.shovelMode(owner),
                parent, corners, 126, replies::add);
        assertNotNull(child, replies::toString);
        int[] outside = {1, 123, 1};
        assertNull(LegacyScroll.target(claims, "world", outside, new double[]{1.5, 123, 1.5, 0, 1, 0}));
        assertEquals(child, LegacyScroll.target(claims, "world", outside, new double[]{1.5, 124, 1.5, -1, 0, 0}));
        LegacyScroll preview = new LegacyScroll(child, 0);
        double[] up = {-1.5, 125, -1.5, 0, 1, 0};
        assertTrue(preview.move(up, preview.scroll(0, 8), 0, 127));
        assertEquals(127, preview.preview().bounds().maxY());
        assertFalse(preview.move(up, 1, 0, 127));
        assertEquals(127, preview.preview().bounds().maxY());
        assertEquals(parent, claims.at("world", -1, 127, -1));
        assertTrue(preview.move(up, 1, 0, 255));
        assertEquals(128, preview.preview().bounds().maxY());
        assertNull(claims.resizeShapedSubdivision(owner, false, "world", child, preview.preview().bounds(), replies::add));
        assertEquals(child, claims.at("world", -1, 126, -1));
    }

    @Test void shapedPreviewCommitChecksLiveSelectionAndPreservesTrustAndHeight() throws IOException
    {
        open();
        assertTrue(command("claim"));
        ClaimSnapshot parent = claims.at("world", 0, 64, 0);
        assertTrue(command("3dssc"));
        List<BlockPoint> corners = unevenOutline();
        assertTrue(claims.closeOutline(owner, false, "world", parent, corners, replies::add));
        assertNull(claims.drawSelection(owner, false, "world", claims.shovelMode(owner), parent, corners, replies::add));
        ClaimSnapshot child = claims.drawSelection(owner, false, "world", claims.shovelMode(owner),
                parent, corners, 61, replies::add);
        assertNotNull(child, replies::toString);
        assertTrue(child.subdivision() && child.threeDimensional() && child.bounds().isShaped());
        ClaimBounds proposed = LegacyGeometry.shape(new String[]{"shape", "-2,-2", "3,-2", "3,0", "0,0", "0,2", "-2,2"}, 61, 64);
        assertTrue(command("ct Guest"));
        assertNull(claims.resizeShapedSubdivision(guest, false, "world", child, proposed, replies::add));
        assertNull(claims.resizeShapedSubdivision(owner, false, "world_nether", child, proposed, replies::add));
        assertNull(claims.resizeShapedSubdivision(owner, false, "world", child,
                LegacyGeometry.shape(new String[]{"shape", "-2,-2", "6,-2", "6,0", "-2,0"}, 61, 64), replies::add));
        ClaimSnapshot updated = claims.resizeShapedSubdivision(owner, false, "world", child, proposed, replies::add);
        assertNotNull(updated, replies::toString);
        assertEquals(child.id(), updated.id());
        assertEquals(parent.id(), updated.parentId());
        assertFalse(claims.canEdit(owner, child, false));
        assertNull(claims.resizeShapedSubdivision(owner, false, "world", child, child.bounds(), replies::add));
        open();
        assertEquals(updated, claims.at("world", 3, 61, 0));
        assertTrue(claims.canUse(guest, "world", 3, 64, 0));
        assertFalse(claims.canBuild(guest, "world", 3, 64, 0));
        assertFalse(claims.canUse(guest, "world", 3, 65, 0));
        assertFalse(claims.canUse(guest, "world", 3, 60, 0));
        assertFalse(claims.canUse(guest, "world", 3, 62, 1));
        assertTrue(command("abandonclaim"));
        assertFalse(claims.canEdit(owner, updated, false));
    }

    @Test void configurationAppliesToModesAndCommandsAndDoesNotGetRewritten() throws IOException
    {
        open();
        configure("    Allow3DSubdivisions: false\n    AllowShapedClaims: false\n"
                + "    AllowShapedSubClaims: false\n    AllowNestedSubClaims: false\n"
                + "    ModificationTool: 277\n    InvestigationTool: minecraft:bone\n"
                + "    InvestigationDistance: 28\n    NearbyRadius: 43\n");
        byte[] before = Files.readAllBytes(data.resolve("config.yml"));
        open();
        assertEquals("277", claims.tools.modificationTool);
        assertEquals("BONE", claims.tools.investigationTool);
        assertEquals(28, claims.tools.distance);
        assertEquals(43, claims.tools.radius);
        assertFalse(command("3dsc"));
        assertFalse(command("shapedclaim"));
        assertFalse(command("ssc"));
        assertTrue(command("claim"));
        assertFalse(command("claim sub 2 3"));
        assertTrue(command("claim sub 2"));
        assertFalse(command("claim sub 1"));
        assertArrayEquals(before, Files.readAllBytes(data.resolve("config.yml")));
    }
}
