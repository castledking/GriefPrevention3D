package com.griefprevention.fixture;

import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.PaintingEntity;
import net.minecraft.entity.projectile.EggEntity;
import net.minecraft.entity.projectile.FireballEntity;
import net.minecraft.entity.projectile.SnowballEntity;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.get;
import static com.griefprevention.fixture.Blocks.put;

/** Real block ticks and projectile collisions on opposite sides of the claim edge. */
final class ImpactProbe
{
    private final List<String> failures = new ArrayList<>();

    void expect(boolean success, String label)
    {
        if (!success) failures.add(label);
    }

    void verify()
    {
        if (!failures.isEmpty()) throw new AssertionError("Impact checks failed " + failures);
    }

    void lava(World world, int x, int y, int z, boolean protectedTarget)
    {
        // Each roll chooses the block west of the lava. 1.7.10 has an additional
        // ignition path above fuel when the initial number of upward steps is zero.
        for (int steps = 1; steps >= Blocks.MIN_LAVA_STEPS; steps--)
        {
            int count = steps;
            put(world, x, y - 1, z, 5, 0);
            put(world, x, y, z, 0, 0);
            put(world, x + 1, y - 1, z, 11, 0);
            byId(11).tick(world, x + 1, y - 1, z, new Random() {
                private int roll;
                @Override public int nextInt(int bound)
                {
                    if (bound != 3) throw new AssertionError("Unexpected lava random bound " + bound);
                    return roll++ == 0 ? count : (roll % 2 == 0 ? 0 : 1);
                }
            });
            int result = get(world, x, y, z);
            expect(result == (protectedTarget ? 0 : 51), "lava steps=" + count + " x=" + x + " y=" + y + " result=" + result);
            put(world, x + 1, y - 1, z, 0, 0);
            put(world, x, y, z, 0, 0);
            put(world, x, y - 1, z, 0, 0);
        }
    }

    void projectiles(World world, ServerPlayerEntity shooter, int x, boolean allowed)
    {
        Entity snow = shooter == null ? new SnowballEntity(world) : new SnowballEntity(world, shooter);
        EggEntity egg = egg(world, shooter, 1L); // No hatch during the painting check.
        painting(world, snow, x, 114, allowed, "snowball");
        painting(world, egg, x, 117, allowed, "egg");
        FireballEntity fireball = new FireballEntity(world);
        fireball.shooter = shooter;
        painting(world, fireball, x, 125, allowed, "fireball");
        Blocks.smallFireball(this, world, shooter, x, allowed);
    }

    private static EggEntity egg(World world, ServerPlayerEntity shooter, long seed)
    {
        return shooter == null ? new EggEntity(world) {{ random.setSeed(seed); }}
                : new EggEntity(world, shooter) {{ random.setSeed(seed); }};
    }

    void hatch(World world, ServerPlayerEntity shooter, boolean allowed)
    {
        // The chick appears at the egg's last position, on the opposite side of
        // the boundary from the block hit. Test both directions and both brood sizes.
        for (int count : new int[]{1, 4})
        {
            int z = count == 1 ? 107 : 109;
            for (int x : new int[]{11, 12})
            {
                int wall = x == 11 ? 12 : 11;
                put(world, x, 97, z, 0, 0);
                put(world, wall, 97, z, 1, 0);
                EggEntity shot = egg(world, shooter, count == 1 ? 4096L : 4104L);
                shot.setPosition(x + 0.5, 97.5, z + 0.5);
                shot.velocityX = wall - x;
                shot.velocityY = shot.velocityZ = 0;
                int first = world.entities.size();
                shot.tick();
                int chicks = 0;
                for (int i = first; i < world.entities.size(); i++)
                {
                    Entity spawned = (Entity) world.entities.get(i);
                    if (!Blocks.CHICKEN.isInstance(spawned)) continue;
                    expect(spawned.x == x + 0.5 && spawned.z == z + 0.5, "unexpected hatch location");
                    chicks++;
                    spawned.remove();
                }
                expect(shot.removed && chicks == (allowed || x == 12 ? count : 0),
                        "egg hatch x=" + x + " roll=" + count + " chicks=" + chicks);
                put(world, wall, 97, z, 0, 0);
            }
        }
    }

    void painting(World world, Entity projectile, int x, int y, boolean allowed, String type)
    {
        put(world, x, y, 108, 1, 0);
        PaintingEntity painting = new PaintingEntity(world, x, y, 108, 0);
        painting.setPosition(x + 0.5, y + 0.5, 109.5);
        if (!world.addEntity(painting)) throw new AssertionError("painting spawn");
        projectile.setPosition(x + 2.5, y + 0.5, 109.5);
        projectile.velocityX = -2.25;
        projectile.velocityY = projectile.velocityZ = 0;
        projectile.tick();
        expect(projectile.removed && painting.removed == allowed, type + " x=" + x
                + " projectile gone=" + projectile.removed + " painting gone=" + painting.removed);
        painting.remove();
        put(world, x, y, 108, 0, 0);
    }
}
