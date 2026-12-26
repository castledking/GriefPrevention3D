package com.griefprevention.tests;

import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Pig;
import org.bukkit.entity.PigZombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PigZapEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Each real bolt reaches both pens. Only the pig at x=3 is in the owner's claim. */
final class LegacyLightningProbe implements Listener {
    private final LegacyProtectionProbe probe;
    private final GriefPrevention gp;
    private final World world;
    private final boolean monsters, animals;
    private final String fire, spawning;
    private final Map<Pig, Set<PigZombie>> replacements = new HashMap<>();
    private final Map<Pig, Boolean> cancelled = new HashMap<>();
    private final Map<Pig, LightningStrike> targets = new HashMap<>();

    LegacyLightningProbe(LegacyProtectionProbe probe, GriefPrevention gp, World world) {
        this.probe = probe;
        this.gp = gp;
        this.world = world;
        monsters = world.getAllowMonsters();
        animals = world.getAllowAnimals();
        fire = world.getGameRuleValue("doFireTick");
        spawning = world.getGameRuleValue("doMobSpawning");
    }

    void start() {
        if (!gp.config_claims_protectCreatures) throw new AssertionError("Expect creature protection");
        probe.getServer().getPluginManager().registerEvents(this, probe);
        // Permit the resulting pig zombies, without unrelated spawns or lightning fires.
        world.setGameRuleValue("doMobSpawning", "false");
        world.setGameRuleValue("doFireTick", "false");
        world.setSpawnFlags(true, true);
        strike(3, 24);
        strike(1, 40);
        probe.getServer().getScheduler().scheduleSyncDelayedTask(probe, () -> {
            verify(true);
            gp.config_claims_protectCreatures = false;
            strike(3, 24);
            probe.getServer().getScheduler().scheduleSyncDelayedTask(probe, () -> {
                verify(false);
                gp.config_claims_protectCreatures = true;
                world.setSpawnFlags(monsters, animals);
                world.setGameRuleValue("doFireTick", fire);
                world.setGameRuleValue("doMobSpawning", spawning);
                HandlerList.unregisterAll(this);
                probe.getLogger().info("GP3D_PROBE_OK lightning");
            }, 40L);
        }, 40L);
    }

    private void strike(int x, int y) {
        pens(y, Material.STONE);
        Pig claimed = world.spawn(new Location(world, 3.5, y, 10.5), Pig.class);
        Pig outside = world.spawn(new Location(world, 1.5, y, 10.5), Pig.class);
        if (gp.dataStore.getClaimAt(claimed.getLocation(), false, null) == null
                || gp.dataStore.getClaimAt(outside.getLocation(), false, null) != null)
            throw new AssertionError("Pig pens must straddle the claim");
        LightningStrike bolt = world.strikeLightning(new Location(world, x + 0.5, y, 10.5));
        targets.put(claimed, bolt);
        targets.put(outside, bolt);
    }

    private void pens(int y, Material material) {
        for (int i = 0; i <= 4; i++) {
            for (int z = 9; z <= 11; z++) {
                for (int j = y - 1; j <= y + 1; j++) {
                    if (j < y || z != 10 || i % 2 == 0) world.getBlockAt(i, j, z).setType(material);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onZap(PigZapEvent event) {
        Pig pig = event.getEntity();
        if (!targets.containsKey(pig)) return;
        // CraftBukkit can wrap the same lightning entity twice.
        if (event.getLightning().getEntityId() != targets.get(pig).getEntityId()) throw new AssertionError("Wrong bolt");
        Boolean previous = cancelled.put(pig, event.isCancelled());
        if (previous != null && previous != event.isCancelled()) throw new AssertionError("Inconsistent flashes");
        replacements.computeIfAbsent(pig, ignored -> new HashSet<>()).add(event.getPigZombie());
    }

    private void verify(boolean protectedCreatures) {
        boolean passed = true;
        Set<Entity> living = new HashSet<>(world.getEntities());
        for (Map.Entry<Pig, LightningStrike> target : targets.entrySet()) {
            Pig pig = target.getKey();
            LightningStrike bolt = target.getValue();
            int x = pig.getLocation().getBlockX();
            boolean protectedPig = protectedCreatures && x == 3;
            // The host constructs a new replacement before dispatching each zap,
            // even when the event is cancelled. Check which ones actually spawned.
            Set<PigZombie> spawned = replacements.getOrDefault(pig, new HashSet<>());
            spawned.removeIf(zombie -> zombie.isDead() || !living.contains(zombie));
            probe.getLogger().info("GP3D_PIG_ZAP protect=" + protectedCreatures + " bolt=" + bolt.getLocation().getBlockX()
                    + " pig=" + x + " cancelled=" + cancelled.get(pig) + " dead=" + pig.isDead() + " zombies=" + spawned.size());
            passed &= bolt.isDead() && Boolean.valueOf(protectedPig).equals(cancelled.get(pig))
                    && (protectedPig ? !pig.isDead() && living.contains(pig) && spawned.isEmpty() : pig.isDead() && spawned.size() == 1);
            pig.remove();
            spawned.forEach(Entity::remove);
        }
        pens(24, Material.AIR);
        if (protectedCreatures) pens(40, Material.AIR);
        if (!passed) throw new AssertionError("Pig lightning conversion, ProtectCreatures=" + protectedCreatures);
        targets.clear();
        replacements.clear();
        cancelled.clear();
    }
}
