package com.griefprevention.protection;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndPortalOpeningTest
{
    private static final int Y = 40;

    /** Twelve frames around the opening 0..2 x 0..2, all holding an eye. */
    private static Set<BlockPoint> ring()
    {
        Set<BlockPoint> frames = new HashSet<>();
        for (int i = 0; i < 3; i++)
        {
            frames.add(new BlockPoint(i, Y, -1));
            frames.add(new BlockPoint(i, Y, 3));
            frames.add(new BlockPoint(-1, Y, i));
            frames.add(new BlockPoint(3, Y, i));
        }
        return frames;
    }

    private static List<BlockPoint> opening(int minX, int minZ)
    {
        List<BlockPoint> blocks = new ArrayList<>();
        for (int x = 0; x < 3; x++)
        {
            for (int z = 0; z < 3; z++)
            {
                blocks.add(new BlockPoint(minX + x, Y, minZ + z));
            }
        }
        return blocks;
    }

    private static List<BlockPoint> fill(Set<BlockPoint> eyed, BlockPoint last)
    {
        eyed.remove(last);
        return EndPortalOpening.openingCompletedBy(last.x(), last.y(), last.z(),
                (x, y, z) -> eyed.contains(new BlockPoint(x, y, z)));
    }

    @Test
    void lastEyeOnAnySideNamesTheWholeOpening()
    {
        for (BlockPoint last : ring())
        {
            List<BlockPoint> found = fill(ring(), last);
            assertEquals(9, found.size(), "last eye at " + last);
            assertTrue(new HashSet<>(found).equals(new HashSet<>(opening(0, 0))), "last eye at " + last);
        }
    }

    @Test
    void eyeThatLeavesAnotherFrameEmptyOpensNothing()
    {
        Set<BlockPoint> eyed = ring();
        eyed.remove(new BlockPoint(3, Y, 2));
        assertTrue(fill(eyed, new BlockPoint(1, Y, 3)).isEmpty());
    }

    @Test
    void cornersAreNotPartOfTheRing()
    {
        Set<BlockPoint> eyed = ring();
        eyed.add(new BlockPoint(-1, Y, -1));
        assertTrue(fill(eyed, new BlockPoint(-1, Y, -1)).isEmpty());
    }

    @Test
    void framesOnAnotherLevelDoNotCount()
    {
        Set<BlockPoint> eyed = new HashSet<>();
        for (BlockPoint frame : ring())
        {
            eyed.add(new BlockPoint(frame.x(), frame.y() + (frame.x() == 3 ? 1 : 0), frame.z()));
        }
        assertTrue(fill(eyed, new BlockPoint(1, Y, 3)).isEmpty());
    }

    @Test
    void ringFarFromTheOriginIsFound()
    {
        Set<BlockPoint> eyed = new HashSet<>();
        for (BlockPoint frame : ring())
        {
            eyed.add(new BlockPoint(frame.x() - 1000, Y, frame.z() + 2500));
        }
        List<BlockPoint> found = fill(eyed, new BlockPoint(-999, Y, 2503));
        assertEquals(new HashSet<>(opening(-1000, 2500)), new HashSet<>(found));
    }
}
