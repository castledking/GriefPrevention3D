package com.griefprevention.fixture;

import net.minecraft.entity.item.EntityBoat;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.entity.projectile.EntityLargeFireball;
import net.minecraft.entity.projectile.EntitySmallFireball;
import net.minecraft.init.Blocks;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.griefprevention.fixture.ForgeFixture.check;

/** Run vanilla ignition ticks in the fixture world and inspect the actual destinations. */
final class IgnitionProbe
{
    private final WorldServer world;
    private final List<String> failures = new ArrayList<>();
    private int checks;

    private IgnitionProbe(WorldServer world) { this.world = world; }

    static void verify(WorldServer world, String phase, EntityPlayer owner, EntityPlayer guest)
    {
        IgnitionProbe probe = new IgnitionProbe(world);
        switch (phase)
        {
            case "boundary":
                probe.mixedLava();
                probe.target(4, 60, 1, false);
                probe.target(5, 60, 1, true);
                probe.target(14, 60, 1, true);
                probe.fireball(4, 60, 1, owner, true);
                probe.fireball(4, 60, 1, guest, false);
                EntityPlayer fake = FakePlayerFactory.get(world, owner.func_146103_bH());
                probe.fireball(4, 60, 1, fake, false);
                probe.boat(4, null, false);
                probe.boat(5, null, true);
                probe.boat(4, owner, true);
                probe.boat(4, guest, false);
                probe.boat(4, fake, false);
                break;
            case "3d":
                for (int y : new int[]{3, 4, 6, 7}) probe.target(-2, y, 1, y == 3 || y == 7);
                break;
            case "shape":
                probe.target(42, 60, 45, false);
                probe.target(43, 60, 45, true);
                break;
            case "trusted":
            case "container":
                probe.fireball(4, 60, 1, guest, "trusted".equals(phase));
                probe.boat(4, guest, "trusted".equals(phase));
                break;
            default: throw new AssertionError(phase);
        }
        System.out.println("GP3D ignition " + phase + " checks=" + probe.checks + " failures=" + probe.failures);
        check(probe.failures.isEmpty(), "ignition " + phase + " " + probe.failures);
    }

    private static Random rolls(int... values)
    {
        return new Random() {
            private int i;
            @Override public int nextInt(int bound)
            {
                check(bound == 3 && i < values.length, "unexpected lava roll");
                return values[i++];
            }
        };
    }

    private void mixedLava()
    {
        // These cells are high above all other fixtures. First try the claimed plank west
        // of the source, then a wilderness plank east of it, all within the same tick.
        for (int x : new int[]{4, 6})
        {
            check(world.func_147437_c(x, 59, 1) && world.func_147437_c(x, 60, 1), "clear lava test area");
            world.func_147465_d(x, 59, 1, Blocks.field_150344_f, 0, 2);
        }
        world.func_147465_d(5, 59, 1, Blocks.field_150353_l, 0, 2);
        Blocks.field_150353_l.func_149674_a(world, 5, 59, 1, rolls(0, 0, 1, 2, 1, 0, 1));
        result("mixed lava", 4, 60, 1, false);
        result("mixed lava", 6, 60, 1, true);
        for (int x = 4; x <= 6; x++)
            for (int y = 59; y <= 60; y++) world.func_147465_d(x, y, 1, Blocks.field_150350_a, 0, 2);
    }

    private void target(int x, int y, int z, boolean allowed)
    {
        BlockSnapshot ground = BlockSnapshot.getBlockSnapshot(world, x, y - 1, z);
        BlockSnapshot source = BlockSnapshot.getBlockSnapshot(world, x + 1, y - 1, z);
        BlockSnapshot air = BlockSnapshot.getBlockSnapshot(world, x, y, z);
        try
        {
            // Each branch can ignite the block above the same plank west of the lava.
            for (int branch : new int[]{0, 1})
            {
                world.func_147465_d(x, y, z, Blocks.field_150350_a, 0, 2);
                world.func_147465_d(x, y - 1, z, Blocks.field_150344_f, 0, 2);
                world.func_147465_d(x + 1, y - 1, z, Blocks.field_150353_l, 0, 2);
                Blocks.field_150353_l.func_149674_a(world, x + 1, y - 1, z, rolls(branch, 0, 1, 0, 1, 0, 1));
                result("lava " + branch, x, y, z, allowed);
            }
        }
        finally
        {
            source.restore(true, false);
            ground.restore(true, false);
            air.restore(true, false);
        }
        fireball(x, y, z, null, allowed);
    }

    private void fireball(int x, int y, int z, EntityPlayer shooter, boolean allowed)
    {
        BlockSnapshot ground = BlockSnapshot.getBlockSnapshot(world, x, y - 1, z);
        BlockSnapshot air = BlockSnapshot.getBlockSnapshot(world, x, y, z);
        try
        {
            world.func_147465_d(x, y, z, Blocks.field_150350_a, 0, 2);
            world.func_147465_d(x, y - 1, z, Blocks.field_150348_b, 0, 2);
            EntitySmallFireball shot = new EntitySmallFireball(world);
            shot.field_70235_a = shooter;
            shot.func_70107_b(x + .5, y + .75, z + .5);
            shot.field_70181_x = -1.5;
            shot.func_70071_h_();
            check(shot.field_70128_L, "fireball reached the supporting block");
            result("fireball " + (shooter == null ? "unowned" : shooter.getClass().getSimpleName()), x, y, z, allowed);
        }
        finally
        {
            ground.restore(true, false);
            air.restore(true, false);
        }
    }

    private void boat(int x, EntityPlayer shooter, boolean allowed)
    {
        for (EntityFireball shot : new EntityFireball[]{new EntitySmallFireball(world), new EntityLargeFireball(world)})
        {
            EntityBoat boat = new EntityBoat(world, x + .5, 94, 1.5);
            check(world.func_72838_d(boat), "boat spawn");
            shot.field_70235_a = shooter;
            shot.func_70107_b(x + .5, 96, 1.5);
            shot.field_70181_x = -2.5;
            shot.func_70071_h_();
            check(shot.field_70128_L, "fireball reached the boat");
            checks++;
            if (boat.field_70128_L != allowed || (!allowed && boat.func_70271_g() != 0))
                failures.add(shot.getClass().getSimpleName() + " boat x=" + x + " from "
                        + (shooter == null ? "unowned" : shooter.getClass().getSimpleName())
                        + " expected destruction=" + allowed);
            boat.func_70106_y();
        }
    }

    private void result(String source, int x, int y, int z, boolean allowed)
    {
        checks++;
        if (world.func_147439_a(x, y, z) != (allowed ? Blocks.field_150480_ab : Blocks.field_150350_a))
            failures.add(source + " " + x + "," + y + "," + z + " expected fire=" + allowed);
    }
}
