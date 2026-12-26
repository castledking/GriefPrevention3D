package com.griefprevention.fabric.bootstrap;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/** Java 8 boundary. Use the same adapter index as the mixin gate on every game version. */
public final class RangedQuiltBootstrap implements ModInitializer
{
    @Override public void onInitialize()
    {
        FabricAdapters.Selection selection = FabricAdapters.current();
        FabricAdapter adapter = selection.selected();
        if (adapter == null) throw selection.unavailable();
        if (!"quilt26_4".equals(adapter.tag()))
        {
            // This path also performs the version-specific Fabric API availability check.
            new UniversalFabricBootstrap().onInitialize();
            return;
        }

        // The older games can use an earlier Quilt Loader. Enforce the newer adapter's
        // minimum here because Fabric metadata has a single loader dependency per JAR.
        Version loader = FabricLoader.getInstance().getModContainer("quilt_loader")
                .orElseThrow(() -> new IllegalStateException("Quilt Loader is required")).getMetadata().getVersion();
        try
        {
            if (!VersionPredicate.parse(">=0.31.0-beta.9").test(loader))
                throw new IllegalStateException("Quilt Loader 0.31.0-beta.9 or newer is required on 26.4.x");
            Class<?> type = Class.forName(adapter.entrypoint(), true, getClass().getClassLoader());
            type.asSubclass(ModInitializer.class).getDeclaredConstructor().newInstance().onInitialize();
        }
        catch (VersionParsingException | ReflectiveOperationException e)
        {
            throw new IllegalStateException("Could not start the Quilt adapter for " + selection.minecraftVersion(), e);
        }
    }
}
