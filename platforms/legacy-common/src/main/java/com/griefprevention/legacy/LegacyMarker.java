package com.griefprevention.legacy;

/** Marker roles for client-only block updates on numeric-ID servers. */
public enum LegacyMarker
{
    CORNER, NIB, FRAME;

    /** Normal 2D claims use Paper's glowstone and gold. Preserve each adapter's 3D style. */
    public int blockId(int frameBlockId)
    {
        switch (this)
        {
            case CORNER: return 89;
            case NIB: return 41;
            default: return frameBlockId;
        }
    }
}
