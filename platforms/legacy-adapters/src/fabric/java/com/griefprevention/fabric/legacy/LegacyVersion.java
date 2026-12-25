package com.griefprevention.fabric.legacy;

import com.griefprevention.compat.ReleaseBounds;
import net.fabricmc.loader.api.FabricLoader;

/** The running Minecraft release as a number that compares, for generated code to branch on. */
public final class LegacyVersion
{
    public static final int NUMBER = ReleaseBounds.number(FabricLoader.getInstance().getModContainer("minecraft")
            .orElseThrow(IllegalStateException::new).getMetadata().getVersion().getFriendlyString());

    private LegacyVersion()
    {
    }
}
