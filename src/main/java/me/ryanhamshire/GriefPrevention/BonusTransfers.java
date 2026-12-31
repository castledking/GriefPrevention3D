// SPDX-License-Identifier: GPL-3.0-or-later
package me.ryanhamshire.GriefPrevention;

import com.griefprevention.persistence.PlayerDataDocument;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * GPSend's flat-file bonus block API. The caller checks permissions and the payer's
 * remaining allowance on their owning region. No Bukkit calls or lazy account
 * loads are made while committing a payment.
 */
public final class BonusTransfers
{
    private BonusTransfers() {}

    // Lock order: store's journal (file operations), then BALANCES (loaded values).
    // Never acquire a player or store monitor from inside either lock.
    static final Object BALANCES = new Object();

    public enum Result { COMMITTED, CHANGED, OVERFLOW, UNAVAILABLE }

    public static final class Session
    {
        private boolean active = true;

        public void retire()
        {
            synchronized (BALANCES) { active = false; }
        }
    }

    /** A handle to one loaded account for the lifetime of one GPSend login. */
    public static final class Account
    {
        private final UUID id;
        private final PlayerData data;
        private final Session session;

        public Account(UUID id, PlayerData data, Session session)
        {
            this.id = id;
            this.data = data;
            this.session = session;
        }

        public UUID id() { return id; }
        public PlayerData data() { return data; }
        public Session session() { return session; }

        private PlayerDataDocument current(FlatFileDataStore store)
        {
            if (id == null || data == null || session == null || !session.active
                    || !id.equals(data.playerID) || store.playerNameToPlayerDataMap.get(id) != data) return null;
            return data.loadedDocument();
        }
    }

    /** Call on the account owner's region. Returns null for unsupported or unreadable accounts. */
    public static Account prepare(UUID id, Session session)
    {
        DataStore store = GriefPrevention.instance.dataStore;
        if (!(store instanceof FlatFileDataStore) || ((FlatFileDataStore) store).isClosed()
                || id == null || session == null) return null;
        PlayerData data = store.getPlayerData(id);
        data.getAccruedClaimBlocks();
        data.getBonusClaimBlocks();
        Account account = new Account(id, data, session);
        synchronized (BALANCES)
        {
            return account.current((FlatFileDataStore) store) == null ? null : account;
        }
    }

    /** Pay each unique recipient once. Only COMMITTED authorizes a success notification. */
    public static Result transfer(Account payer, int checkedBonus, int remaining, List<Account> recipients, int amount)
    {
        DataStore active = GriefPrevention.instance.dataStore;
        if (!(active instanceof FlatFileDataStore) || payer == null || recipients == null || amount <= 0)
            return Result.UNAVAILABLE;
        List<Account> targets = new ArrayList<>(recipients);
        long cost = (long) amount * targets.size();
        if (targets.isEmpty() || cost > Math.min(remaining, checkedBonus)) return Result.UNAVAILABLE;

        FlatFileDataStore store = (FlatFileDataStore) active;
        BonusTransferJournal journal = store.journal;
        Map<Account, PlayerDataDocument> before = new LinkedHashMap<>();
        Map<UUID, PlayerDataDocument> after = new LinkedHashMap<>();
        synchronized (journal)
        {
            if (store.isClosed()) return Result.UNAVAILABLE;
            try
            {
                journal.recover();
                synchronized (BALANCES)
                {
                    PlayerDataDocument debit = payer.current(store);
                    if (debit == null || debit.bonusClaimBlocks() != checkedBonus) return Result.CHANGED;
                    before.put(payer, debit);
                    after.put(payer.id, withBonus(debit, checkedBonus - (int) cost));
                    for (Account target : targets)
                    {
                        PlayerDataDocument credit = target == null ? null : target.current(store);
                        if (credit == null || after.containsKey(target.id)) return Result.CHANGED;
                        long next = (long) credit.bonusClaimBlocks() + amount;
                        if (next > Integer.MAX_VALUE || next + credit.accruedClaimBlocks() > Integer.MAX_VALUE)
                            return Result.OVERFLOW;
                        before.put(target, credit);
                        after.put(target.id, withBonus(credit, (int) next));
                    }
                }

                // Stage without holding up account updates. A logout or adjustment while
                // staging invalidates the entire batch before the atomic rename.
                Path staged = journal.stage(after);
                boolean committed = false;
                try
                {
                    synchronized (BALANCES)
                    {
                        if (GriefPrevention.instance.dataStore != store) return Result.CHANGED;
                        for (Map.Entry<Account, PlayerDataDocument> entry : before.entrySet())
                            if (!entry.getValue().equals(entry.getKey().current(store))) return Result.CHANGED;

                        journal.publish(staged);
                        committed = true;
                        for (Account account : before.keySet())
                        {
                            account.data.installBonus(after.get(account.id).bonusClaimBlocks());
                            store.pendingPlayerSaves.remove(account.id);
                        }
                    }
                }
                finally
                {
                    if (!committed) Files.deleteIfExists(staged);
                }
            }
            catch (IOException | UnsupportedOperationException e)
            {
                GriefPrevention.instance.getLogger().log(Level.SEVERE, "GPSend could not prepare account files", e);
                return Result.UNAVAILABLE;
            }

            // Once published, the debit and credits are final. Replay exact values
            // before the next read, write or payment if any file could not be replaced.
            try
            {
                journal.finish(after);
            }
            catch (IOException | UnsupportedOperationException e)
            {
                GriefPrevention.instance.getLogger().log(Level.SEVERE, "GPSend committed, account replay required", e);
            }
            return Result.COMMITTED;
        }
    }

    private static PlayerDataDocument withBonus(PlayerDataDocument data, int bonus)
    {
        return new PlayerDataDocument(data.accruedClaimBlocks(), bonus, data.glowEnabled());
    }
}
