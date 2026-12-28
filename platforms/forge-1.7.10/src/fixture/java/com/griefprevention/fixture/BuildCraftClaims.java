package com.griefprevention.fixture;

import cpw.mods.fml.common.Loader;

import java.lang.reflect.Field;
import java.util.UUID;
import java.util.function.Consumer;

/** Edit live 3D claims without linking the Forge test mod to either host's plugin classes. */
final class BuildCraftClaims
{
    private final int x, z;
    private final Object store;
    private final Object world;
    private final Class<?> claim;

    BuildCraftClaims(int x, int z) throws ReflectiveOperationException
    {
        this.x = x;
        this.z = z;
        if (Loader.isModLoaded("griefprevention3d"))
        {
            Field field = Class.forName("com.griefprevention.forge.runtime.ForgeProtection").getDeclaredField("store");
            field.setAccessible(true);
            store = field.get(null);
            world = null;
            claim = null;
        }
        else
        {
            Class<?> bukkit = Class.forName("org.bukkit.Bukkit");
            Object plugins = bukkit.getMethod("getPluginManager").invoke(null);
            Object plugin = Class.forName("org.bukkit.plugin.PluginManager").getMethod("getPlugin", String.class)
                    .invoke(plugins, "GriefPrevention3D");
            store = plugin.getClass().getField("dataStore").get(plugin);
            claim = plugin.getClass().getClassLoader().loadClass("me.ryanhamshire.GriefPrevention.Claim");
            world = bukkit.getMethod("getWorld", String.class).invoke(null, "world");
        }
    }

    private Object at(int offset) throws ReflectiveOperationException
    {
        if (claim == null)
            return store.getClass().getMethod("at", String.class, int.class, int.class, int.class)
                    .invoke(store, "world", x, 6, z + offset);
        Class<?> location = Class.forName("org.bukkit.Location");
        Object point = location.getConstructor(Class.forName("org.bukkit.World"), double.class, double.class, double.class)
                .newInstance(world, (double) x, 6.0, (double) z + offset);
        return store.getClass().getMethod("getClaimAt", location, boolean.class, claim)
                .invoke(store, point, false, null);
    }

    void checkRadius(int radius) throws ReflectiveOperationException
    {
        // The two transport pipes straddle Z + 2 and Z + 3 after the resize.
        for (int offset : new int[]{0, 2, 3, 4})
            ForgeFixture.check((at(offset) != null) == (offset <= radius),
                    "expected radius " + radius + " at " + x + "," + z + " offset " + offset);
    }

    void create(int radius) throws ReflectiveOperationException
    {
        if (claim == null) command("3d", Integer.toString(radius), "5");
        else
        {
            Object result = store.getClass().getMethod("createClaim", Class.forName("org.bukkit.World"),
                    int.class, int.class, int.class, int.class, int.class, int.class,
                    UUID.class, claim, Long.class, Class.forName("org.bukkit.entity.Player"), boolean.class)
                    .invoke(store, world, x - radius, x + radius, 4, 8, z - radius, z + radius,
                            UUID.fromString("2046e8f1-4af6-4117-bc88-d278dbde241d"), null, null, null, true);
            ForgeFixture.check(result.getClass().getField("succeeded").getBoolean(result), "hybrid pipe claim at " + x);
            System.out.println("GP3D hybrid pipe claim at " + x);
        }
        checkRadius(radius);
    }

    void shrink() throws ReflectiveOperationException
    {
        checkRadius(4);
        if (claim == null) command("resize", "2");
        else
        {
            Object result = store.getClass().getMethod("resizeClaim", claim,
                    int.class, int.class, int.class, int.class, int.class, int.class, Class.forName("org.bukkit.entity.Player"))
                    .invoke(store, at(0), x - 2, x + 2, 4, 8, z - 2, z + 2, null);
            ForgeFixture.check(result.getClass().getField("succeeded").getBoolean(result), "resize at " + x);
        }
        checkRadius(2);
    }

    void delete() throws ReflectiveOperationException
    {
        checkRadius(2);
        if (claim == null) command("delete");
        else store.getClass().getMethod("deleteClaim", claim).invoke(store, at(0));
        checkRadius(-1);
    }

    private void command(String... args) throws ReflectiveOperationException
    {
        Class<?> type = store.getClass();
        // Keep each 9x9 claim within the default budget of a regular account.
        String name = z == 0 ? "PipeOwner" : x < 0 ? "PipeWest" : "PipeEast";
        UUID id = (UUID) type.getMethod("nameId", String.class).invoke(null, name);
        type.getMethod("join", UUID.class, String.class).invoke(store, id, name);
        try
        {
            Consumer<String> feedback = System.out::println;
            Consumer<Object> ignoreMarker = point -> {};
            Object handled = type.getMethod("command", UUID.class, boolean.class, String.class,
                    int.class, int.class, int.class, String[].class, Consumer.class, Consumer.class)
                    .invoke(store, id, false, "world", x, 4, z, args, feedback, ignoreMarker);
            ForgeFixture.check(Boolean.TRUE.equals(handled), args[0] + " pipe claim at " + x);
        }
        finally { type.getMethod("quit", UUID.class).invoke(store, id); }
    }
}
