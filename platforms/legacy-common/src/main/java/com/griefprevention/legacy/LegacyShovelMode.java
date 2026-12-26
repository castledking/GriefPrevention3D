package com.griefprevention.legacy;

/** Tool modes are session state. A mode never confers ownership or staff authority. */
public enum LegacyShovelMode
{
    BASIC(false, false, false),
    ADMIN(false, false, false),
    ADMIN_3D(false, true, false),
    SUBDIVIDE(true, false, false),
    SUBDIVIDE_3D(true, true, false),
    SHAPED(false, false, true),
    SHAPED_SUBDIVIDE(true, false, true),
    SHAPED_SUBDIVIDE_3D(true, true, true);

    public final boolean subdivision, volume, shaped;

    LegacyShovelMode(boolean subdivision, boolean volume, boolean shaped)
    {
        this.subdivision = subdivision;
        this.volume = volume;
        this.shaped = shaped;
    }
}
