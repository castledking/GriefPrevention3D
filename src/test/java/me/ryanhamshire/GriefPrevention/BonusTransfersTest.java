package me.ryanhamshire.GriefPrevention;

import com.griefprevention.persistence.PlayerDataDocument;
import com.griefprevention.persistence.PlayerDataDocumentCodec;
import me.ryanhamshire.GriefPrevention.BonusTransfers.Account;
import me.ryanhamshire.GriefPrevention.BonusTransfers.Result;
import me.ryanhamshire.GriefPrevention.BonusTransfers.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static me.ryanhamshire.GriefPrevention.BonusTransfers.prepare;
import static me.ryanhamshire.GriefPrevention.BonusTransfers.transfer;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class BonusTransfersTest {
    @TempDir Path players;
    private final GriefPrevention previous = GriefPrevention.instance;
    private FlatFileDataStore store;
    private Account payer;
    private Account recipient;

    @BeforeEach
    void setUp() throws Exception {
        GriefPrevention.instance = mock(GriefPrevention.class);
        store = new FlatFileDataStore(false, players);
        GriefPrevention.instance.dataStore = store;
        payer = account(1000, 100, false);
        recipient = account(500, 40, true);
    }

    @AfterEach
    void tearDown() {
        GriefPrevention.instance = previous;
        if (store != null) store.close();
    }

    private Account account(int accrued, int bonus, boolean glow) {
        UUID id = UUID.randomUUID();
        PlayerData data = store.getPlayerData(id);
        data.setAccruedClaimBlocks(accrued);
        data.setBonusClaimBlocks(bonus);
        data.glowEnabled = glow;
        Account account = prepare(id, new Session());
        assertNotNull(account);
        return account;
    }

    private void assertBalance(Account account, int accrued, int bonus, boolean glow) throws Exception {
        assertEquals(accrued, account.data().getAccruedClaimBlocks());
        assertEquals(bonus, account.data().getBonusClaimBlocks());
        assertEquals(glow, account.data().isGlowEnabled());
        byte[] bytes = Files.readAllBytes(players.resolve(account.id().toString()));
        assertEquals(new PlayerDataDocument(accrued, bonus, glow),
                new PlayerDataDocumentCodec().decode(new String(bytes, StandardCharsets.UTF_8)));
    }

    @Test
    void batchChargesOncePerRecipientPreservingAccrualAndPersonalGlow() throws Exception {
        Account second = account(700, 0, false);
        payer.data().setAccruedClaimBlocksLimit(2000);
        payer.data().accrueBlocks(15);
        Account refreshed = prepare(payer.id(), payer.session());
        assertNotNull(refreshed);

        assertEquals(Result.COMMITTED, transfer(refreshed, 100, 20, asList(recipient, second), 10));

        assertBalance(payer, 1015, 80, false);
        assertBalance(recipient, 500, 50, true);
        assertBalance(second, 700, 10, false);
        assertFalse(Files.exists(players.resolve(".gpsend.pending")));
    }

    @Test
    void rejectsSelfAndDuplicateIdsEvenWithDistinctAccountHandles() {
        Account sameRecipient = prepare(recipient.id(), new Session());
        assertNotNull(sameRecipient);
        assertEquals(Result.CHANGED, transfer(payer, 100, 100, asList(recipient, sameRecipient), 5));
        assertEquals(Result.CHANGED, transfer(payer, 100, 100, asList(recipient, payer), 5));
        assertEquals(100, payer.data().getBonusClaimBlocks());
        assertEquals(40, recipient.data().getBonusClaimBlocks());
    }

    @Test
    void totalMustFitBothRemainingAllowanceAndBonusBalance() {
        Account second = account(0, 0, true);
        assertEquals(Result.UNAVAILABLE, transfer(payer, 100, 100, emptyList(), 1));
        assertEquals(Result.UNAVAILABLE, transfer(payer, 100, 100, singletonList(recipient), 0));
        assertEquals(Result.UNAVAILABLE, transfer(payer, 100, 100, singletonList(recipient), -1));
        assertEquals(Result.UNAVAILABLE, transfer(payer, 100, 19, asList(recipient, second), 10));
        assertEquals(Result.UNAVAILABLE, transfer(payer, 100, 200, asList(recipient, second), 51));
        assertEquals(Result.UNAVAILABLE, transfer(payer, 100, 100, asList(recipient, second), Integer.MAX_VALUE));
        payer.data().setBonusClaimBlocks(99);
        assertEquals(Result.CHANGED, transfer(payer, 100, 100, singletonList(recipient), 1));
        assertEquals(99, payer.data().getBonusClaimBlocks());
        assertEquals(40, recipient.data().getBonusClaimBlocks());
        assertEquals(0, second.data().getBonusClaimBlocks());
    }

    @Test
    void overflowAtTheLastRecipientLeavesEveryAccountUntouched() {
        Account full = account(1, Integer.MAX_VALUE - 1, true);
        for (int amount : new int[]{1, 2}) {
            assertEquals(Result.OVERFLOW, transfer(payer, 100, 100, asList(recipient, full), amount));
        }
        assertEquals(100, payer.data().getBonusClaimBlocks());
        assertEquals(40, recipient.data().getBonusClaimBlocks());
        assertEquals(Integer.MAX_VALUE - 1, full.data().getBonusClaimBlocks());
        for (Account account : asList(payer, recipient, full)) {
            assertFalse(Files.exists(players.resolve(account.id().toString())));
        }
        assertFalse(Files.exists(players.resolve(".gpsend.pending")));
    }

    @Test
    void neitherRetiredSessionsNorEvictedAccountsCanAuthorizePayments() {
        recipient.session().retire();
        assertEquals(Result.CHANGED, transfer(payer, 100, 100, singletonList(recipient), 1));
        Account active = prepare(recipient.id(), new Session());
        assertNotNull(active);
        store.clearCachedPlayerData(payer.id());
        PlayerData replacement = store.getPlayerData(payer.id());
        replacement.setAccruedClaimBlocks(1000);
        replacement.setBonusClaimBlocks(100);
        assertEquals(Result.CHANGED, transfer(payer, 100, 100, singletonList(active), 1));
        assertEquals(100, replacement.getBonusClaimBlocks());
        assertEquals(40, recipient.data().getBonusClaimBlocks());
    }

    @Test
    void failureToReadAnAccountInvalidatesAPreviouslyPreparedTransfer() {
        recipient.data().loadFailedFromStorage = true;
        assertNull(prepare(recipient.id(), new Session()));
        assertEquals(Result.CHANGED, transfer(payer, 100, 100, singletonList(recipient), 1));
        assertEquals(100, payer.data().getBonusClaimBlocks());
    }

    @Test
    void unsupportedStoresCannotPrepareOrCommitFlatFilePayments() {
        GriefPrevention.instance.dataStore = mock(DataStore.class);
        assertNull(prepare(payer.id(), new Session()));
        assertEquals(Result.UNAVAILABLE, transfer(payer, 100, 100, singletonList(recipient), 1));
        assertEquals(100, payer.data().getBonusClaimBlocks());
    }

    @Test
    void purchasesRecheckTheirLimitAfterAPaymentAndSalesConsumeBonusFirst() {
        assertEquals(40, recipient.data().getBonusClaimBlocks());
        assertEquals(Result.COMMITTED, transfer(payer, 100, 100, singletonList(recipient), 5));
        assertFalse(recipient.data().tryAdjustBonusClaimBlocks(10, 50));
        assertEquals(45, recipient.data().getBonusClaimBlocks());
        assertTrue(recipient.data().tryAdjustBonusClaimBlocks(5, 50));
        recipient.data().spendClaimBlocks(25);
        assertEquals(25, recipient.data().getBonusClaimBlocks());
        assertEquals(500, recipient.data().getAccruedClaimBlocks());
        recipient.data().spendClaimBlocks(30);
        assertEquals(0, recipient.data().getBonusClaimBlocks());
        assertEquals(495, recipient.data().getAccruedClaimBlocks());
    }

    @Test
    void simultaneousAdjustmentAndTransferCannotOverwriteOneAnother() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<Result> payment = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return transfer(payer, 100, 100, singletonList(recipient), 3);
            });
            Future<Boolean> adjustment = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return recipient.data().tryAdjustBonusClaimBlocks(20, Integer.MAX_VALUE);
            });
            Result outcome = payment.get(10, TimeUnit.SECONDS);
            assertTrue(adjustment.get(10, TimeUnit.SECONDS));
            // An adjustment during staging invalidates the provisional journal.
            if (outcome == Result.CHANGED) {
                assertEquals(100, payer.data().getBonusClaimBlocks());
                assertEquals(60, recipient.data().getBonusClaimBlocks());
                outcome = transfer(payer, 100, 100, singletonList(recipient), 3);
            }
            assertEquals(Result.COMMITTED, outcome);
            assertEquals(97, payer.data().getBonusClaimBlocks());
            assertEquals(63, recipient.data().getBonusClaimBlocks());
            assertFalse(recipient.data().tryAdjustBonusClaimBlocks(Integer.MAX_VALUE, Integer.MAX_VALUE));
            assertEquals(63, recipient.data().getBonusClaimBlocks());
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void concurrentPaymentsToOneRecipientPreserveBothCredits() throws Exception {
        Account other = account(50, 45, true);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<Result> first = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return transfer(payer, 100, 100, singletonList(recipient), 9);
            });
            Future<Result> second = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return transfer(other, 45, 45, singletonList(recipient), 12);
            });
            assertEquals(Result.COMMITTED, first.get(10, TimeUnit.SECONDS));
            assertEquals(Result.COMMITTED, second.get(10, TimeUnit.SECONDS));
        } finally {
            workers.shutdownNow();
        }

        assertBalance(payer, 1000, 91, false);
        assertBalance(other, 50, 33, true);
        assertBalance(recipient, 500, 61, true);
    }
}
