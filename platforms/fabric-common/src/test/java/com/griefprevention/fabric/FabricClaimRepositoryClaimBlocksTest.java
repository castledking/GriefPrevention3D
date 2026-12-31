package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBlockBalance;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.persistence.ClaimDataSchema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.apache.logging.log4j.LogManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricClaimRepositoryClaimBlocksTest
{
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @TempDir
    private Path tempDir;

    @Test
    void createResizeAndAbandonUseDerivedBalanceWithoutMutatingPlayerEntitlements() throws Exception
    {
        Path dataFolder = currentDataStore("\n100\n0\ntrue\n");
        Path playerFile = dataFolder.resolve("PlayerData").resolve(OWNER.toString());
        String originalPlayerData = Files.readString(playerFile, StandardCharsets.UTF_8);
        FabricClaimRepository repository = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));

        FabricClaimRepository.CreateClaimResult tooLarge = repository.createClaim(
                "world",
                ClaimBounds.rectangle(0, -64, 0, 10, 320, 9),
                OWNER,
                null
        );
        assertTrue(tooLarge.hasInsufficientClaimBlocks());
        assertEquals(10, tooLarge.blocksNeeded());
        assertEquals(0, repository.claimCount());

        FabricClaimRepository.CreateClaimResult created = repository.createClaim(
                "world",
                ClaimBounds.rectangle(0, -64, 0, 9, 320, 9),
                OWNER,
                null
        );
        assertTrue(created.created());
        assertEquals(0, created.remainingBlocks());
        assertNotNull(created.createdClaim());
        long claimId = created.createdClaim().id();

        FabricClaimRepository.UpdateClaimResult unaffordableResize = repository.updateClaimBounds(
                claimId,
                ClaimBounds.rectangle(0, -64, 0, 10, 320, 9),
                null
        );
        assertTrue(unaffordableResize.hasInsufficientClaimBlocks());
        assertEquals(10, unaffordableResize.blocksNeeded());
        assertEquals(100, repository.getClaim(claimId).orElseThrow().bounds().area());

        FabricClaimRepository.UpdateClaimResult shrink = repository.updateClaimBounds(
                claimId,
                ClaimBounds.rectangle(0, -64, 0, 4, 320, 4),
                null
        );
        assertTrue(shrink.updated());
        assertEquals(75, shrink.remainingBlocks());

        assertNotNull(repository.deleteClaim(claimId, null));
        assertFalse(repository.getClaim(claimId).isPresent());
        ClaimBlockBalance afterAbandon = repository.claimBlockBalance(OWNER);
        assertEquals(100, afterAbandon.remaining());
        assertEquals(originalPlayerData, Files.readString(playerFile, StandardCharsets.UTF_8));
    }

    @Test
    void stackedOwnersHaveSeparateBoundariesAndBalancesAfterReload() throws Exception
    {
        Path folder = currentDataStore("\n100\n0\ntrue\n", "GriefPrevention:\n  Claims:\n    InitialBlocks: 100\n");
        FabricClaimRepository claims = new FabricClaimRepository(folder, LogManager.getLogger("test"));
        UUID guest = UUID.randomUUID();
        ClaimBounds tunnel = ClaimBounds.rectangle(-18, -5, 3, -14, -1, 7);
        ClaimBounds shop = ClaimBounds.rectangle(-18, 0, 3, -14, 4, 7);
        long lower = claims.createPlayerVolume("world", tunnel, OWNER, null).createdClaim().id();
        long upper = claims.createPlayerVolume("world", shop, guest, null).createdClaim().id();
        claims.reload();

        for (boolean ignoreY : new boolean[]{true, false})
        {
            assertEquals(OWNER, claims.findClaimAt("world", -16, -1, 4, ignoreY, false).orElseThrow().ownerId());
            assertEquals(guest, claims.findClaimAt("world", -16, 0, 4, ignoreY, false).orElseThrow().ownerId());
            assertFalse(claims.findClaimAt("world", -16, -6, 4, ignoreY, false).isPresent());
            assertFalse(claims.findClaimAt("world", -16, 5, 4, ignoreY, true).isPresent());
        }
        assertEquals(75, claims.claimBlockBalance(OWNER).remaining());
        assertEquals(75, claims.claimBlockBalance(guest).remaining());
        ClaimBounds overlap = ClaimBounds.rectangle(-18, -8, 3, -14, 0, 7);
        assertEquals(upper, claims.updateClaimBounds(lower, overlap, null).overlappingClaim().id());
        assertEquals(tunnel, claims.getClaim(lower).orElseThrow().bounds());
        ClaimBounds taller = ClaimBounds.rectangle(-18, -8, 3, -14, -1, 7);
        assertNotNull(claims.updateClaimBounds(lower, taller, null).updatedClaim());
        assertEquals(75, claims.claimBlockBalance(OWNER).remaining());
        claims.deleteClaim(lower, null);
        assertEquals(100, claims.claimBlockBalance(OWNER).remaining());
        assertEquals(75, claims.claimBlockBalance(guest).remaining());
        assertEquals(shop, claims.getClaim(upper).orElseThrow().bounds());
    }

    @Test
    void volumePricingCountsEveryLayerOnCreationResizeAndPartialAbandonment() throws Exception
    {
        Path folder = currentDataStore("\n250\n0\ntrue\n", """
                GriefPrevention:
                  Claims:
                    Use2DClaimBlockCostFor3DClaims: false
                    AbandonReturnRatio: 0.5
                """);
        FabricClaimRepository claims = new FabricClaimRepository(folder, LogManager.getLogger("test"));
        ClaimBounds surface = ClaimBounds.rectangle(20, -64, 0, 29, 319, 9);
        assertEquals(150, claims.createClaim("world", surface, OWNER, null).remainingBlocks());
        ClaimBounds tunnel = ClaimBounds.rectangle(0, -4, 0, 4, 0, 4);
        ClaimBounds taller = ClaimBounds.rectangle(0, -4, 0, 4, 1, 4);
        ClaimBounds tooTall = ClaimBounds.rectangle(0, -4, 0, 4, 2, 4);
        assertEquals(25, claims.createPlayerVolume("world", tooTall, OWNER, null).blocksNeeded());
        FabricClaimRepository.CreateClaimResult created = claims.createPlayerVolume("world", tunnel, OWNER, null);
        assertEquals(25, created.remainingBlocks());
        long id = created.createdClaim().id();
        assertNotNull(claims.createSubdivision(id, ClaimBounds.rectangle(1, -3, 1, 3, -2, 3), true, null).createdClaim());
        assertEquals(25, claims.claimBlockBalance(OWNER).remaining());
        FabricClaimRepository.ResizeBudget preview = claims.resizeBudget(created.createdClaim());
        assertEquals(0, preview.remaining(taller));
        assertEquals(25, preview.missing(tooTall));
        assertEquals(25, claims.updateClaimBounds(id, tooTall, null).blocksNeeded());
        assertEquals(0, claims.updateClaimBounds(id, taller, null).remainingBlocks());
        claims.reload();
        assertEquals(0, claims.claimBlockBalance(OWNER).remaining());
        assertNotNull(claims.deleteClaimAs(id, OWNER, null));
        claims.reload();
        assertEquals(75, claims.claimBlockBalance(OWNER).remaining());
    }

    @Test
    void changingPricingRecalculatesExistingClaimsAndAllowsReducingDebt() throws Exception
    {
        String player = "\n100\n0\ntrue\n";
        Path folder = currentDataStore(player);
        FabricClaimRepository claims = new FabricClaimRepository(folder, LogManager.getLogger("test"));
        ClaimBounds original = ClaimBounds.rectangle(0, 4, 0, 4, 11, 4);
        long id = claims.createPlayerVolume("world", original, OWNER, null).createdClaim().id();
        assertEquals(75, claims.claimBlockBalance(OWNER).remaining());
        Path config = folder.resolve("config.yml");
        String byVolume = "GriefPrevention:\n  Claims:\n    Use2DClaimBlockCostFor3DClaims: false\n";
        Files.writeString(config, byVolume);
        claims.reload();
        assertEquals(-100, claims.claimBlockBalance(OWNER).remaining());
        ClaimBounds smaller = ClaimBounds.rectangle(0, 4, 0, 4, 9, 4);
        FabricClaimRepository.ResizeBudget preview = claims.resizeBudget(claims.getClaim(id).orElseThrow());
        assertEquals(0, preview.missing(smaller));
        assertEquals(-50, preview.remaining(smaller));
        assertEquals(-50, claims.updateClaimBounds(id, smaller, null).remainingBlocks());
        assertEquals(100, claims.updateClaimBounds(id, original, null).blocksNeeded());
        Files.writeString(config, byVolume.replace("false", "true"));
        claims.reload();
        assertEquals(smaller, claims.getClaim(id).orElseThrow().bounds());
        assertEquals(75, claims.claimBlockBalance(OWNER).remaining());
        assertEquals(player, Files.readString(folder.resolve("PlayerData").resolve(OWNER.toString())));
    }

    @Test
    void volumeAboveTheIntegerLimitCannotBeBoughtWithAMaximumBalance() throws Exception
    {
        Path folder = currentDataStore("\n2147483647\n0\ntrue\n",
                "GriefPrevention:\n  Claims:\n    Use2DClaimBlockCostFor3DClaims: false\n");
        FabricClaimRepository claims = new FabricClaimRepository(folder, LogManager.getLogger("test"));
        ClaimBounds tooLarge = ClaimBounds.rectangle(0, 0, 0, 2999, 299, 2999);
        assertEquals(2_700_000_000L - Integer.MAX_VALUE,
                claims.createPlayerVolume("world", tooLarge, OWNER, null).blocksNeeded());
        assertEquals(0, claims.claimCount());
    }

    @Test
    void malformedPlayerRecordPreventsClaimMutationAndIsNeverOverwritten() throws Exception
    {
        String malformed = "\nnot-a-number\n0\n\n";
        Path dataFolder = currentDataStore(malformed);
        Path playerFile = dataFolder.resolve("PlayerData").resolve(OWNER.toString());
        FabricClaimRepository repository = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));

        assertThrows(IOException.class, () -> repository.createClaim(
                "world",
                ClaimBounds.rectangle(0, -64, 0, 4, 320, 4),
                OWNER,
                null
        ));

        assertEquals(0, repository.claimCount());
        assertEquals(malformed, Files.readString(playerFile, StandardCharsets.UTF_8));
    }

    @Test
    void maximumClaimCountRejectsAnotherTopLevelClaimUnlessExplicitlyBypassed() throws Exception
    {
        Path dataFolder = currentDataStore(
                "\n100\n0\ntrue\n",
                "GriefPrevention:\n"
                        + "  Claims:\n"
                        + "    InitialBlocks: 100\n"
                        + "    MaximumNumberOfClaimsPerPlayer: 2\n"
        );
        FabricClaimRepository repository = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));

        assertTrue(repository.createClaim(
                "world",
                ClaimBounds.rectangle(0, -64, 0, 4, 320, 4),
                OWNER,
                null
        ).created());
        assertTrue(repository.createClaim(
                "world",
                ClaimBounds.rectangle(10, -64, 10, 14, 320, 14),
                OWNER,
                null
        ).created());

        FabricClaimRepository.CreateClaimResult limited = repository.createClaim(
                "world",
                ClaimBounds.rectangle(20, -64, 20, 24, 320, 24),
                OWNER,
                null
        );
        assertTrue(limited.hasReachedClaimCountLimit());
        assertFalse(limited.created());
        assertEquals(2, repository.claimCount());

        FabricClaimRepository.CreateClaimResult bypassed = repository.createClaim(
                "world",
                ClaimBounds.rectangle(20, -64, 20, 24, 320, 24),
                OWNER,
                null,
                true
        );
        assertTrue(bypassed.created());
        assertEquals(3, repository.claimCount());
    }

    @Test
    void partialAbandonReturnUpdatesOnlyAccruedBlocksAndSurvivesReload() throws Exception
    {
        String originalPlayerData =
                "legacy-last-login\r\n100\r\n0\r\nlegacy-claims\r\naddon-line\r\n";
        Path dataFolder = currentDataStore(
                originalPlayerData,
                "GriefPrevention:\n"
                        + "  Claims:\n"
                        + "    InitialBlocks: 100\n"
                        + "    AbandonReturnRatio: 0.5\n"
        );
        Path playerFile = dataFolder.resolve("PlayerData").resolve(OWNER.toString());
        FabricClaimRepository repository = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));

        FabricClaimRepository.CreateClaimResult created = repository.createClaim(
                "world",
                ClaimBounds.rectangle(0, -64, 0, 4, 320, 4),
                OWNER,
                null
        );
        long claimId = created.createdClaim().id();

        assertNotNull(repository.deleteClaimAs(claimId, OWNER, null));
        assertEquals(
                "legacy-last-login\r\n87\r\n0\r\nlegacy-claims\r\naddon-line\r\n",
                Files.readString(playerFile, StandardCharsets.UTF_8)
        );
        assertEquals(87, repository.claimBlockBalance(OWNER).remaining());

        FabricClaimRepository reloaded = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));
        assertEquals(0, reloaded.claimCount());
        assertEquals(87, reloaded.claimBlockBalance(OWNER).remaining());
    }

    @Test
    void nonOwnerDeletionDoesNotApplyTheOwnersAbandonPenalty() throws Exception
    {
        String originalPlayerData = "\n100\n0\ntrue\n";
        Path dataFolder = currentDataStore(
                originalPlayerData,
                "GriefPrevention:\n"
                        + "  Claims:\n"
                        + "    InitialBlocks: 100\n"
                        + "    AbandonReturnRatio: 0.5\n"
        );
        Path playerFile = dataFolder.resolve("PlayerData").resolve(OWNER.toString());
        FabricClaimRepository repository = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));
        FabricClaimRepository.CreateClaimResult created = repository.createClaim(
                "world",
                ClaimBounds.rectangle(0, -64, 0, 4, 320, 4),
                OWNER,
                null
        );

        assertNotNull(repository.deleteClaimAs(created.createdClaim().id(), UUID.randomUUID(), null));
        assertEquals(originalPlayerData, Files.readString(playerFile, StandardCharsets.UTF_8));
        assertEquals(100, repository.claimBlockBalance(OWNER).remaining());
    }

    @Test
    void malformedPlayerRecordPreventsPenalizedAbandonBeforeClaimDeletion() throws Exception
    {
        Path dataFolder = currentDataStore(
                "\n100\n0\ntrue\n",
                "GriefPrevention:\n"
                        + "  Claims:\n"
                        + "    InitialBlocks: 100\n"
                        + "    AbandonReturnRatio: 0.5\n"
        );
        Path playerFile = dataFolder.resolve("PlayerData").resolve(OWNER.toString());
        FabricClaimRepository repository = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));
        FabricClaimRepository.CreateClaimResult created = repository.createClaim(
                "world",
                ClaimBounds.rectangle(0, -64, 0, 4, 320, 4),
                OWNER,
                null
        );
        long claimId = created.createdClaim().id();
        String malformed = "\nnot-a-number\n0\n\n";
        Files.writeString(playerFile, malformed, StandardCharsets.UTF_8);

        assertThrows(IOException.class, () -> repository.deleteClaimAs(claimId, OWNER, null));
        assertTrue(repository.getClaim(claimId).isPresent());
        assertEquals(1, repository.claimCount());
        assertEquals(malformed, Files.readString(playerFile, StandardCharsets.UTF_8));
    }

    @Test
    void persistedPlaytimeAccrualFundsClaimsAcrossRepositoryReloads() throws Exception
    {
        String originalPlayerData = "legacy-login\r\n100\r\n0\r\nlegacy-claims\r\naddon\r\n";
        Path dataFolder = currentDataStore(originalPlayerData);
        Path playerFile = dataFolder.resolve("PlayerData").resolve(OWNER.toString());
        FabricClaimRepository repository = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));
        repository.claimBlockService().accrueBlocks(OWNER, 16);

        FabricClaimRepository.CreateClaimResult created = repository.createClaim(
                "world",
                ClaimBounds.rectangle(0, -64, 0, 10, 320, 9),
                OWNER,
                null
        );

        assertTrue(created.created());
        assertEquals(6, created.remainingBlocks());
        assertEquals(
                "legacy-login\r\n116\r\n0\r\nlegacy-claims\r\naddon\r\n",
                Files.readString(playerFile, StandardCharsets.UTF_8)
        );

        FabricClaimRepository reloaded = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));
        assertEquals(1, reloaded.claimCount());
        assertEquals(6, reloaded.claimBlockBalance(OWNER).remaining());
    }

    @Test
    void administrativeClaimsAreFreeAndIgnoreTheClaimLimit() throws Exception
    {
        Path dataFolder = currentDataStore(
                "\n0\n0\ntrue\n",
                "GriefPrevention:\n  Claims:\n    InitialBlocks: 0\n    MaximumNumberOfClaimsPerPlayer: 1\n"
        );
        FabricClaimRepository repository = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));

        FabricClaimRepository.CreateClaimResult first = repository.createClaim(
                "world", ClaimBounds.rectangle(0, -64, 0, 99, 320, 99), null, null, false);
        FabricClaimRepository.CreateClaimResult second = repository.createClaim(
                "world", ClaimBounds.rectangle(200, -64, 200, 299, 320, 299), null, null, false);

        assertTrue(first.created());
        assertTrue(second.created());
        assertEquals(null, first.remainingBlocks());
        assertTrue(repository.isAdminClaim(first.createdClaim()));
        FabricClaimRepository reloaded = new FabricClaimRepository(dataFolder, LogManager.getLogger("test"));
        assertEquals(null, reloaded.getClaim(first.createdClaim().id()).orElseThrow().ownerId());
        assertEquals(0, reloaded.claimBlockBalance(OWNER).claimedArea());
    }

    private Path currentDataStore(String playerData) throws Exception
    {
        return currentDataStore(
                playerData,
                "GriefPrevention:\n  Claims:\n    InitialBlocks: 100\n"
        );
    }

    private Path currentDataStore(String playerData, String config) throws Exception
    {
        Path dataFolder = this.tempDir.resolve(UUID.randomUUID().toString());
        Path claimDataFolder = dataFolder.resolve("ClaimData");
        Path playerDataFolder = dataFolder.resolve("PlayerData");
        Files.createDirectories(claimDataFolder);
        Files.createDirectories(playerDataFolder);
        Files.writeString(
                dataFolder.resolve("_schemaVersion"),
                String.valueOf(ClaimDataSchema.CURRENT_VERSION),
                StandardCharsets.UTF_8
        );
        Files.writeString(
                dataFolder.resolve("config.yml"),
                config,
                StandardCharsets.UTF_8
        );
        Files.writeString(
                playerDataFolder.resolve(OWNER.toString()),
                playerData,
                StandardCharsets.UTF_8
        );
        return dataFolder;
    }
}
