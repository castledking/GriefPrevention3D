// SPDX-License-Identifier: GPL-3.0-or-later
package me.ryanhamshire.GriefPrevention;

import com.griefprevention.persistence.PlayerDataDocument;
import com.griefprevention.persistence.PlayerDataDocumentCodec;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** GPSend v1 transfer recovery for one PlayerData directory. The store serializes file access. */
final class BonusTransferJournal
{
    private static final PlayerDataDocumentCodec CODEC = new PlayerDataDocumentCodec();
    private final Path root;
    private final Path pending;

    BonusTransferJournal(Path root)
    {
        this.root = root;
        this.pending = root.resolve(".gpsend.pending");
    }

    Path stage(Map<UUID, PlayerDataDocument> after) throws IOException
    {
        if (after.size() < 2) throw new IOException("A GPSend transfer requires at least two accounts");
        // Decline transfers before committing if the filesystem cannot sync a directory.
        syncDirectory();
        return stageFile(encode(after));
    }

    /** This rename commits the transfer. Subsequent failures must leave it available for replay. */
    void publish(Path staged) throws IOException
    {
        if (!Files.notExists(pending, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Unfinished GPSend transfer at " + pending);
        Files.move(staged, pending, StandardCopyOption.ATOMIC_MOVE);
    }

    void recover() throws IOException
    {
        if (Files.notExists(pending, LinkOption.NOFOLLOW_LINKS)) return;
        String record = new String(Files.readAllBytes(pending), StandardCharsets.UTF_8);
        Map<UUID, PlayerDataDocument> after = new LinkedHashMap<>();
        String[] lines = record.split("\n");
        try
        {
            for (int i = 1; i < lines.length; i++)
            {
                String[] row = lines[i].split(" ");
                if (row.length != 4) throw new IOException("Malformed GPSend journal at " + pending);
                after.put(UUID.fromString(row[0]), new PlayerDataDocument(
                        Integer.parseInt(row[1]), Integer.parseInt(row[2]), row[3].equals("1")));
            }
        }
        catch (IllegalArgumentException e)
        {
            throw new IOException("Malformed GPSend journal at " + pending, e);
        }
        // Verify the entire canonical record, including checksum, unique UUIDs and glow flags,
        // before replacing even the first player file.
        if (after.size() < 2 || !encode(after).equals(record))
            throw new IOException("Invalid GPSend journal at " + pending);
        finish(after);
    }

    void finish(Map<UUID, PlayerDataDocument> after) throws IOException
    {
        syncDirectory();
        for (Map.Entry<UUID, PlayerDataDocument> entry : after.entrySet())
        {
            Path temp = stageFile(CODEC.encode(entry.getValue()));
            try
            {
                Files.move(temp, root.resolve(entry.getKey().toString()),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            finally
            {
                Files.deleteIfExists(temp);
            }
        }
        syncDirectory();
        Files.delete(pending);
        syncDirectory();
    }

    private Path stageFile(String contents) throws IOException
    {
        Path temp = Files.createTempFile(root, ".gp-", ".tmp");
        try (FileChannel output = FileChannel.open(temp, StandardOpenOption.WRITE))
        {
            ByteBuffer bytes = StandardCharsets.UTF_8.encode(contents);
            while (bytes.hasRemaining()) output.write(bytes);
            output.force(true);
        }
        catch (IOException e)
        {
            Files.deleteIfExists(temp);
            throw e;
        }
        return temp;
    }

    private void syncDirectory() throws IOException
    {
        try (FileChannel directory = FileChannel.open(root, StandardOpenOption.READ))
        {
            directory.force(true);
        }
    }

    private static String encode(Map<UUID, PlayerDataDocument> after)
    {
        StringBuilder body = new StringBuilder();
        after.forEach((id, data) -> body.append(id).append(' ').append(data.accruedClaimBlocks())
                .append(' ').append(data.bonusClaimBlocks()).append(' ').append(data.glowEnabled() ? 1 : 0).append('\n'));
        try
        {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(body.toString().getBytes(StandardCharsets.UTF_8));
            return "gpsend-v1 " + String.format(Locale.ROOT, "%064x", new BigInteger(1, digest)) + "\n" + body;
        }
        catch (NoSuchAlgorithmException impossible)
        {
            throw new AssertionError(impossible);
        }
    }
}
