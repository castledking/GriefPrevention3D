package com.griefprevention.fixture;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Force the 1.7.10 tick loop to run while Netty is still opening a connection. */
public final class ActivationProbe
{
    private static final CopyOnWriteArrayList<CountDownLatch> waiting = new CopyOnWriteArrayList<>();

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
    }
}
