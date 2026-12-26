package com.griefprevention.fabric.bootstrap;

import com.griefprevention.compat.AdapterCheck;
import com.griefprevention.compat.ReleaseBounds;
import com.griefprevention.fabric.GriefPreventionModRuntime;
import com.griefprevention.fabric.ModPlatform;
import com.griefprevention.fabric.QuiltPlatform;
import net.fabricmc.api.ModInitializer;
import org.apache.logging.log4j.LogManager;

import java.util.List;

/** Quilt implements the loader entrypoint itself. No Fabric API module is required. */
public final class QuiltEntrypoint implements ModInitializer
{
    @Override public void onInitialize()
    {
        FabricAdapters.Selection selection = FabricAdapters.current();
        if (selection.selected() == null) throw selection.unavailable();
        QuiltPlatform platform = new QuiltPlatform();
        GriefPreventionModRuntime.initialize(platform, LogManager.getLogger(ModPlatform.MOD_ID));
        if (Boolean.getBoolean("griefprevention3d.verifyMixins"))
        {
            List<String> targets = AdapterMixinGate.appliedTargets();
            if (targets.isEmpty()) throw new IllegalStateException("No Quilt mixins active");
            for (String target : targets)
            {
                try
                {
                    Class.forName(target, false, getClass().getClassLoader());
                }
                catch (ClassNotFoundException e)
                {
                    throw new IllegalStateException("Missing Quilt mixin target " + target, e);
                }
            }
            int classes = AdapterCheck.verify(getClass(), "com.griefprevention.fabric", List.of(),
                    ReleaseBounds.number(platform.minecraftVersion()));
            System.out.println("GriefPrevention3D verified " + classes + " classes and " + targets.size() + " Quilt mixin targets.");
        }
    }
}
