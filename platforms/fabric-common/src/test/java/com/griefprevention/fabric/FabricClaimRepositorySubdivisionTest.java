package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimFlag;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimTrustLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.apache.logging.log4j.LogManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 2D and 3D subdivisions: who may use them, where they may go, and restricting them. */
class FabricClaimRepositorySubdivisionTest
{
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID BUILDER = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final UUID STRANGER = UUID.fromString("99999999-8888-7777-6666-555555555555");
    private static final int FLOOR = 40;
    private static final int TOP = 319;

    @TempDir
    private Path tempDir;

    @Test
    void theClaimOwnerMayDoAnythingInTheirSubdivisions() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));
        ClaimSnapshot subdivision = repository.getClaim(2L).orElseThrow();

        assertTrue(repository.allows(subdivision, OWNER, ClaimTrustLevel.BUILD));
        assertTrue(repository.allows(subdivision, OWNER, ClaimTrustLevel.EDIT));
        assertFalse(repository.allows(subdivision, STRANGER, ClaimTrustLevel.ACCESS));
    }

    @Test
    void aSubdivisionHonoursItsParentsTrust() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));

        assertTrue(repository.allows(repository.getClaim(2L).orElseThrow(), BUILDER, ClaimTrustLevel.BUILD));
    }

    @Test
    void aRestrictedSubdivisionDoesNot() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore("inheritNothing: true"));

        assertFalse(repository.allows(repository.getClaim(2L).orElseThrow(), BUILDER, ClaimTrustLevel.BUILD));
        assertTrue(repository.allows(repository.getClaim(2L).orElseThrow(), OWNER, ClaimTrustLevel.BUILD));
    }

    @Test
    void beingDeniedInASubdivisionBlocksTheParentsTrust() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore("Denied:\n  - " + BUILDER + "#build"));

        assertFalse(repository.allows(repository.getClaim(2L).orElseThrow(), BUILDER, ClaimTrustLevel.BUILD));
    }

    @Test
    void onlyStaffReshapeAnAdministrativeSubdivision() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore("Admin Subdivision: true"));
        ClaimSnapshot staffSpace = repository.getClaim(2L).orElseThrow();

        assertTrue(repository.isAdminSubdivision(staffSpace));
        assertFalse(repository.allows(staffSpace, OWNER, ClaimTrustLevel.EDIT));
        assertFalse(repository.allows(staffSpace, OWNER, ClaimTrustLevel.MANAGE));
        assertTrue(repository.allows(staffSpace, BUILDER, ClaimTrustLevel.BUILD));
    }

    @Test
    void aTwoDimensionalSubdivisionIsSavedInsideItsParentForFree() throws Exception
    {
        Path dataFolder = dataStore("");
        FabricClaimRepository repository = repository(dataFolder);
        int remainingBefore = repository.claimBlockBalance(OWNER).remaining();

        FabricClaimRepository.SubdivisionResult result =
                repository.createSubdivision(1L, ClaimBounds.rectangle(20, FLOOR, 20, 30, TOP, 30), false, null);

        ClaimSnapshot created = result.createdClaim();
        assertNotNull(created);
        assertEquals(1L, created.parentId());
        assertFalse(created.threeDimensional());
        assertEquals(remainingBefore, repository.claimBlockBalance(OWNER).remaining());
        ClaimSnapshot reloaded = repository(dataFolder).getClaim(created.id()).orElseThrow();
        assertEquals(created.bounds(), reloaded.bounds());
        assertEquals(1L, reloaded.parentId());
        assertTrue(repository(dataFolder).allows(reloaded, BUILDER, ClaimTrustLevel.BUILD));
    }

    @Test
    void shapedVolumePersistsWithItsNotchAndOnlyOverlapsAtSharedHeights() throws Exception
    {
        Path folder = dataStore("");
        FabricClaimRepository repository = repository(folder);
        ClaimSnapshot parent = repository.getClaim(1L).orElseThrow();
        int remaining = repository.claimBlockBalance(OWNER).remaining();
        ShapedSubdivisionDraft draft = ShapedSubdivisionDraftTest.drawL(parent, 70, true);
        ClaimBounds bounds = draft.bounds(parent, 60, -64, TOP);
        ClaimSnapshot child = repository.createSubdivision(1L, bounds, true, null).createdClaim();
        assertNotNull(child);
        assertEquals(FabricClaimRepository.PlacementProblem.OVERLAPS_SIBLING,
                repository.createSubdivision(1L, ClaimBounds.rectangle(22, 70, 24, 26, 76, 28), true, null).problem());
        ClaimSnapshot inNotch = repository.createSubdivision(1L,
                ClaimBounds.rectangle(25, 60, 25, 29, 70, 29), true, null).createdClaim();
        assertNotNull(inNotch);
        ClaimSnapshot above = repository.createSubdivision(1L,
                ClaimBounds.shaped(bounds.polygon(), 71, 75), true, null).createdClaim();
        assertNotNull(above);

        FabricClaimRepository reloaded = repository(folder);
        ClaimSnapshot saved = reloaded.getClaim(child.id()).orElseThrow();
        assertTrue(saved.threeDimensional());
        assertEquals(bounds, saved.bounds());
        assertEquals(parent.id(), saved.parentId());
        assertEquals(remaining, reloaded.claimBlockBalance(OWNER).remaining());
        assertTrue(reloaded.allows(saved, BUILDER, ClaimTrustLevel.BUILD));
        assertFalse(reloaded.allows(saved, STRANGER, ClaimTrustLevel.CONTAINER));
        assertEquals(child.id(), reloaded.findClaimAt("world", 24, 70, 24, false, false).orElseThrow().id());
        assertEquals(above.id(), reloaded.findClaimAt("world", 24, 71, 24, false, false).orElseThrow().id());
        assertEquals(inNotch.id(), reloaded.findClaimAt("world", 29, 62, 29, false, false).orElseThrow().id());
        assertEquals(parent.id(), reloaded.findClaimAt("world", 24, 59, 24, false, false).orElseThrow().id());
    }

    @Test
    void threeDimensionalSubdivisionsStackButMayNotOverlap() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));

        ClaimSnapshot ground = repository.createSubdivision(1L,
                ClaimBounds.rectangle(20, 60, 20, 30, 70, 30), true, null).createdClaim();
        ClaimSnapshot upstairs = repository.createSubdivision(1L,
                ClaimBounds.rectangle(20, 71, 20, 30, 80, 30), true, null).createdClaim();
        FabricClaimRepository.SubdivisionResult clash = repository.createSubdivision(1L,
                ClaimBounds.rectangle(25, 65, 25, 35, 75, 35), true, null);

        assertNotNull(ground);
        assertNotNull(upstairs);
        assertTrue(upstairs.threeDimensional());
        assertNull(clash.createdClaim());
        assertEquals(FabricClaimRepository.PlacementProblem.OVERLAPS_SIBLING, clash.problem());
    }

    @Test
    void oneBlockSubdivisionsCanBeCreated() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));

        ClaimSnapshot sub3d = repository.createSubdivision(1L,
                ClaimBounds.rectangle(15, 64, 15, 15, 64, 15), true, null).createdClaim();
        ClaimSnapshot sub2d = repository.createSubdivision(1L,
                ClaimBounds.rectangle(16, FLOOR, 16, 16, TOP, 16), false, null).createdClaim();

        assertNotNull(sub3d);
        assertEquals(1, sub3d.bounds().area());
        assertEquals(1, sub3d.bounds().yHeight());
        assertTrue(sub3d.threeDimensional());

        assertNotNull(sub2d);
        assertEquals(1, sub2d.bounds().area());
        assertFalse(sub2d.threeDimensional());
    }

    @Test
    void aSubdivisionMustStayInItsParentAndOffItsSiblings() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));

        FabricClaimRepository.SubdivisionResult outside = repository.createSubdivision(1L,
                ClaimBounds.rectangle(35, FLOOR, 35, 45, TOP, 45), false, null);
        FabricClaimRepository.SubdivisionResult onSibling = repository.createSubdivision(1L,
                ClaimBounds.rectangle(3, FLOOR, 3, 8, TOP, 8), false, null);

        assertEquals(FabricClaimRepository.PlacementProblem.OUTSIDE_PARENT, outside.problem());
        assertEquals(FabricClaimRepository.PlacementProblem.OVERLAPS_SIBLING, onSibling.problem());
        assertEquals(2L, onSibling.conflictingClaim().id());
    }

    @Test
    void aClaimWithSubdivisionsCanGrowButNotShrinkPastThem() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));

        FabricClaimRepository.UpdateClaimResult grown = repository.updateClaimBounds(1L,
                ClaimBounds.rectangle(0, FLOOR, 0, 45, TOP, 45), null);
        FabricClaimRepository.UpdateClaimResult shrunk = repository.updateClaimBounds(1L,
                ClaimBounds.rectangle(4, FLOOR, 4, 45, TOP, 45), null);

        assertNotNull(grown.updatedClaim(), "a claim does not collide with its own subdivisions");
        assertEquals(FabricClaimRepository.PlacementProblem.EXCLUDES_SUBDIVISION, shrunk.placementProblem());
    }

    @Test
    void aResizedSubdivisionStaysInItsParent() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));

        FabricClaimRepository.UpdateClaimResult tooFar = repository.updateClaimBounds(2L,
                ClaimBounds.rectangle(1, FLOOR, 1, 45, TOP, 5), null);
        FabricClaimRepository.UpdateClaimResult larger = repository.updateClaimBounds(2L,
                ClaimBounds.rectangle(1, FLOOR, 1, 15, TOP, 15), null);

        assertEquals(FabricClaimRepository.PlacementProblem.OUTSIDE_PARENT, tooFar.placementProblem());
        assertNotNull(larger.updatedClaim());
    }

    @Test
    void restrictingASubdivisionDropsTheGrantsItInheritedAsCopies() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore("Builders:\n  - " + BUILDER));

        assertEquals(Boolean.TRUE, repository.toggleSubdivisionRestriction(2L));
        ClaimSnapshot subdivision = repository.getClaim(2L).orElseThrow();
        assertTrue(repository.isRestrictedSubdivision(subdivision));
        assertFalse(repository.allows(subdivision, BUILDER, ClaimTrustLevel.BUILD));

        assertEquals(Boolean.FALSE, repository.toggleSubdivisionRestriction(2L));
        assertTrue(repository.allows(repository.getClaim(2L).orElseThrow(), BUILDER, ClaimTrustLevel.BUILD));
    }

    @Test
    void restrictingAClaimRestrictsItsSubdivisionsNowAndLater() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));

        assertEquals(Boolean.TRUE, repository.toggleNewSubdivisionRestriction(1L));
        ClaimSnapshot later = repository.createSubdivision(1L,
                ClaimBounds.rectangle(20, FLOOR, 20, 30, TOP, 30), false, null).createdClaim();

        assertTrue(repository.isRestrictedSubdivision(repository.getClaim(2L).orElseThrow()));
        assertTrue(repository.isRestrictedSubdivision(later));
        assertEquals(Boolean.FALSE, repository.toggleNewSubdivisionRestriction(1L));
        assertFalse(repository.isRestrictedSubdivision(repository.getClaim(2L).orElseThrow()));
    }

    @Test
    void aPreviewIsCheckedLikeAResizeWithoutSavingIt() throws Exception
    {
        FabricClaimRepository repository = repository(dataStore(""));
        ClaimBounds original = repository.getClaim(2L).orElseThrow().bounds();

        assertNull(repository.checkPlacement(2L, ClaimBounds.rectangle(1, FLOOR, 1, 15, TOP, 15)));
        assertEquals(FabricClaimRepository.PlacementProblem.OUTSIDE_PARENT,
                repository.checkPlacement(2L, ClaimBounds.rectangle(1, FLOOR, 1, 45, TOP, 5)).placementProblem());
        assertEquals(FabricClaimRepository.PlacementProblem.EXCLUDES_SUBDIVISION,
                repository.checkPlacement(1L, ClaimBounds.rectangle(4, FLOOR, 4, 45, TOP, 45)).placementProblem());
        assertTrue(repository.checkPlacement(99L, original).isMissing());
        assertEquals(original, repository.getClaim(2L).orElseThrow().bounds());
    }

    @Test
    void alertsCanBeTurnedOffForAClaimAndItsSubdivisionsAtOnce() throws Exception
    {
        Path dataFolder = dataStore("");
        FabricClaimRepository repository = repository(dataFolder);

        assertEquals(2, repository.setFlag(List.of(1L, 2L, 99L), ClaimFlag.ALERTS, false));

        FabricClaimRepository reloaded = repository(dataFolder);
        assertEquals(Boolean.FALSE, reloaded.flag(1L, ClaimFlag.ALERTS));
        assertEquals(Boolean.FALSE, reloaded.flag(2L, ClaimFlag.ALERTS));
    }

    private FabricClaimRepository nestedRepository(Path folder) throws Exception
    {
        Files.writeString(folder.resolve("config.yml"), "GriefPrevention:\n  Claims:\n    AllowNestedSubClaims: true\n");
        FabricClaimRepository repository = repository(folder);
        repository.applyRuntimeSettings(new FabricSettings(folder, LogManager.getLogger("test")));
        return repository;
    }

    @Test
    void theDeepestEqualFootprintRemainsProtectedAtTheSupportedDepthAfterRestart() throws Exception
    {
        Path folder = dataStore("");
        FabricClaimRepository repository = repository(folder);
        ClaimSnapshot child = repository.getClaim(2L).orElseThrow();
        assertEquals(FabricClaimRepository.PlacementProblem.NESTING_DISABLED,
                repository.createSubdivision(2L, child.bounds(), false, null).problem());

        repository = nestedRepository(folder);
        for (int depth = 2; depth <= 16; depth++)
        {
            child = repository.createSubdivision(child.id(), child.bounds(), false, null).createdClaim();
            assertNotNull(child);
            assertEquals(depth, repository.depth(child));
        }
        FabricClaimRepository reloaded = nestedRepository(folder);
        assertEquals(child.id(), reloaded.findClaimAt("world", 5, 65, 5, false, false).orElseThrow().id());
        assertEquals(16, reloaded.depth(child));
        assertTrue(reloaded.allows(child, OWNER, ClaimTrustLevel.EDIT));
        assertFalse(reloaded.allows(child, BUILDER, ClaimTrustLevel.ACCESS));
        assertEquals(FabricClaimRepository.PlacementProblem.DEPTH_LIMIT,
                reloaded.createSubdivision(child.id(), child.bounds(), false, null).problem());
    }

    @Test
    void nestedTrustStaysLocalEvenAfterRootGrantsOrConfigChanges() throws Exception
    {
        Path folder = dataStore("");
        FabricClaimRepository repository = nestedRepository(folder);
        ClaimSnapshot parent = repository.getClaim(2L).orElseThrow();
        ClaimSnapshot child = repository.createSubdivision(2L,
                ClaimBounds.rectangle(3, FLOOR, 3, 8, TOP, 8), false, null).createdClaim();
        assertTrue(repository.isRestrictedSubdivision(child));
        assertNull(repository.toggleSubdivisionRestriction(child.id()));
        assertNull(repository.toggleNewSubdivisionRestriction(parent.id()));
        repository.grantTrust(List.of(repository.getClaim(1L).orElseThrow()), STRANGER.toString(), ClaimTrustLevel.MANAGE);
        assertTrue(repository.allows(parent, STRANGER, ClaimTrustLevel.MANAGE));
        assertFalse(repository.allows(child, STRANGER, ClaimTrustLevel.MANAGE));
        repository.grantTrust(List.of(child), STRANGER.toString(), ClaimTrustLevel.CONTAINER);
        // A disabled creation setting cannot relax protection for an existing nested claim.
        Files.writeString(folder.resolve("config.yml"), "GriefPrevention:\n  Claims:\n    AllowNestedSubClaims: false\n");
        repository.applyRuntimeSettings(new FabricSettings(folder, LogManager.getLogger("test")));
        assertEquals(FabricClaimRepository.PlacementProblem.NESTING_DISABLED,
                repository.createSubdivision(child.id(), child.bounds(), false, null).problem());
        repository.reload();
        assertTrue(repository.allows(child, STRANGER, ClaimTrustLevel.CONTAINER));
        assertFalse(repository.allows(child, STRANGER, ClaimTrustLevel.BUILD));
        assertFalse(repository.allows(child, BUILDER, ClaimTrustLevel.ACCESS));
        repository.revokeTrust(List.of(child), STRANGER.toString());
        assertFalse(repository.allows(child, STRANGER, ClaimTrustLevel.CONTAINER));
        assertTrue(repository.allows(parent, STRANGER, ClaimTrustLevel.MANAGE));
    }

    @Test
    void nestedShapesTouchParentFacesWhileRectanglesNeedBothVerticalInsets() throws Exception
    {
        Path folder = dataStore("");
        FabricClaimRepository repository = nestedRepository(folder);
        int remaining = repository.claimBlockBalance(OWNER).remaining();
        ClaimSnapshot parent = repository.createSubdivision(1L,
                ClaimBounds.rectangle(20, 60, 20, 30, 70, 30), true, null).createdClaim();
        for (ClaimBounds bounds : List.of(ClaimBounds.rectangle(20, 60, 20, 30, 69, 30),
                ClaimBounds.rectangle(20, 61, 20, 30, 70, 30)))
        {
            assertEquals(FabricClaimRepository.PlacementProblem.OUTSIDE_PARENT,
                    repository.createSubdivision(parent.id(), bounds, true, null).problem());
        }
        assertEquals(FabricClaimRepository.PlacementProblem.OUTSIDE_PARENT,
                repository.createSubdivision(parent.id(), parent.bounds(), false, null).problem());
        ClaimBounds shape = ShapedSubdivisionDraftTest.drawL(parent, 70, true).bounds(parent, 60, -64, TOP);
        ClaimSnapshot child = repository.createSubdivision(parent.id(), shape, true, null).createdClaim();
        assertNotNull(child);
        assertEquals(FabricClaimRepository.PlacementProblem.OVERLAPS_SIBLING, repository.createSubdivision(
                parent.id(), ClaimBounds.rectangle(24, 61, 24, 30, 69, 30), true, null).problem());
        ClaimSnapshot sibling = repository.createSubdivision(parent.id(),
                ClaimBounds.rectangle(25, 61, 25, 30, 69, 30), true, null).createdClaim();
        assertNotNull(sibling);
        assertEquals(FabricClaimRepository.PlacementProblem.OUTSIDE_PARENT, repository.updateClaimBounds(
                child.id(), ClaimBounds.shaped(shape.polygon(), 58, 70), null).placementProblem());
        assertEquals(FabricClaimRepository.PlacementProblem.EXCLUDES_SUBDIVISION, repository.updateClaimBounds(
                parent.id(), ClaimBounds.rectangle(20, 61, 20, 30, 70, 30), null).placementProblem());
        assertNotNull(repository.updateClaimBounds(child.id(), ClaimBounds.shaped(shape.polygon(), 62, 70),
                null).updatedClaim());
        repository.reload();
        assertEquals(parent.id(), repository.findClaimAt("world", 20, 61, 20, false, false).orElseThrow().id());
        assertEquals(child.id(), repository.findClaimAt("world", 20, 62, 20, false, false).orElseThrow().id());
        assertEquals(sibling.id(), repository.findClaimAt("world", 25, 62, 25, false, false).orElseThrow().id());
        assertEquals(remaining, repository.claimBlockBalance(OWNER).remaining());
        assertNotNull(repository.deleteClaim(parent.id(), null));
        repository.reload();
        assertTrue(repository.getClaim(child.id()).isEmpty());
        assertTrue(repository.getClaim(sibling.id()).isEmpty());
        assertEquals(1L, repository.findClaimAt("world", 20, 62, 20, false, false).orElseThrow().id());
        assertTrue(repository.getClaim(2L).isPresent());
        assertEquals(remaining, repository.claimBlockBalance(OWNER).remaining());
    }

    @Test
    void deeperStaffSpaceNeverRestoresPlayerEditOrManagement() throws Exception
    {
        FabricClaimRepository repository = nestedRepository(dataStore("Admin Subdivision: true"));
        ClaimSnapshot child = repository.createSubdivision(2L,
                ClaimBounds.rectangle(3, FLOOR, 3, 8, TOP, 8), false, null).createdClaim();
        repository.reload();
        assertTrue(repository.containsAdminSubdivision(1L));
        assertTrue(repository.isAdminSubdivision(child));
        assertFalse(repository.allows(child, OWNER, ClaimTrustLevel.EDIT));
        assertFalse(repository.allows(child, OWNER, ClaimTrustLevel.MANAGE));
    }

    private FabricClaimRepository repository(Path dataFolder)
    {
        return new FabricClaimRepository(dataFolder, LogManager.getLogger("test"), (playerId, permission) -> false);
    }

    /**
     * Claim 1 (x/z 0..40) belongs to OWNER and trusts BUILDER to build; subdivision 2 (x/z 1..10)
     * carries {@code subdivisionFields}, one YAML line each, in place of its defaults.
     */
    private Path dataStore(String subdivisionFields) throws Exception
    {
        Path dataFolder = this.tempDir.resolve("GriefPreventionData");
        Path claimData = dataFolder.resolve("ClaimData");
        Files.createDirectories(claimData);
        Files.createDirectories(dataFolder.resolve("PlayerData"));
        Files.writeString(dataFolder.resolve("_schemaVersion"), "11", StandardCharsets.UTF_8);
        Files.writeString(claimData.resolve("_nextClaimID"), "3", StandardCharsets.UTF_8);
        // Enough accrued blocks for the owner to grow the claim.
        Files.writeString(dataFolder.resolve("PlayerData").resolve(OWNER.toString()), "\n10000\n0\ntrue\n",
                StandardCharsets.UTF_8);

        List<String> subdivision = new ArrayList<>(List.of(
                "Claim ID: '2'",
                "Lesser Boundary Corner: world;1;" + FLOOR + ";1",
                "Greater Boundary Corner: world;10;" + TOP + ";10",
                "Owner: ''",
                "Containers: []",
                "Accessors: []",
                "Managers: []",
                "Parent Claim ID: 1",
                "Is3D: false"));
        if (!subdivisionFields.contains("Builders:"))
        {
            subdivision.add("Builders: []");
        }
        if (!subdivisionFields.contains("inheritNothing:"))
        {
            subdivision.add("inheritNothing: false");
        }
        if (!subdivisionFields.isEmpty())
        {
            subdivision.addAll(List.of(subdivisionFields.split("\n")));
        }

        StringBuilder yaml = new StringBuilder("""
                Claim ID: '1'
                Lesser Boundary Corner: world;0;%3$d;0
                Greater Boundary Corner: world;40;%4$d;40
                Owner: %1$s
                Builders:
                - %2$s
                Containers: []
                Accessors: []
                Managers: []
                Parent Claim ID: -1
                Is3D: false
                Children:
                  '2':
                """.formatted(OWNER, BUILDER, FLOOR, TOP));
        for (String line : subdivision)
        {
            yaml.append("    ").append(line).append('\n');
        }
        Files.writeString(claimData.resolve("1.yml"), yaml.toString(), StandardCharsets.UTF_8);
        return dataFolder;
    }
}
