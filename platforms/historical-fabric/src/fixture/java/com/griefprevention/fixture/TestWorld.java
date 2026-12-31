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
    private static int beforeSplit;
    private static boolean allow3D;

    public static void run(ServerPlayerEntity player, String action)
    {
        World world = player.world;
        Blocks.beforeAction(player, action);
        switch (action)
        {
            case "disconnect":
                Blocks.disconnect(player);
                return;
            case "randomTicks":
                RandomMachine.install(player);
                return;
            case "checkRandom":
                RandomMachine.verify(world);
                break;
            case "permissionYes":
            case "permissionNo":
                checkPermission(player, action.equals("permissionYes"));
                break;
            case "denyPlayer3D":
                installTestPermissions();
                break;
            case "allowPlayer3D":
                allow3D = true;
                break;
            case "queueArea":
                QueuedMachine.move(player);
                break;
            case "queueShrink":
            case "queueTransfer":
                QueuedMachine.install(player, action.equals("queueTransfer"));
                return;
            case "waitShrink":
            case "waitTransfer":
                QueuedMachine.await(player, action.equals("waitTransfer"));
                return;
            case "pendingTransfer":
                QueuedMachine.verify(world, true, false);
                break;
            case "checkShrink":
            case "checkTransfer":
                QueuedMachine.verify(world, action.equals("checkTransfer"), true);
                break;
            case "shovelDefaultLane":
            case "shovelLane":
                // Standing at (8.5,104,108.5), facing south. The far corner is beyond placement reach.
                int endZ = action.equals("shovelDefaultLane") ? 128 : 119;
                for (int z = 109; z < endZ; z++) put(world, 8, 105, z, 0, 0);
                put(world, 8, 105, endZ, 1, 0);
                break;
            case "subdivisionLane":
                // The lower chest from prepare is inside either child. These probe above and beside it.
                put(world, 10, 105, 110, 1, 0);
                put(world, 8, 107, 109, 54, 0);
                put(world, 8, 108, 109, 0, 0);
                put(world, 11, 104, 109, 54, 0);
                break;
            case "scrollLane":
            case "scrollProbe":
                // An L-shaped child ends at x=8 on z=109. One step up adds y=106, only inside the L.
                put(world, 11, 104, 109, 0, 0);
                put(world, 10, 104, 109, 54, 0);
                put(world, 8, 107, 109, 0, 0);
                put(world, 8, 106, 109, 54, 0);
                put(world, 7, 104, 107, 0, 0);
                // The restart probe only checks persisted access. Equipping a shovel here can
                // trigger its delayed automatic outline during the next rectangle assertion.
                if (action.equals("scrollProbe")) break;
                player.inventory.selectedSlot = 0;
                player.inventory.items[0] = Blocks.shovel();
                player.inventory.items[8] = new ItemStack(byId(1), 2, 0);
                player.networkHandler.teleport(8.5, 104, 108.5, 0, -90);
                break;
            case "scrollAbove":
                put(world, 8, 106, 109, 0, 0);
                put(world, 8, 107, 109, 54, 0);
                put(world, 8, 108, 109, 0, 0);
                break;
            case "scrollAppliedBeta":
            case "scrollAppliedRelease":
                // A Beta client now highlights real stone, while 1.7.10 can stay on the shovel.
                check(player.inventory.selectedSlot == (action.endsWith("Beta") ? 8 : 0), "scroll hotbar");
                check(player.inventory.items[0] != null && player.inventory.items[0].getItem() == Blocks.shovel().getItem()
                        && player.inventory.items[8] != null && player.inventory.items[8].size == 2
                        && get(world, 7, 103, 107) == 1 && get(world, 7, 104, 107) == 0,
                        "used, placed or dropped a highlighted item or broke the target");
                break;
            case "shovel":
                player.inventory.items[player.inventory.selectedSlot] = Blocks.shovel();
                break;
            case "playerCorner":
                put(world, 10, 107, 110, 1, 0);
                break;
            case "upperFloor":
                put(world, 8, 107, 108, 1, 0);
                player.networkHandler.teleport(8.5, 108, 108.5, 0, 0);
                break;
            case "lowerAccess":
            case "upperAccess":
                mine(player, 10, 107, 108, action.equals("lowerAccess"));
                mine(player, 10, 108, 108, action.equals("upperAccess"));
                break;
            case "kit":
                ItemStack[] slots = player.inventory.items;
                check(slots[0] != null && slots[0].getItem() == Blocks.shovel().getItem() && slots[0].size == 1,
                        "missing golden shovel");
                check(slots[1] != null && slots[1].getItem() == Blocks.stick().getItem() && slots[1].size == 1,
                        "missing stick");
                check(slots[2] == null, "unexpected extra kit");
                slots[0] = slots[1] = null;
                break;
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
                // Painting drops from the impact controls can fill slot 0 after teleport.
                // Keep the staff chest checks empty-handed to exercise container permission.
                if (player == world.getPlayer("StaffTester")) player.inventory.selectedSlot = 8;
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
                ImpactProbe impacts = new ImpactProbe();
                impacts.lava(world, 11, 119, 107, true);
                impacts.lava(world, 23, 119, 107, false);
                impacts.projectiles(world, null, 11, false);
                impacts.projectiles(world, null, 23, true);
                impacts.hatch(world, null, false);
                impacts.hatch(world, synthetic, false);
                impacts.verify();
                lightning(world, 11, true);
                lightning(world, 23, false);
                environment(world, 12, true);
                environment(world, 24, false);
                longPush(world, 24, 106, 12, false); // Only the empty destination is claimed.
                longPush(world, 25, 108, 12, true);
                longPush(world, 26, 110, 13, false); // The vanilla push limit still applies.
                TestMachine.install(player);
                return;
            case "machine":
                LoadingMachine.seed(world);
                TestMachine.verify(world);
                ScheduledMachine.verify(world);
                break;
            case "loadDistant":
                LoadingMachine.install(player);
                return;
            case "checkDistant":
                LoadingMachine.verify(world);
                break;
            case "cacheOutside":
            case "cacheInside":
                RetainedMachine.install(world, action.equals("cacheOutside"), action);
                return;
            case "useCached":
                RetainedMachine.mutate(action);
                return;
            case "checkCached":
                RetainedMachine.verify(world);
                break;
            case "deferred":
                RetainedMachine.verify(world);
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
                check(cart.x >= 12 && cart.x < 12.5, "cart outside at " + cart.x);
                // Keep the three blocks returned when chest trust was revoked.
                // Vanilla may have put them in any slot, including a partial stack.
                verifyWindow(player, (Inventory) cart, 63, 3, action);
                // Cross the boundary without a command that changes the claim.
                cart.setPosition(11.75, cart.y, cart.z);
                break;
            case "movedCart":
                check(cart.x >= 11.5 && cart.x < 12, "cart inside at " + cart.x);
                verifyWindow(player, (Inventory) cart, 0, 6, action);
                ((Inventory) cart).setItem(1, null);
                cart.remove();
                cart = null;
                break;
            case "splitChest":
                player.inventory.selectedSlot = 8;
                player.inventory.items[8] = null;
                beforeSplit = diamondBlocks(player);
                put(world, 10, 104, 109, 54, 0);
                put(world, 11, 104, 109, 54, 0);
                stock((Inventory) world.getBlockEntity(10, 104, 109));
                break;
            case "splitCarried":
            case "splitRetained":
                boolean carried = action.equals("splitCarried");
                verifyWindow(player, (Inventory) world.getBlockEntity(10, 104, 109),
                        carried ? 90 : 0, beforeSplit + (carried ? 0 : 3), action);
                break;
            case "splitTrusted":
                ItemStack taken = player.inventory.getCursorItem();
                check(player.menu.slots.size() == 90 && taken != null
                        && taken.getItem() == new ItemStack(byId(57)).getItem() && taken.size == 5, "trusted click");
                check(((Inventory) world.getBlockEntity(10, 104, 109)).getItem(1) == null, "trusted transfer");
                break;
            case "splitClosed":
                check(player.menu == player.playerMenu && player.inventory.getCursorItem() == null, "revoked split menu");
                check(diamondBlocks(player) == beforeSplit + 8, "split chest total");
                System.out.println("[GP3D test] Split chest verified, 3 returned after creation, 5 after revocation");
                break;
            case "trappedNeighbor": // Only 1.7.10 has trapped chests.
                put(world, 10, 104, 109, 0, 0);
                put(world, 10, 104, 109, 146, 0);
                break;
            case "singleChest":
                check(player.menu.slots.size() == 63, "trapped and normal chests should not join");
                break;
            case "stock":
                put(world, 9, 103, 109, 1, 0);
                put(world, 9, 105, 109, 0, 0);
                put(world, 9, 104, 109, 54, 0);
                stock((Inventory) world.getBlockEntity(8, 104, 109));
                break;
            case "revoked":
                // This must already be closed before the client sends a stale click.
                check(player.menu == player.playerMenu, "stationary menu after access revoked");
                break;
            case "carried":
            case "retained":
                boolean open = action.equals("carried");
                verifyWindow(player, (Inventory) world.getBlockEntity(8, 104, 109), open ? 90 : 0, open ? 0 : 3, action);
                if (!open) put(world, 9, 104, 109, 0, 0);
                break;
            case "denied":
            case "allowed":
                boolean allowed = action.equals("allowed");
                ImpactProbe shots = new ImpactProbe();
                shots.projectiles(world, player, 11, allowed);
                shots.hatch(world, player, allowed);
                shots.verify();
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
                ImpactProbe vertical = new ImpactProbe();
                vertical.lava(world, 10, 104, 107, true);
                vertical.lava(world, 10, 108, 107, false);
                vertical.verify();
                Blocks.hopper(world);
                break;
            case "shape":
                mine(player, 10, 104, 108, false);
                mine(player, 8, 104, 110, false);
                mine(player, 10, 104, 110, true);
                ImpactProbe notch = new ImpactProbe();
                notch.lava(world, 9, 106, 110, true);
                notch.lava(world, 10, 106, 110, false);
                notch.verify();
                break;
            default:
                throw new AssertionError(action);
        }
        Blocks.reply(player, "verified " + action);
    }

    // Only requested for the optional Legacy Fabric API. Invoke its real player Mixin
    // rather than duplicating the operator check or adding the API to the release JAR.
    private static void checkPermission(ServerPlayerEntity player, boolean expected)
    {
        try
        {
            Class<?> source = Class.forName("net.legacyfabric.fabric.api.permission.v1.PermissibleCommandSource");
            check(source.isInstance(player), "Legacy Fabric permission source missing from player");
            boolean granted = (boolean) source.getMethod("hasPermission", String.class)
                    .invoke(player, "griefprevention.ignoreclaims");
            check(granted == expected, "Legacy Fabric player permission expected " + expected);
            System.out.println("[GP3D test] Legacy Fabric player permission=" + granted);
        }
        catch (ReflectiveOperationException failure)
        {
            throw new AssertionError("Legacy Fabric player permission check failed", failure);
        }
    }

    // The permissions interface takes the mapped player type. A proxy uses the loaded descriptor.
    private static void installTestPermissions()
    {
        try
        {
            String api = "net.legacyfabric.fabric.api.permission.v1.";
            Class<?> type = Class.forName(api + "PlayerPermissionsApi");
            Object provider = java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> {
                        if ("getId".equals(method.getName())) return "gp3d-fixture";
                        if ("hasPermission".equals(method.getName()))
                            return !"griefprevention.3dclaims".equals(args[1]) || allow3D;
                        throw new AssertionError("Unexpected permission call " + method);
                    });
            check((boolean) Class.forName(api + "PermissionsApiHolder")
                    .getMethod("setPlayerPermissionsApi", type).invoke(null, provider), "permission registration");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("Could not register the test permission provider", e);
        }
    }

    private static void stock(Inventory inventory)
    {
        inventory.setItem(0, new ItemStack(byId(57), 3));
        inventory.setItem(1, new ItemStack(byId(57), 5));
    }

    private static int diamondBlocks(ServerPlayerEntity player)
    {
        ItemStack block = new ItemStack(byId(57));
        int count = 0;
        for (ItemStack stack : player.inventory.items)
            if (stack != null && stack.getItem() == block.getItem()) count += stack.size;
        return count;
    }

    private static void verifyWindow(ServerPlayerEntity player, Inventory inventory, int slots, int expected, String action)
    {
        boolean open = slots != 0;
        ItemStack cursor = player.inventory.getCursorItem();
        ItemStack block = new ItemStack(byId(57));
        int count = diamondBlocks(player);
        check(open ? player.menu.slots.size() == slots : player.menu == player.playerMenu, "window " + action);
        check(open ? cursor != null && cursor.getItem() == block.getItem() && cursor.size == 3 : cursor == null,
                "cursor " + action);
        check(count == expected, "player inventory " + action + " expected " + expected + " got " + count);
        ItemStack stored = inventory.getItem(1);
        check(inventory.getItem(0) == null && stored != null && stored.getItem() == block.getItem() && stored.size == 5,
                "stored stack " + action);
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
        int first = world.entities.size();
        Blocks.bolt(world, x + 1).tick();
        int west = get(world, x, 121, 108);
        // The wilderness conversion otherwise leaves a wandering pigman that can
        // intercept later projectiles or attack the clients during the PvP test.
        int pigmen = 0;
        for (int i = first; i < world.entities.size(); i++)
        {
            Entity entity = (Entity) world.entities.get(i);
            if (!Blocks.PIGMAN.isInstance(entity)) continue;
            entity.remove();
            pigmen++;
        }
        check(pigmen == (protectedTarget ? 0 : 1), "converted pigmen " + pigmen);
        boolean converted = pig.removed;
        // Removal is deferred until the next world tick. Move the hitbox clear
        // first so later flashes cannot convert the same pig again.
        pig.setPosition(pig.x, 80, pig.z);
        pig.remove();

        int beforeFlashes = world.entities.size();
        for (int i = x; i <= x + 1; i++) put(world, i, 121, 108, 0, 0);
        LightningBoltEntity bolt = Blocks.bolt(world, x);
        int initial = get(world, x, 121, 108);
        int east = get(world, x + 1, 121, 108);
        put(world, x, 121, 108, 0, 0);
        for (int i = 0; i < 64 && !bolt.removed; i++) bolt.tick();
        for (int i = beforeFlashes; i < world.entities.size(); i++)
            check(!Blocks.PIGMAN.isInstance(world.entities.get(i)), "repeat pig conversion at " + x);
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

    private static void longPush(World world, int x, int z, int length, boolean moves)
    {
        int y = 99;
        int end = x - length - 1;
        put(world, end, y, z, 0, 0);
        for (int i = end + 1; i < x; i++) put(world, i, y, z, 1, 0);
        put(world, x, y, z, 33, 4);
        put(world, x + 1, y - 1, z, 1, 0);
        put(world, x + 1, y, z, 76, 5);
        byId(33).doEvent(world, x, y, z, 0, 4);
        check(get(world, end, y, z) == (moves ? 36 : 0), "piston destination at " + end + "," + z);
        for (int i = end + 1; i < x; i++)
            check(get(world, i, y, z) == (moves ? 36 : 1), "piston segment at " + i + "," + z);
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

        // Remove the source and its first tick of flow before it can reach the cart test below.
        for (int i = x - 1; i <= x + 1; i++)
            for (int z = 107; z <= 109; z++)
                if (get(world, i, 120, z) == 8 || get(world, i, 120, z) == 9)
                    put(world, i, 120, z, 0, 0);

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
