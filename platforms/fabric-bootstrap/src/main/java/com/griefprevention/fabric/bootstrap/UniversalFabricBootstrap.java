package com.griefprevention.fabric.bootstrap;

import com.griefprevention.compat.AdapterCheck;
import com.griefprevention.compat.ReleaseBounds;
import net.fabricmc.api.ModInitializer;

import java.util.List;

public final class UniversalFabricBootstrap implements ModInitializer
{
    /**
     * When true, loads every class the selected adapter's mixins target during startup, and every
     * class of the adapter. Mixins otherwise apply lazily, the first time the game touches a target,
     * so a broken injection point would stay hidden until that moment. The boot smoke tests set this.
     */
    static final String VERIFY_MIXINS_PROPERTY = "griefprevention3d.verifyMixins";
    private static final String FABRIC_API = "net/fabricmc/fabric/";

    @Override
    public void onInitialize()
    {
        FabricAdapters.Selection selection = FabricAdapters.current();
        FabricAdapter adapter = selection.selected();
        if (adapter == null)
        {
            throw selection.unavailable();
        }
        requireFabricApi(selection.minecraftVersion());

        try
        {
            Object candidate = Class.forName(adapter.entrypoint(), true, this.getClass().getClassLoader())
                    .getDeclaredConstructor()
                    .newInstance();
            if (!(candidate instanceof FabricPlatformAdapter))
            {
                throw new IllegalStateException(
                        "Fabric adapter " + adapter.entrypoint() + " does not implement the bootstrap contract."
                );
            }
            ((FabricPlatformAdapter) candidate).onInitialize();
        }
        catch (NoClassDefFoundError missing)
        {
            if (String.valueOf(missing.getMessage()).contains(FABRIC_API))
            {
                throw new IllegalStateException(
                        "GriefPrevention3D needs a more recent Fabric API. "
                                + howToGetFabricApi(selection.minecraftVersion()),
                        missing
                );
            }
            throw missing;
        }
        catch (ReflectiveOperationException exception)
        {
            throw new IllegalStateException(
                    "Could not load the GriefPrevention3D Fabric adapter " + adapter
                            + " for Minecraft " + selection.minecraftVersion() + ".",
                    exception
            );
        }

        if (Boolean.getBoolean(VERIFY_MIXINS_PROPERTY))
        {
            verifyMixins(adapter);
            int classes = AdapterCheck.verify(this.getClass(), adapter.rootPackage(), selection.otherPackages(),
                    ReleaseBounds.number(selection.minecraftVersion()));
            System.out.println("GriefPrevention3D verified " + classes + " class(es) for " + adapter + ".");
        }
    }

    /**
     * fabric.mod.json cannot ask for Fabric API: what it is called, and which modules it has, depends
     * on the Minecraft release. All of them have this event.
     */
    private void requireFabricApi(String minecraftVersion)
    {
        if (this.getClass().getClassLoader().getResource(FABRIC_API + "api/event/player/UseBlockCallback.class") == null)
        {
            throw new IllegalStateException(
                    "GriefPrevention3D needs Fabric API. " + howToGetFabricApi(minecraftVersion));
        }
    }

    private static String howToGetFabricApi(String minecraftVersion)
    {
        return "Put the latest one for Minecraft " + minecraftVersion
                + " from https://modrinth.com/mod/fabric-api in the mods folder.";
    }

    private void verifyMixins(FabricAdapter adapter)
    {
        List<String> targets = AdapterMixinGate.appliedTargets();
        if (targets.isEmpty())
        {
            throw new IllegalStateException("No GriefPrevention3D mixins were enabled for " + adapter + ".");
        }

        ClassLoader loader = this.getClass().getClassLoader();
        for (String target : targets)
        {
            try
            {
                // Loading without initializing still runs the mixin transformer.
                Class.forName(target, false, loader);
            }
            catch (ClassNotFoundException exception)
            {
                throw new IllegalStateException("Mixin target " + target + " is missing.", exception);
            }
        }
        System.out.println("GriefPrevention3D verified " + targets.size() + " mixin target(s) for " + adapter + ".");
    }
}
