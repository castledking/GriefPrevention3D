package me.ryanhamshire.GriefPrevention;

import me.ryanhamshire.GriefPrevention.BonusTransfers.Account;
import me.ryanhamshire.GriefPrevention.BonusTransfers.Result;
import me.ryanhamshire.GriefPrevention.BonusTransfers.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.UUID;
import java.util.Vector;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class FlatFilePendingSaveTest
{
    @TempDir Path players;
    private final GriefPrevention previous = GriefPrevention.instance;
    private final UUID id = UUID.randomUUID();
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch resume = new CountDownLatch(1);
    private final CountDownLatch finished = new CountDownLatch(1);
    private FlatFileDataStore store;

    @BeforeEach
    void setUp() throws Exception
    {
        GriefPrevention.instance = mock(GriefPrevention.class);
        store = new FlatFileDataStore(false, players)
        {
            @Override
            public void asyncSavePlayerData(UUID playerID, PlayerData data)
            {
                started.countDown();
                try
                {
                    if (resume.await(10, TimeUnit.SECONDS)) super.asyncSavePlayerData(playerID, data);
                }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                finally { finished.countDown(); }
            }
        };
        GriefPrevention.instance.dataStore = store;
    }

    @AfterEach
    void tearDown() throws Exception
    {
        try
        {
            resume.countDown();
            if (started.getCount() == 0) assertTrue(finished.await(10, TimeUnit.SECONDS));
            store.close();
        }
        finally { GriefPrevention.instance = previous; }
    }

    private PlayerData reconnectBeforeQuitSave() throws Exception
    {
        PlayerData leaving = new PlayerData()
        {
            @Override public Vector<Claim> getClaims() { return new Vector<>(); }
        };
        leaving.playerID = id;
        store.playerNameToPlayerDataMap.put(id, leaving);
        leaving.setAccruedClaimBlocks(1000);
        leaving.setAccruedClaimBlocksLimit(2000);
        leaving.setBonusClaimBlocks(95);
        store.overrideSavePlayerData(id, leaving);
        leaving.accrueBlocks(10);
        assertTrue(leaving.tryAdjustBonusClaimBlocks(5, Integer.MAX_VALUE));
        leaving.glowEnabled = false;
        store.savePlayerData(id, leaving);
        assertTrue(started.await(5, TimeUnit.SECONDS));
        store.clearCachedPlayerData(id);
        PlayerData rejoined = store.getPlayerData(id);
        assertNotSame(leaving, rejoined);
        return rejoined;
    }

    private void finishSaveAndCheckFile(int bonus) throws Exception
    {
        resume.countDown();
        assertTrue(finished.await(5, TimeUnit.SECONDS));
        assertEquals("\n1010\n" + bonus + "\nfalse\n", new String(Files.readAllBytes(players.resolve(id.toString())), UTF_8));
        assertTrue(store.pendingPlayerSaves.isEmpty());
    }

    @Test
    void ordinaryQuitSaveSurvivesAnUnloadedReplacement() throws Exception
    {
        PlayerData returning = reconnectBeforeQuitSave();
        assertFalse(returning.isStorageLoaded());
        finishSaveAndCheckFile(100);
        assertFalse(returning.isGlowEnabled());
    }

    @Test
    void replacementReadsQueuedValuesAndItsOwnSaveWins() throws Exception
    {
        PlayerData returning = reconnectBeforeQuitSave();
        assertFalse(returning.isGlowEnabled());
        assertEquals(1010, returning.getAccruedClaimBlocks());
        assertEquals(100, returning.getBonusClaimBlocks());
        assertTrue(returning.tryAdjustBonusClaimBlocks(3, Integer.MAX_VALUE));
        store.overrideSavePlayerData(id, returning);
        store.clearCachedPlayerData(id);
        finishSaveAndCheckFile(103);
    }

    @Test
    void shutdownDrainsOutstandingSavesAndFencesOffLateWorkers() throws Exception
    {
        reconnectBeforeQuitSave();
        store.close();
        Path file = players.resolve(id.toString());
        assertEquals("\n1010\n100\nfalse\n", new String(Files.readAllBytes(file), UTF_8));
        Files.write(file, "\n1010\n115\nfalse\n".getBytes(UTF_8));
        finishSaveAndCheckFile(115);
    }

    @Test
    void oldSaveCannotUndoANewerPaymentEvenAfterBothSessionsLeave() throws Exception
    {
        reconnectBeforeQuitSave();
        Account payer = BonusTransfers.prepare(id, new Session());
        UUID other = UUID.randomUUID();
        Account recipient = BonusTransfers.prepare(other, new Session());
        assertEquals(Result.COMMITTED, BonusTransfers.transfer(payer, 100, 100, Collections.singletonList(recipient), 5));
        store.clearCachedPlayerData(id);
        finishSaveAndCheckFile(95);
        assertEquals(5, store.getPlayerDataFromStorage(other).getBonusClaimBlocks());
    }
}
