package com.griefprevention.claims;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ClaimKitCooldownTest
{
    @TempDir Path folder;
    private final UUID player = UUID.randomUUID();

    @Test
    void yamlUsesSecondsAndRejectsInvalidValues()
    {
        assertEquals(86400L, ClaimKitCooldown.decode(""));
        assertEquals(0, ClaimKitCooldown.decode("GriefPrevention:\n  Claims:\n    ClaimKitDelay: 0"));
        assertEquals(90, ClaimKitCooldown.parse("90"));
        for (Object bad : Arrays.asList(false, -1, 1.2, "1h", "9223372036854775808"))
            assertThrows(IllegalArgumentException.class, () -> ClaimKitCooldown.parse(bad));
    }

    @Test
    void shortWaitMessages()
    {
        assertEquals("24h", ClaimKitCooldown.format(86400));
        assertEquals("23h 59m", ClaimKitCooldown.format(86399));
        assertEquals("1h 1m", ClaimKitCooldown.format(3663));
        assertEquals("42m", ClaimKitCooldown.format(2520));
        assertEquals("1m 2s", ClaimKitCooldown.format(62));
        assertEquals("7s", ClaimKitCooldown.format(7));
    }

    @Test
    void lastGrantSurvivesReloadAndFollowsConfiguredDelay() throws Exception
    {
        assertEquals(0, ClaimKitCooldown.grant(folder, player, 86400, () -> true, 500));
        Path reopened = folder.toRealPath();
        assertEquals(86399, ClaimKitCooldown.grant(reopened, player, 86400, () -> fail(), 501));
        assertEquals(86400, ClaimKitCooldown.grant(reopened, player, 86400, () -> fail(), 490));
        assertEquals(0, ClaimKitCooldown.grant(reopened, UUID.randomUUID(), 86400, () -> true, 501));
        assertEquals(1, ClaimKitCooldown.grant(reopened, player, 60, () -> fail(), 559));
        assertEquals(0, ClaimKitCooldown.grant(reopened, player, 60, () -> true, 560));
        assertEquals(0, ClaimKitCooldown.grant(reopened, player, 0, () -> true, 560));
    }

    @Test
    void failedDeliveryDoesNotConsumeTheKitOrEraseAnOlderReceipt() throws Exception
    {
        assertEquals(-1, ClaimKitCooldown.grant(folder, player, 10, () -> false, 1));
        assertEquals(0, ClaimKitCooldown.grant(folder, player, 10, () -> true, 1));
        assertEquals(-1, ClaimKitCooldown.grant(folder, player, 10, () -> false, 15));
        assertEquals(6, ClaimKitCooldown.grant(folder, player, 20, () -> fail(), 15));
        assertEquals(0, ClaimKitCooldown.grant(folder, player, 10, () -> true, 15));
    }

    @Test
    void brokenStorageFailsBeforeDelivery() throws Exception
    {
        Path store = folder.resolve("ClaimKitData");
        Files.createFile(store);
        assertThrows(IOException.class, () -> ClaimKitCooldown.grant(folder, player, 1, () -> fail(), 10));
        Files.delete(store);
        Files.createDirectory(store);
        Files.createFile(store.resolve(player.toString()));
        assertThrows(IOException.class, () -> ClaimKitCooldown.grant(folder, player, 1, () -> fail(), 10));
    }

    @Test
    void simultaneousRequestsDeliverOnlyOnce() throws Exception
    {
        AtomicInteger calls = new AtomicInteger();
        Callable<Long> command = () -> ClaimKitCooldown.grant(folder, player, 10, () -> calls.incrementAndGet() > 0, 20);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try
        {
            long sum = 0;
            for (Future<Long> result : executor.invokeAll(Arrays.asList(command, command))) sum += result.get();
            assertEquals(10, sum);
            assertEquals(1, calls.get());
        }
        finally
        {
            executor.shutdownNow();
        }
    }
}
