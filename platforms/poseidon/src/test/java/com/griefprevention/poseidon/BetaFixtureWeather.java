package com.griefprevention.poseidon;

import net.minecraft.server.BiomeBase;
import net.minecraft.server.WorldChunkManager;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.PigZapEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** Disposable-world weather controls. The clients are below both elevated test sites. */
final class BetaFixtureWeather implements Listener
{
    private final BetaFixture plugin;
    private final Player player;
    private final World world;
    private final net.minecraft.server.World level;
    private final Set<String> events = new HashSet<>();
    private final Set<String> zaps = new HashSet<>();
    private final Set<Entity> replacements = new HashSet<>();
    private Pig claimed, outside;

    BetaFixtureWeather(BetaFixture plugin, Player player)
    {
        this.plugin = plugin;
        this.player = player;
        this.world = player.getWorld();
        this.level = ((CraftWorld) world).getHandle();
    }

    void run()
    {
        plugin.getServer().getPluginManager().registerEvent(Event.Type.BLOCK_IGNITE, this, (listener, raw) -> {
            BlockIgniteEvent event = (BlockIgniteEvent) raw;
            Block block = event.getBlock();
            if (target(block)) events.add("ignite-" + event.getCause() + ":" + block.getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, plugin);
        plugin.getServer().getPluginManager().registerEvent(Event.Type.BLOCK_BURN, this, (listener, raw) -> {
            BlockBurnEvent event = (BlockBurnEvent) raw;
            if (target(event.getBlock())) events.add("burn:" + event.getBlock().getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, plugin);
        plugin.getServer().getPluginManager().registerEvent(Event.Type.BLOCK_SPREAD, this, (listener, raw) -> {
            BlockSpreadEvent event = (BlockSpreadEvent) raw;
            if (target(event.getBlock()) && event.getNewState().getTypeId() == 51)
                events.add("spread:" + event.getBlock().getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, plugin);
        plugin.getServer().getPluginManager().registerEvent(Event.Type.PIG_ZAP, this, (listener, raw) -> {
            PigZapEvent event = (PigZapEvent) raw;
            if (event.getEntity() != claimed && event.getEntity() != outside) return;
            zaps.add(event.getLightning().getLocation().getBlockX() + "->"
                    + event.getEntity().getLocation().getBlockX() + "=" + event.isCancelled());
            if (!event.isCancelled()) replacements.add(event.getPigZombie());
        }, Event.Priority.Monitor, plugin);
        world.setStorm(true);
        // Rain intensity ramps up over several ticks before it affects fire.
        plugin.getServer().getScheduler().scheduleSyncDelayedTask(plugin, this::lightning, 30);
    }

    private boolean target(Block block)
    {
        return block.getWorld() == world && block.getY() == 121 && block.getZ() == 100
                && (block.getX() == 104 || block.getX() == 114);
    }

    private void lightning()
    {
        claimed = pig(104);
        outside = pig(114);
        for (int x : new int[]{104, 114})
        {
            world.getBlockAt(x, 120, 100).setTypeId(87);
            if (!level.s(x, 121, 100)) throw new AssertionError("No rain at " + x + " in " + world.getBiome(x, 100)
                    + ", storm=" + world.hasStorm() + ", wet=" + level.v() + ", height=" + level.e(x, 100));
        }
        // Original servers normally set this difficulty field to 1. Level 2 also
        // attempts ignition immediately, before the lightning entity starts ticking.
        int difficulty = level.spawnMonsters;
        try
        {
            level.spawnMonsters = 2;
            for (int x : new int[]{104, 114})
                world.strikeLightning(new Location(world, x + 0.5, 121, 100.5));
            // A second bolt within range of the claimed pig strikes in wilderness.
            world.strikeLightning(new Location(world, 106.5, 121, 102.5));
        }
        finally
        {
            level.spawnMonsters = difficulty;
        }
        checkLightning("initial");
        // Remove the wilderness fire so a second ignition proves a later flash ran.
        world.getBlockAt(114, 121, 100).setTypeId(0);
        events.clear();
        plugin.getServer().getScheduler().scheduleSyncDelayedTask(plugin, () -> {
            checkLightning("later");
            checkPigs();
            try
            {
                checkFire("Roofed fire in rain", true);
                monitorPrecipitation();
                storm(BiomeBase.DESERT);
                storm(BiomeBase.TUNDRA);
            }
            finally
            {
                world.setStorm(false);
            }
            player.sendMessage("weather=lightning, pigs, rain, tundra, desert, meltwater");
        }, 38);
    }

    private Pig pig(int x)
    {
        // Keep the pig in range of the bolt but clear of its fire.
        for (int i = x - 1; i <= x + 1; i++)
            for (int z = 101; z <= 103; z++)
                for (int y = 120; y <= 122; y++)
                    world.getBlockAt(i, y, z).setTypeId(y > 120 && i == x && z == 102 ? 0 : 1);
        return world.spawn(new Location(world, x + 0.5, 121, 102.5), Pig.class);
    }

    private void checkPigs()
    {
        if (!zaps.equals(new HashSet<>(Arrays.asList("104->104=true", "106->104=true", "114->114=false")))
                || claimed.isDead() || !outside.isDead() || replacements.size() != 1 || !world.getEntities().containsAll(replacements))
            throw new AssertionError("Lightning pig changes " + zaps + ", dead=" + claimed.isDead() + "," + outside.isDead()
                    + ", replacements=" + replacements.size());
        plugin.getServer().getLogger().info("[GP3DTestFixture] Pig zaps " + zaps + ", replacements=1");
        claimed.remove();
        replacements.forEach(Entity::remove);
    }

    private void checkLightning(String phase)
    {
        int inside = world.getBlockTypeIdAt(104, 121, 100);
        int outside = world.getBlockTypeIdAt(114, 121, 100);
        if (!events.equals(new HashSet<>(Arrays.asList("ignite-LIGHTNING:104=true", "ignite-LIGHTNING:114=false")))
                || inside != 0 || outside != 51)
            throw new AssertionError(phase + " lightning " + events + " became " + inside + "," + outside);
        plugin.getServer().getLogger().info("[GP3DTestFixture] " + phase + " lightning " + events);
    }

    private void checkFire(String climate, boolean rain)
    {
        events.clear();
        for (int x : new int[]{104, 114}) fire(x, rain);
        if (!events.equals(new HashSet<>(Arrays.asList("ignite-SPREAD:104=true", "ignite-SPREAD:114=false",
                "spread:114=false", "burn:104=true", "burn:114=false"))))
            throw new AssertionError(climate + " events " + events);
        plugin.getServer().getLogger().info("[GP3DTestFixture] " + climate + " " + events);
    }

    private void fire(int x, boolean rain)
    {
        // Use the host's fire tick with favorable burn and spread rolls.
        Random rolls = new Random() {
            @Override public int nextInt(int bound) { return 0; }
        };
        Block target = world.getBlockAt(x, 121, 100);
        Block fuel = target.getRelative(-1, 0, 0);
        Block fire = target.getRelative(1, 0, 0);
        Block base = fire.getRelative(0, -1, 0);
        target.setTypeId(0);
        fuel.setTypeId(35);
        target.getRelative(0, -1, 0).setTypeId(87);
        base.setTypeId(1);
        fire.setTypeId(51);
        if (!level.v() || level.e(x, 100) != 121 || level.e(x + 1, 100) != 121
                || level.s(x, 121, 100) != rain || level.s(x + 1, 121, 100) != rain || fire.getTypeId() != 51)
            throw new AssertionError("Expected exposed fire with rain=" + rain + " at " + x);
        net.minecraft.server.Block.FIRE.a(level, x + 1, 121, 100, rolls);
        if (fire.getTypeId() != (rain ? 0 : 51))
            throw new AssertionError("Exposed fire on stone with rain=" + rain + " at " + x);

        base.setTypeId(87);
        fire.setTypeId(51);
        if (rain)
        {
            int before = events.size();
            net.minecraft.server.Block.FIRE.a(level, x + 1, 121, 100, rolls);
            if (fire.getTypeId() != 51 || target.getTypeId() != 0 || events.size() != before)
                throw new AssertionError("Expected rain to stop spread from exposed netherrack at " + x);
            for (int i = x - 1; i <= x + 1; i++)
                for (int z = 99; z <= 101; z++) world.getBlockAt(i, 123, z).setTypeId(1);
        }
        if (!level.v() || level.s(x, 121, 100) || level.s(x + 1, 121, 100))
            throw new AssertionError("Expected dry fire during storm at " + x);
        net.minecraft.server.Block.FIRE.a(level, x + 1, 121, 100, rolls);
        if (target.getTypeId() != (x == 104 ? 0 : 51)) throw new AssertionError("Fire spread at " + x);
        target.setTypeId(35);
        net.minecraft.server.Block.FIRE.a(level, x + 1, 121, 100, rolls);
        if (target.getTypeId() != (x == 104 ? 35 : 51)) throw new AssertionError("Wool burn at " + x);
        for (int i = x - 1; i <= x + 1; i++)
            for (int z = 99; z <= 103; z++)
                for (int y = 120; y <= 123; y++) world.getBlockAt(i, y, z).setTypeId(0);
    }

    private void monitorPrecipitation()
    {
        plugin.getServer().getPluginManager().registerEvent(Event.Type.BLOCK_FORM, this, (listener, raw) -> {
            BlockFormEvent event = (BlockFormEvent) raw;
            if (lane(event.getBlock())) events.add("form:" + event.getBlock().getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, plugin);
        plugin.getServer().getPluginManager().registerEvent(Event.Type.BLOCK_FADE, this, (listener, raw) -> {
            BlockFadeEvent event = (BlockFadeEvent) raw;
            if (lane(event.getBlock())) events.add("fade:" + event.getBlock().getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, plugin);
        plugin.getServer().getPluginManager().registerEvent(Event.Type.BLOCK_FROMTO, this, (listener, raw) -> {
            BlockFromToEvent event = (BlockFromToEvent) raw;
            if (lane(event.getBlock()) && event.getToBlock().getX() == event.getBlock().getX() - 1)
                events.add("flow:" + event.getToBlock().getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, plugin);
    }

    private boolean lane(Block block)
    {
        return block.getWorld() == world && block.getY() == 121 && block.getZ() == 98
                && (block.getX() == 104 || block.getX() == 105 || block.getX() == 120 || block.getX() == 121);
    }

    private void storm(BiomeBase biome)
    {
        // Keep the original world and claim. Override biome lookup only on the two test sites
        // during these synchronous ticks. The host decides precipitation and fire behavior.
        WorldChunkManager original = level.worldProvider.b;
        Set<Integer> sampled = new HashSet<>();
        try
        {
            level.worldProvider.b = new WorldChunkManager(level) {
                @Override public BiomeBase getBiome(int x, int z)
                {
                    if (x < 102 || x > 122 || z < 97 || z > 101) return original.getBiome(x, z);
                    if (z == 98) sampled.add(x);
                    return biome;
                }
            };
            boolean cold = biome == BiomeBase.TUNDRA;
            checkFire(cold ? "Open tundra fire" : "Open desert fire", false);
            precipitation(cold, 0, false, sampled);
            precipitation(cold, 0, true, sampled);
            if (cold) precipitation(true, 1, true, sampled);
        }
        finally
        {
            level.worldProvider.b = original;
        }
    }

    private void precipitation(boolean cold, int offset, boolean water, Set<Integer> sampled)
    {
        int left = 104 + offset, right = 120 + offset;
        int[] columns = {left, right};
        String label = (cold ? "Tundra" : "Desert") + (water ? " water" : " stone") + " at " + left + "," + right;
        for (int x : columns)
        {
            for (int i = x - 1; i <= x + 1; i++)
                for (int z = 97; z <= 99; z++)
                {
                    world.getBlockAt(i, 120, z).setTypeId(1);
                    world.getBlockAt(i, 121, z).setTypeId(1);
                }
            world.getBlockAt(x, 121, 98).setTypeIdAndData(water ? 9 : 0, (byte) 0, false);
        }
        events.clear();
        sampled.clear();
        flushLighting();
        precipitationTick(left);
        if (!sampled.containsAll(Arrays.asList(left, right))) throw new AssertionError(label + " sampled " + sampled);
        Set<String> expected = new HashSet<>();
        for (int x : columns)
        {
            Block block = world.getBlockAt(x, 121, 98);
            int id = water ? (cold ? 79 : 9) : (cold ? 78 : 0);
            if (block.getTypeId() != id) throw new AssertionError(label + " became " + block.getTypeId() + " at " + x);
            if (!cold) continue;
            expected.add("form:" + x + "=false");
            net.minecraft.server.Block.byId[id].a(level, x, 121, 98, level.random);
            if (block.getTypeId() != id) throw new AssertionError(label + " premature thaw at " + x);
            block.getRelative(1, 0, 0).setTypeId(89);
            flushLighting();
            net.minecraft.server.Block.byId[id].a(level, x, 121, 98, level.random);
            expected.add("fade:" + x + "=false");
            if (block.getTypeId() != (water ? 9 : 0))
                throw new AssertionError(label + " thaw at " + x + " became " + block.getTypeId()
                        + " block light=" + level.a(net.minecraft.server.EnumSkyBlock.BLOCK, x, 121, 98));
            if (offset == 1)
            {
                Block gate = block.getRelative(-1, 0, 0);
                gate.setTypeId(0);
                if (block.getTypeId() != 8) throw new AssertionError("Meltwater did not start flowing at " + x);
                net.minecraft.server.Block.WATER.a(level, x, 121, 98, level.random);
                expected.add("flow:" + (x - 1) + "=" + (x == left));
                if (gate.getTypeId() != (x == left ? 0 : 8))
                    throw new AssertionError("Meltwater at " + x + " became " + gate.getTypeId());
            }
        }
        if (!events.equals(expected)) throw new AssertionError(label + " events " + events);
        plugin.getServer().getLogger().info("[GP3DTestFixture] " + label + " " + events);
        for (int x : columns)
            for (int i = x - 1; i <= x + 1; i++)
                for (int z = 97; z <= 99; z++)
                    for (int y = 121; y >= 120; y--) world.getBlockAt(i, y, z).setTypeId(0);
    }

    private void flushLighting()
    {
        // Beta defers block light updates, including extinguished fires from the previous lane.
        for (int i = 0; i < 1000; i++) if (!level.doLighting()) return;
        throw new AssertionError("Block light did not settle");
    }

    private void precipitationTick(int x)
    {
        // Beta checks one in 16 chunk ticks, then advances g = 3*g + 1013904223 and
        // samples local X/Z from bits 2..5 and 10..13. Both lanes share local coordinates.
        Random original = level.random;
        try
        {
            Field seed = net.minecraft.server.World.class.getDeclaredField("g");
            seed.setAccessible(true);
            int saved = seed.getInt(level);
            Method tick = net.minecraft.server.World.class.getDeclaredMethod("j");
            tick.setAccessible(true);
            int coords = ((x & 15) << 2) | ((98 & 15) << 10);
            int previous = (coords - 1013904223) * 0xaaaaaaab; // inverse of 3 modulo 2^32
            level.random = new Random(1) {
                private boolean afterLightningRoll;

                @Override public int nextInt(int bound)
                {
                    // Ignore unrelated nextInt(16) calls from random block ticks.
                    boolean precipitation = afterLightningRoll && bound == 16;
                    afterLightningRoll = bound == 100000;
                    if (!precipitation) return super.nextInt(bound);
                    try { seed.setInt(level, previous); }
                    catch (IllegalAccessException failure) { throw new AssertionError(failure); }
                    return 0;
                }
            };
            try { tick.invoke(level); }
            finally { seed.setInt(level, saved); }
        }
        catch (ReflectiveOperationException failure)
        {
            throw new AssertionError("Cannot drive Beta weather tick", failure);
        }
        finally
        {
            level.random = original;
        }
    }
}
