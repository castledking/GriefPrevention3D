package com.griefprevention.fabric.legacy;

import com.griefprevention.compat.ReleaseBounds;
import com.griefprevention.neoforge.bootstrap.NeoForgeRuntime;

/** The running Minecraft release as a number that compares, for generated code to branch on. */
public final class LegacyVersion
{
    public static final int NUMBER = ReleaseBounds.number(NeoForgeRuntime.minecraftVersion());

    private LegacyVersion()
    {
    }
}
