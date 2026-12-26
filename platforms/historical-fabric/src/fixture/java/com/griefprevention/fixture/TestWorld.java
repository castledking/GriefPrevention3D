package com.griefprevention.fixture;

import com.griefprevention.fixture.mixin.PlayerAccess;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.explosion.Explosion;

import java.util.Random;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.get;
import static com.griefprevention.fixture.Blocks.put;

/** Test-only mod. Exercise the game's own methods, with an unclaimed positive control per scenario. */
public final class TestWorld
{
    public static void run(ServerPlayerEntity player, String action)
    {
        World world = player.world;
        switch (action)
        {
            case "prepare":
                for (int x = 7; x <= 10; x++)
                {
                    put(world, x, 103, 108, 1, 0);
                    put(world, x, 104, 108, 0, 0);
                    put(world, x, 105, 108, 0, 0);
                }
                put(world, 8, 103, 109, 1, 0);
                put(world, 8, 104, 109, 54, 0);
                put(world, 8, 105, 109, 0, 0);
                player.inventory.items[player.inventory.selectedSlot] = null;
                player.networkHandler.teleport(8.5, 104, 108.5, 0, 0);
                break;
            case "stick":
                player.inventory.items[player.inventory.selectedSlot] = Blocks.stick();
                break;
            case "environment":
                // A machine copying the owner's name or profile has no authenticated session.
                ServerPlayerEntity synthetic = Blocks.syntheticOwner(world);
                mine(synthetic, 10, 104, 108, false);
                put(world, 10, 104, 108, 0, 0);
                Blocks.place(synthetic);
                check(world.isAir(10, 104, 108), "synthetic owner placement");
                environment(world, 12, true);
                environment(world, 24, false);
                break;
            case "denied":
            case "allowed":
                boolean allowed = action.equals("allowed");
                mine(player, 10, 104, 108, allowed);
                put(world, 10, 104, 108, 0, 0);
                Blocks.place(player);
                check((get(world, 10, 104, 108) == 1) == allowed, "place " + action);
                BoatEntity boat = new BoatEntity(world, 9.5, 104, 108.5);
                check(world.addEntity(boat), "boat spawn");
                check(Blocks.attack(player, boat) == allowed, "boat " + action);
                boat.remove();
                break;
            case "safe":
            case "pvp":
                ServerPlayerEntity target = (ServerPlayerEntity) world.getPlayer("ClaimOwner");
                ((PlayerAccess) target).gp3dTest$immunity(0);
                check(Blocks.hit(player, target) == action.equals("pvp"), "player damage " + action);
                break;
            case "volume":
                mine(player, 10, 103, 108, true);
                mine(player, 10, 104, 108, false);
                mine(player, 10, 107, 108, false);
                mine(player, 10, 108, 108, true);
                Blocks.hopper(world);
                break;
            case "shape":
                mine(player, 10, 104, 108, false);
                mine(player, 8, 104, 110, false);
                mine(player, 10, 104, 110, true);
                break;
            default:
                throw new AssertionError(action);
        }
        Blocks.reply(player, "verified " + action);
    }

    private static void mine(ServerPlayerEntity player, int x, int y, int z, boolean allowed)
    {
        put(player.world, x, y, z, 3, 0);
        player.interactionManager.tryMineBlock(x, y, z);
        check(allowed == player.world.isAir(x, y, z), "mine " + x + "," + y + "," + z + " expected " + allowed);
    }

    @SuppressWarnings("unchecked")
    private static void environment(World world, int x, boolean protectedTarget)
    {
        int target = x - 1;
        put(world, target, 115, 108, 1, 0);
        Explosion explosion = new Explosion(world, null, x, 115, 108, 2);
        explosion.damagedBlocks.add(new BlockPos(target, 115, 108));
        explosion.damageBlocks(false);
        check((get(world, target, 115, 108) == 1) == protectedTarget, "explosion at " + target);

        BoatEntity boat = new BoatEntity(world, target + .5, 117, 108.5);
        check(world.addEntity(boat), "blast target");
        new Explosion(world, null, x, 117, 108, 2).damageEntities();
        check(Blocks.damaged(boat) != protectedTarget, "exploded boat at " + target);
        boat.remove();

        // Fire always attempts to ignite the adjacent oak planks.
        put(world, target, 110, 108, 5, 0);
        put(world, x, 109, 108, 87, 0);
        put(world, x, 110, 108, 51, 0);
        byId(51).tick(world, x, 110, 108, new Random() {
            @Override public int nextInt(int bound) { return 0; }
        });
        check((get(world, target, 110, 108) == 5) == protectedTarget, "fire at " + target);

        // Force the west neighbour to be an eligible flowing water destination.
        put(world, target, 120, 108, 0, 0);
        put(world, target, 119, 108, 0, 0);
        put(world, x, 119, 108, 1, 0);
        put(world, x, 120, 108, 8, 0);
        byId(8).tick(world, x, 120, 108, new Random(1));
        check(world.isAir(target, 120, 108) == protectedTarget, "water at " + target);

        // West-facing piston. The torch powers the base during the queued event.
        put(world, target - 1, 113, 108, 0, 0);
        put(world, target, 113, 108, 1, 0);
        put(world, x, 113, 108, 33, 4);
        put(world, x + 1, 112, 108, 1, 0);
        put(world, x + 1, 113, 108, 76, 5);
        byId(33).doEvent(world, x, 113, 108, 0, 4);
        check((get(world, target, 113, 108) == 1) == protectedTarget, "piston at " + target);
    }

    private static void check(boolean ok, String message)
    {
        if (!ok) throw new AssertionError(message);
    }
}
