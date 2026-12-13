package com.griefprevention.protection;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds the end portal an eye of ender would open.
 *
 * <p>Twelve frames ring a 3x3 opening. When the last of them gets its eye, vanilla breaks the nine
 * opening blocks, dropping them as items, and fills the opening with portal. Claims have to be
 * checked before the eye goes in. Paper builds without "Don't leak drops of reverted block changes"
 * (all of 26.1 and 26.2, and any other build from before 2026-12-12) keep those drops when a plugin
 * cancels the placement afterwards, and the cancel also puts the blocks back, which duplicates them.
 */
public final class EndPortalOpening
{
    /** Reports whether a position holds an end portal frame with an eye in it. */
    @FunctionalInterface
    public interface FrameLookup
    {
        boolean hasEyedFrame(int x, int y, int z);
    }

    private EndPortalOpening()
    {
    }

    /**
     * Lists the opening blocks a portal would fill once the frame at the given position gets an eye.
     *
     * <p>The list is empty when that eye would not complete a ring. Frame facing is ignored, so this
     * can name an opening vanilla would leave dark, but it never misses one vanilla would light.
     * Vanilla only lights level rings, so only those are considered.
     *
     * @param x the frame receiving the eye
     * @param y the frame receiving the eye
     * @param z the frame receiving the eye
     * @param frames reads the other frames around the opening
     * @return the opening blocks, or an empty list
     */
    public static @NotNull List<BlockPoint> openingCompletedBy(int x, int y, int z, @NotNull FrameLookup frames)
    {
        Set<BlockPoint> opening = new LinkedHashSet<>();
        for (int offset = 0; offset < 3; offset++)
        {
            // The frame as part of the north, south, west or east side of the ring.
            addIfComplete(opening, x - offset, z + 1, x, y, z, frames);
            addIfComplete(opening, x - offset, z - 3, x, y, z, frames);
            addIfComplete(opening, x + 1, z - offset, x, y, z, frames);
            addIfComplete(opening, x - 3, z - offset, x, y, z, frames);
        }
        return opening.isEmpty() ? Collections.<BlockPoint>emptyList() : new ArrayList<>(opening);
    }

    private static void addIfComplete(
            @NotNull Set<BlockPoint> opening,
            int minX,
            int minZ,
            int frameX,
            int y,
            int frameZ,
            @NotNull FrameLookup frames)
    {
        for (int i = 0; i < 3; i++)
        {
            if (!hasEye(minX + i, minZ - 1, frameX, y, frameZ, frames)
                    || !hasEye(minX + i, minZ + 3, frameX, y, frameZ, frames)
                    || !hasEye(minX - 1, minZ + i, frameX, y, frameZ, frames)
                    || !hasEye(minX + 3, minZ + i, frameX, y, frameZ, frames))
            {
                return;
            }
        }
        for (int dx = 0; dx < 3; dx++)
        {
            for (int dz = 0; dz < 3; dz++)
            {
                opening.add(new BlockPoint(minX + dx, y, minZ + dz));
            }
        }
    }

    /** The frame receiving the eye counts as filled. */
    private static boolean hasEye(int x, int z, int frameX, int y, int frameZ, @NotNull FrameLookup frames)
    {
        return (x == frameX && z == frameZ) || frames.hasEyedFrame(x, y, z);
    }
}
