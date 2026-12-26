package com.griefprevention.poseidon;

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
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.PigZapEvent;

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
            events.clear();
            for (int x : new int[]{104, 114}) rain(x);
            if (!events.equals(new HashSet<>(Arrays.asList("ignite-SPREAD:104=true", "ignite-SPREAD:114=false",
                    "spread:114=false", "burn:104=true", "burn:114=false"))))
                throw new AssertionError("Unexpected rain events " + events);
            plugin.getServer().getLogger().info("[GP3DTestFixture] Roofed fire in rain " + events);
            world.setStorm(false);
            player.sendMessage("weather=lightning, pigs, rain and roofed fire");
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

    private void rain(int x)
    {
        // Use the host's fire tick with favorable burn and spread rolls. The same rain
        // falls on both lanes. A roof is the only change between spread attempts.
        Random rolls = new Random() {
            @Override public int nextInt(int bound) { return 0; }
        };
        Block target = world.getBlockAt(x, 121, 100);
        Block fuel = target.getRelative(-1, 0, 0);
        Block fire = target.getRelative(1, 0, 0);
        Block base = fire.getRelative(0, -1, 0);
        target.setTypeId(0);
        fuel.setTypeId(35);
        base.setTypeId(1);
        fire.setTypeId(51);
        if (!level.s(x, 121, 100) || !level.s(x + 1, 121, 100) || fire.getTypeId() != 51)
            throw new AssertionError("Missing rain or fire at " + x);
        net.minecraft.server.Block.FIRE.a(level, x + 1, 121, 100, rolls);
        if (fire.getTypeId() != 0) throw new AssertionError("Exposed fire did not go out at " + x);

        base.setTypeId(87);
        fire.setTypeId(51);
        int before = events.size();
        net.minecraft.server.Block.FIRE.a(level, x + 1, 121, 100, rolls);
        if (fire.getTypeId() != 51 || target.getTypeId() != 0 || events.size() != before)
            throw new AssertionError("Expected rain to stop spread from exposed netherrack at " + x);

        for (int i = x - 1; i <= x + 1; i++)
            for (int z = 99; z <= 101; z++) world.getBlockAt(i, 123, z).setTypeId(1);
        if (!level.v() || level.s(x, 121, 100)) throw new AssertionError("Missing rain shelter at " + x);
        net.minecraft.server.Block.FIRE.a(level, x + 1, 121, 100, rolls);
        if (target.getTypeId() != (x == 104 ? 0 : 51)) throw new AssertionError("Roofed spread at " + x);
        target.setTypeId(35);
        net.minecraft.server.Block.FIRE.a(level, x + 1, 121, 100, rolls);
        if (target.getTypeId() != (x == 104 ? 35 : 51)) throw new AssertionError("Roofed wool burn at " + x);
        for (int i = x - 1; i <= x + 1; i++)
            for (int z = 99; z <= 103; z++)
                for (int y = 120; y <= 123; y++) world.getBlockAt(i, y, z).setTypeId(0);
    }
}
