package com.griefprevention.claims;

import com.griefprevention.compat.Compat;
import com.griefprevention.persistence.ClaimFileStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Per-account kit receipts shared by every command spelling. Existing claim and player files stay untouched. */
public final class ClaimKitCooldown
{
    public static final String PATH = "GriefPrevention.Claims.ClaimKitDelay";
    public static final long DEFAULT_SECONDS = 86400L;
    private static final Object[] LOCKS = new Object[64];

    static
    {
        for (int i = 0; i < LOCKS.length; i++) LOCKS[i] = new Object();
    }

    private ClaimKitCooldown() {}

    public static long decode(String yaml)
    {
        try
        {
            return parse(new ClaimToolConfigCodec().readClaimSetting(yaml, "ClaimKitDelay"));
        }
        catch (ClaimToolConfigException exception)
        {
            throw new IllegalArgumentException(exception.getMessage(), exception);
        }
    }

    public static long parse(Object raw)
    {
        if (raw == null) return DEFAULT_SECONDS;
        if (raw instanceof Number || raw instanceof String)
        {
            try
            {
                long seconds = Long.parseLong(raw.toString().trim());
                if (seconds >= 0) return seconds;
            }
            catch (NumberFormatException ignored) {}
        }
        throw new IllegalArgumentException(PATH + " must be a non-negative whole number of seconds.");
    }

    /**
     * Returns seconds remaining, zero on success, or -1 if the inventory refused the entire delivery.
     * Reserve the receipt before delivery so a failed disk write cannot create an untracked grant.
     * The callback must run synchronously on the player's owning thread.
     */
    public static long grant(Path dataFolder, UUID player, long delaySeconds, BooleanSupplier deliver) throws IOException
    {
        return grant(dataFolder, player, delaySeconds, deliver, Instant.now().getEpochSecond());
    }

    static long grant(Path dataFolder, UUID player, long delaySeconds, BooleanSupplier deliver, long now) throws IOException
    {
        if (delaySeconds < 0) throw new IllegalArgumentException(PATH);
        if (delaySeconds == 0) return deliver.getAsBoolean() ? 0 : -1;

        Path receipt = dataFolder.resolve("ClaimKitData").resolve(player.toString());
        // Folia may run different players' commands in parallel. Serialize requests for the same account.
        synchronized (LOCKS[Math.floorMod(player.hashCode(), LOCKS.length)])
        {
            String previous = Files.notExists(receipt) ? null : Compat.readString(receipt);
            if (previous != null)
            {
                long last;
                try
                {
                    last = Long.parseLong(previous.trim());
                }
                catch (NumberFormatException badReceipt)
                {
                    throw new IOException("Invalid claim kit receipt " + receipt, badReceipt);
                }
                if (last < 0) throw new IOException("Invalid claim kit receipt " + receipt);
                long elapsed = Math.max(0, now - last);
                if (elapsed < delaySeconds) return delaySeconds - elapsed;
            }
            ClaimFileStore.writeAtomically(receipt, Long.toString(now));
            if (deliver.getAsBoolean()) return 0;
            if (previous == null) Files.delete(receipt);
            else ClaimFileStore.writeAtomically(receipt, previous);
            return -1;
        }
    }

    /** Show at most two units, with seconds for waits shorter than an hour. */
    public static String format(long seconds)
    {
        if (seconds >= 3600) return pair(seconds / 3600, "h", seconds / 60 % 60, "m");
        if (seconds >= 60) return pair(seconds / 60, "m", seconds % 60, "s");
        return Math.max(0, seconds) + "s";
    }

    private static String pair(long major, String unit, long minor, String remainderUnit)
    {
        return major + unit + (minor == 0 ? "" : " " + minor + remainderUnit);
    }
}
