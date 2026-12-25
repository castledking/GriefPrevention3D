package com.griefprevention.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseBoundsTest
{
    @Test
    void numbersCompareAsReleasesDo()
    {
        assertEquals(11605, ReleaseBounds.number("1.16.5"));
        assertEquals(11600, ReleaseBounds.number("1.16"));
        assertEquals(12111, ReleaseBounds.number("1.21.11"));
        assertEquals(260401, ReleaseBounds.number("26.4.1"));
        assertTrue(ReleaseBounds.number("1.21.2") < ReleaseBounds.number("1.21.11"));
        assertTrue(ReleaseBounds.number("1.21.11") < ReleaseBounds.number("26.1"));
    }

    @Test
    void previewsCountAsTheReleaseTheyLeadTo()
    {
        assertEquals(11602, ReleaseBounds.number("1.16.2-rc.1"));
        assertEquals(12005, ReleaseBounds.number("1.20.5-alpha.24.3.a"));
        assertEquals(260400, ReleaseBounds.number("26.4-rc1"));
    }

    @Test
    void aClassWithoutBoundsServesEveryRelease()
    {
        assertTrue(ReleaseBounds.serves("com.griefprevention.fabric.mixin.EntityAccessor", 11400));
        assertTrue(ReleaseBounds.serves("com.griefprevention.sinceritys.beforehand.X", 11400));
    }

    @Test
    void theUpperBoundIsExclusive()
    {
        String before = "com.griefprevention.fabric.mixin.before1_21_2.PlayerCombatMixin";
        assertTrue(ReleaseBounds.serves(before, 12101));
        assertFalse(ReleaseBounds.serves(before, 12102));
        String since = "com/griefprevention/fabric/mixin/since1_19_3/PlayerCombatMixin";
        assertFalse(ReleaseBounds.serves(since, 11902));
        assertTrue(ReleaseBounds.serves(since, 11903));
    }

    @Test
    void nestedBoundsAllApply()
    {
        String nested = "com.griefprevention.fabric.mixin.since1_16.before1_21.TravelMixin";
        assertFalse(ReleaseBounds.serves(nested, 11502));
        assertTrue(ReleaseBounds.serves(nested, 11600));
        assertTrue(ReleaseBounds.serves(nested, 12006));
        assertFalse(ReleaseBounds.serves(nested, 12100));
    }

    @Test
    void aClassNamedLikeABoundIsNotOne()
    {
        assertTrue(ReleaseBounds.serves("com.griefprevention.since1_21", 11400));
    }
}
