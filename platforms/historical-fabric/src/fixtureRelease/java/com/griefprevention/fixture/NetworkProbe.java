package com.griefprevention.fixture;

import java.util.ArrayDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Coordinate delayed channel activation and orderly fixture logout with the 1.7.10 network tick. */
public final class NetworkProbe
{
    private static final CopyOnWriteArrayList<CountDownLatch> waiting = new CopyOnWriteArrayList<>();

    private static final ArrayDeque<ServerPlayerEntity> leaving = new ArrayDeque<>();

    static void disconnect(ServerPlayerEntity player)
    {
        // Both callbacks run on the server thread. Finish processing commands and ticking every
        // play handler before sending the final disconnect, including the last keepalive.
        leaving.add(player);
    }

    public static void pause() throws InterruptedException
    {
        // A tick may already be in progress. Two completions guarantee one whole tick.
        CountDownLatch barrier = new CountDownLatch(2);
        waiting.add(barrier);
        try
        {
            if (!barrier.await(5, TimeUnit.SECONDS)) throw new AssertionError("No server network tick during activation");
            System.out.println("[GP3D test] Network tick before channel activation");
        }
        finally
        {
            waiting.remove(barrier);
        }
    }

    public static void tick()
    {
        for (CountDownLatch barrier : waiting) barrier.countDown();
        while (!leaving.isEmpty())
        {
            ServerPlayerEntity player = leaving.remove();
            player.networkHandler.disconnect("Fixture complete");
            System.out.println("[GP3D test] end-of-tick disconnect");
        }
    }
}
