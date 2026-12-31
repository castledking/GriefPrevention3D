// SPDX-License-Identifier: GPL-3.0-or-later
package me.ryanhamshire.GriefPrevention;

import com.griefprevention.persistence.PlayerDataDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BonusTransferJournalTest
{
    private static final UUID PAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID PAYEE = UUID.fromString("ffffffff-eeee-dddd-cccc-bbbbbbbbbbbb");
    private static final String RECORD = "gpsend-v1 f49fb9c613c8fd30a882acda3ca36f9d87d2ddce8c2f741f66066b626822419a\n"
            + PAYER + " 1010 88 0\n" + PAYEE + " 2000 103 1\n";

    @TempDir Path root;

    private Map<UUID, PlayerDataDocument> transfer()
    {
        Map<UUID, PlayerDataDocument> after = new LinkedHashMap<>();
        after.put(PAYER, new PlayerDataDocument(1010, 88, false));
        after.put(PAYEE, new PlayerDataDocument(2000, 103, true));
        return after;
    }

    @Test
    void onlyACommittedRecordCanBeReplayedAndItCannotBeOverwritten() throws IOException
    {
        BonusTransferJournal journal = new BonusTransferJournal(root);
        Path temp = journal.stage(transfer());
        journal.recover();
        assertFalse(Files.exists(root.resolve(PAYER.toString())));
        assertArrayEquals(RECORD.getBytes(UTF_8), Files.readAllBytes(temp));

        journal.publish(temp);
        assertFalse(Files.exists(temp));
        Map<UUID, PlayerDataDocument> newer = transfer();
        newer.put(PAYEE, new PlayerDataDocument(2000, 104, true));
        Path next = journal.stage(newer);
        assertThrows(IOException.class, () -> journal.publish(next));
        assertArrayEquals(RECORD.getBytes(UTF_8), Files.readAllBytes(root.resolve(".gpsend.pending")));
    }

    @Test
    void interruptedCreditIsReplayedExactlyOnceEvenWhenTheJournalReappears() throws IOException
    {
        Path debit = root.resolve(PAYER.toString());
        Path credit = root.resolve(PAYEE.toString());
        Path pending = root.resolve(".gpsend.pending");
        BonusTransferJournal journal = new BonusTransferJournal(root);
        Map<UUID, PlayerDataDocument> after = transfer();
        journal.publish(journal.stage(after));
        Files.createDirectory(credit);
        assertThrows(IOException.class, () -> journal.finish(after));
        assertArrayEquals("\n1010\n88\nfalse\n".getBytes(UTF_8), Files.readAllBytes(debit));
        assertArrayEquals(RECORD.getBytes(UTF_8), Files.readAllBytes(pending));

        Files.delete(credit);
        Files.write(credit, "\n2000\n98\ntrue\n".getBytes(UTF_8));
        new BonusTransferJournal(root).recover();
        assertFalse(Files.exists(pending));
        assertArrayEquals("\n2000\n103\ntrue\n".getBytes(UTF_8), Files.readAllBytes(credit));

        // Simulate a restart before the journal deletion reached stable storage.
        Files.write(pending, RECORD.getBytes(UTF_8));
        new BonusTransferJournal(root).recover();
        assertFalse(Files.exists(pending));
        assertArrayEquals("\n1010\n88\nfalse\n".getBytes(UTF_8), Files.readAllBytes(debit));
        assertArrayEquals("\n2000\n103\ntrue\n".getBytes(UTF_8), Files.readAllBytes(credit));
    }

    @Test
    void malformedOrTamperedRecordLeavesBothAccountsAndTheJournalUntouched() throws IOException
    {
        Path debit = root.resolve(PAYER.toString());
        Path credit = root.resolve(PAYEE.toString());
        Path pending = root.resolve(".gpsend.pending");
        byte[] original = "\n1010\n93\nfalse\n".getBytes(UTF_8);
        Files.write(debit, original);
        for (String record : new String[] {
                RECORD.replace("103", "104"), RECORD.replace("103", "bad"),
                RECORD + PAYEE + " 2000 103 1\n", RECORD.substring(0, RECORD.length() - 4)
        })
        {
            Files.write(pending, record.getBytes(UTF_8));
            assertThrows(IOException.class, new BonusTransferJournal(root)::recover);
            assertArrayEquals(record.getBytes(UTF_8), Files.readAllBytes(pending));
            assertArrayEquals(original, Files.readAllBytes(debit));
            assertTrue(Files.notExists(credit));
        }
    }
}
