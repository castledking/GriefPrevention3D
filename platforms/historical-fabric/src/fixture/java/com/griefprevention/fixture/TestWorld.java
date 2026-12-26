package com.griefprevention.fixture;

import com.griefprevention.fixture.mixin.PlayerAccess;
import net.minecraft.block.entity.DispenserBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.global.LightningBoltEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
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
    private static Entity cart;

    public static void run(ServerPlayerEntity player, String action)
    {
        World world = player.world;
        switch (action)
        {
            case "disconnect":
                player.networkHandler.disconnect("Fixture complete");
                return;
            case "prepare":
                // A known surface with a dip, a raised step, a pond and dyed wool.
                // Keep the pond enclosed and put the step outside the player path.
                for (int x = 4; x <= 12; x++)
                {
                    for (int z = 104; z <= 112; z++)
                    {
                        put(world, x, 102, z, 1, 0);
                        put(world, x, 103, z, 1, 0);
                        for (int y = 104; y <= 107; y++) put(world, x, y, z, 0, 0);
                    }
                }
                put(world, 6, 103, 105, 0, 0);
                put(world, 9, 104, 111, 1, 0);
                put(world, 11, 104, 111, 1, 0);
                put(world, 5, 103, 106, 9, 0);
                put(world, 11, 103, 110, 35, 4);
                put(world, 8, 103, 109, 1, 0);
                put(world, 8, 104, 109, 54, 0);
                put(world, 8, 105, 109, 0, 0);
                player.inventory.items[player.inventory.selectedSlot] = null;
                player.networkHandler.teleport(8.5, 104, 108.5, 0, 0);
                break;
            case "endUpdates":
                Blocks.endUpdates(player);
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
                shootBoat(world, null, 11, false);
                shootBoat(world, null, 23, true);
                lightning(world, 11, true);
                lightning(world, 23, false);
                environment(world, 12, true);
                environment(world, 24, false);
                TestMachine.install(player);
                return;
            case "machine":
                TestMachine.verify(world);
                ScheduledMachine.verify(world);
                break;
            case "deferred":
                ScheduledMachine.verify(world);
                break;
            case "cart":
                for (int x = 11; x <= 13; x++)
                {
                    put(world, x, 103, 108, 1, 0);
                    put(world, x, 104, 108, 0, 0);
                    put(world, x, 105, 108, 0, 0);
                }
                cart = Blocks.cart(world);
                stock((Inventory) cart);
                check(world.addEntity(cart), "storage cart spawn");
                check(cart.interact(player), "storage cart menu");
                break;
            case "moveCart":
                check(cart.x >= 12 && cart.x < 12.5, "cart outside");
                verifyWindow(player, (Inventory) cart, 63, action);
                // Cross the boundary without a command that changes the claim.
                cart.setPosition(11.75, cart.y, cart.z);
                break;
            case "movedCart":
                check(cart.x >= 11.5 && cart.x < 12, "cart inside");
                verifyWindow(player, (Inventory) cart, 0, action);
                ((Inventory) cart).setItem(1, null);
                cart.remove();
                cart = null;
                break;
            case "stock":
                put(world, 9, 103, 109, 1, 0);
                put(world, 9, 105, 109, 0, 0);
                put(world, 9, 104, 109, 54, 0);
                stock((Inventory) world.getBlockEntity(8, 104, 109));
                break;
            case "revoked":
                // This must already be closed before the client sends a stale click.
                check(player.menu == player.playerMenu, "stationary menu after de-op");
                break;
            case "carried":
            case "retained":
                boolean open = action.equals("carried");
                verifyWindow(player, (Inventory) world.getBlockEntity(8, 104, 109), open ? 90 : 0, action);
                if (!open) put(world, 9, 104, 109, 0, 0);
                break;
            case "denied":
            case "allowed":
                boolean allowed = action.equals("allowed");
                shootBoat(world, player, 11, allowed);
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
                target.invulnerableTimer = 0;
                float health = Blocks.health(target);
                ArrowEntity arrow = new ArrowEntity(world, target.x, target.y + 1.4, target.z + 2.0);
                arrow.shooter = player;
                arrow.velocityZ = -2.5;
                arrow.tick();
                check((Blocks.health(target) < health) == action.equals("pvp"), "arrow damage " + action);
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

    private static void stock(Inventory inventory)
    {
        inventory.setItem(0, new ItemStack(byId(57), 3));
        inventory.setItem(1, new ItemStack(byId(57), 5));
    }

    private static void verifyWindow(ServerPlayerEntity player, Inventory inventory, int slots, String action)
    {
        boolean open = slots != 0;
        ItemStack cursor = player.inventory.getCursorItem();
        int count = 0;
        for (ItemStack stack : player.inventory.items)
            if (stack != null && stack.getItem() == new ItemStack(byId(57)).getItem()) count += stack.size;
        check(open ? player.menu.slots.size() == slots : player.menu == player.playerMenu, "window " + action);
        check(open ? cursor != null && cursor.size == 3 : cursor == null, "cursor " + action);
        check(count == (open ? 0 : 3), "player inventory " + action);
        check(inventory.getItem(0) == null && inventory.getItem(1) != null && inventory.getItem(1).size == 5,
                "stored stack " + action);
        if (!open) player.inventory.items[player.inventory.selectedSlot] = null;
    }

    private static void mine(ServerPlayerEntity player, int x, int y, int z, boolean allowed)
    {
        put(player.world, x, y, z, 3, 0);
        player.interactionManager.tryMineBlock(x, y, z);
        check(allowed == player.world.isAir(x, y, z), "mine " + x + "," + y + "," + z + " expected " + allowed);
    }

    private static void shootBoat(World world, ServerPlayerEntity shooter, int x, boolean allowed)
    {
        BoatEntity boat = new BoatEntity(world, x + .5, 123, 108.5);
        check(world.addEntity(boat), "arrow target");
        ArrowEntity arrow = new ArrowEntity(world, x + 2.5, 123.3, 108.5);
        arrow.shooter = shooter;
        arrow.velocityX = -2.3;
        Blocks.ignite(arrow);
        arrow.tick();
        check(Blocks.damaged(boat) == allowed, "arrow at " + x + " expected damage " + allowed);
        Blocks.checkFire(boat, allowed);
        boat.remove();
    }

    static LightningBoltEntity seededBolt(World world, int x)
    {
        return new LightningBoltEntity(world, x + 0.5, 121, 108.5) {
            @Override protected void registerSyncedData()
            {
                super.registerSyncedData();
                // Include both horizontal neighbors in the constructor's four random sparks.
                random.setSeed(197L);
            }
        };
    }

    private static void lightning(World world, int x, boolean protectedTarget)
    {
        // The first bolt is just east of the target, outside the claim.
        Entity pig = Blocks.pig(world);
        pig.setPosition(x + 0.5, 121, 108.5);
        check(world.addEntity(pig), "lightning target");
        for (int i = x; i <= x + 1; i++)
        {
            put(world, i, 120, 108, 87, 0);
            put(world, i, 121, 108, 0, 0);
        }
        Blocks.bolt(world, x + 1).tick();
        int west = get(world, x, 121, 108);
        boolean converted = pig.removed;
        pig.remove();

        for (int i = x; i <= x + 1; i++) put(world, i, 121, 108, 0, 0);
        LightningBoltEntity bolt = Blocks.bolt(world, x);
        int initial = get(world, x, 121, 108);
        int east = get(world, x + 1, 121, 108);
        put(world, x, 121, 108, 0, 0);
        for (int i = 0; i < 64 && !bolt.removed; i++) bolt.tick();
        int later = get(world, x, 121, 108);
        int expected = protectedTarget ? 0 : 51;
        check(bolt.removed && converted != protectedTarget && initial == expected && later == expected
                        && west == expected && east == 51,
                "lightning at " + x + " converted=" + converted + " fire=" + initial + "," + later
                        + " sparks=" + west + "," + east);
        for (int i = x; i <= x + 1; i++)
        {
            put(world, i, 121, 108, 0, 0);
            put(world, i, 120, 108, 0, 0);
        }
    }

    private static void retract(World world, int x, int z, boolean sticky, boolean blocked)
    {
        // The head and base are outside. Only a sticky pull reaches the claimed stone.
        int piston = sticky ? 29 : 33;
        put(world, x - 1, 113, z, 1, 0);
        put(world, x, 113, z, 34, sticky ? 12 : 4);
        put(world, x + 1, 113, z, piston, 12);
        if (blocked)
            check(world.getBlockMetadata(x + 1, 113, z) == 12, "sticky bit cleared before event");
        byId(piston).doEvent(world, x + 1, 113, z, 1, 4);
        check((get(world, x - 1, 113, z) == 1) == (blocked || !sticky), "retraction stone at " + x);
        check((get(world, x, 113, z) == 34) == blocked, "retraction head at " + x);
    }

    private static void dispense(World world, int x, boolean blocked)
    {
        put(world, x, 123, 110, 23, 4);
        Blocks.faceWest(world, x, 123, 110);
        DispenserBlockEntity dispenser = (DispenserBlockEntity) world.getBlockEntity(x, 123, 110);
        dispenser.setItem(0, new ItemStack(byId(1)));
        put(world, x + 1, 122, 110, 1, 0);
        put(world, x + 1, 123, 110, 76, 5);
        byId(23).tick(world, x, 123, 110, new Random(1));
        check((dispenser.getItem(0) != null) == blocked, "dispenser across boundary at " + x);
    }

    @SuppressWarnings("unchecked")
    private static void environment(World world, int x, boolean protectedTarget)
    {
        retract(world, x, 106, true, protectedTarget);
        retract(world, x, 110, false, false);
        dispense(world, x, protectedTarget);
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
