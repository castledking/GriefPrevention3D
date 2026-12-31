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
    SHAPED_SUBDIVIDE_3D(true, true, true),
    BASIC_3D(false, true, false);

    public final boolean subdivision, volume, shaped;

    LegacyShovelMode(boolean subdivision, boolean volume, boolean shaped)
    {
        this.subdivision = subdivision;
        this.volume = volume;
        this.shaped = shaped;
    }

    /** Canonical argument of a resolved /claim mode or /aclaim mode command. */
    public static LegacyShovelMode fromCommand(String name)
    {
        if (name == null) return null;
        switch (name)
        {
            case "basic3d": return BASIC_3D;
            case "2d": return SUBDIVIDE;
            case "3d": return SUBDIVIDE_3D;
            case "shaped": return SHAPED;
            case "shapedsubdivide": return SHAPED_SUBDIVIDE;
            case "3dshaped": return SHAPED_SUBDIVIDE_3D;
            case "admin3d": return ADMIN_3D;
            default: return null;
        }
    }
}
