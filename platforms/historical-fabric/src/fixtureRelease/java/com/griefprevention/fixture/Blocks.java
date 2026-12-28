package com.griefprevention.fixture;

import io.netty.buffer.Unpooled;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.DropperBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.global.LightningBoltEntity;
import net.minecraft.entity.living.mob.monster.ZombiePigmanEntity;
import net.minecraft.entity.living.mob.passive.animal.ChickenEntity;
import net.minecraft.entity.living.mob.passive.animal.PigEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.SmallFireballEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.entity.vehicle.ChestMinecartEntity;
import net.minecraft.entity.vehicle.HopperMinecartEntity;
import net.minecraft.entity.vehicle.InventoryMinecartEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.item.Items;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.server.ServerPlayerInteractionManager;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.world.ScheduledTick;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.LiteralText;
import net.minecraft.util.math.Box;
import net.minecraft.world.Difficulty;
import net.minecraft.world.World;

import java.util.List;
import java.util.Random;

final class Blocks
{
    abstract static class TickBlock extends Block
    {
        public static final int ID = 245;
        static final boolean SAVES_TICKS = true;

        TickBlock() { super(Material.STONE); }

        void schedule(World world, int x, int y, int z, int delay)
        {
            // Exercise the separate queue restoration path on the inside-to-outside row.
            if (z == 111) world.loadScheduledTick(x, y, z, this, delay, 0);
            else world.scheduleTick(x, y, z, this, delay);
        }

        boolean pending(World world, int x, int y, int z)
        {
            List<?> entries = world.getScheduledTicks(world.getChunk(x, z), false);
            return entries != null && entries.contains(new ScheduledTick(x, y, z, this));
        }
    }

    static final int[] INVENTORIES = {54, 23, 61, 117, 154, 158}; // Chest, dispenser, furnace, brewing stand, hopper, dropper

    static void insert(TestMachine machine, Inventory inventory, boolean allowed)
    {
        insertAndPickUp(machine, inventory, allowed);
        if (inventory instanceof ChestBlockEntity)
        {
            ChestBlockEntity chest = (ChestBlockEntity) inventory;
            MachineInventory custom = new MachineInventory(chest);
            insertAndPickUp(machine, custom, allowed);
            if (custom.accessed != allowed) throw new AssertionError("Custom inventory access at " + chest.x);
            insertAndPickUp(machine, new ChestMinecartEntity(machine.getWorld(), chest.x + .5, chest.y, chest.z + .5), allowed);
        }
    }

    private static void insertAndPickUp(TestMachine machine, Inventory inventory, boolean allowed)
    {
        ItemStack stack = new ItemStack(byId(57));
        ItemStack leftover = HopperBlockEntity.pushItem(inventory, stack, -1);
        if (allowed)
        {
            if (leftover != null || inventory.removeItemQuietly(0) != stack)
                throw new AssertionError("Allowed machine insertion");
        }
        else if (leftover != stack || stack.size != 1 || inventory.removeItemQuietly(0) != null)
            throw new AssertionError("Blocked machine insertion lost an item in " + inventory.getClass());

        ItemEntity drop = new ItemEntity(machine.getWorld(), machine.x, machine.y, machine.z, new ItemStack(byId(41)));
        boolean pickedUp = HopperBlockEntity.pickUpItem(inventory, drop);
        ItemStack stored = inventory.removeItemQuietly(0);
        if (pickedUp != allowed || drop.removed != allowed || (stored != null) != allowed
                || (allowed ? stored : drop.getItem()).size != 1)
            throw new AssertionError("Machine pickup into " + inventory.getClass() + ", expected allowed=" + allowed);
    }

    static void hopper(World world)
    {
        // A hopper just below the 3D floor must not extract from the claimed chest.
        for (int x : new int[]{10, 11})
        {
            put(world, x, 104, 107, 54, 0);
            put(world, x, 103, 107, 154, 0);
            ChestBlockEntity chest = (ChestBlockEntity) world.getBlockEntity(x, 104, 107);
            chest.setItem(0, new ItemStack(byId(1)));
            HopperBlockEntity hopper = (HopperBlockEntity) world.getBlockEntity(x, 103, 107);
            HopperBlockEntity.pullItem(hopper);
            if ((chest.getItem(0) != null) != (x == 10)) throw new AssertionError("Hopper transfer at " + x);
            put(world, x, 104, 107, 0, 0);
            put(world, x, 103, 107, 0, 0);

            // A hopper above the 3D ceiling cannot insert into the chest below it.
            put(world, x, 107, 107, 54, 0);
            put(world, x, 108, 107, 154, 0);
            chest = (ChestBlockEntity) world.getBlockEntity(x, 107, 107);
            hopper = (HopperBlockEntity) world.getBlockEntity(x, 108, 107);
            hopper.setItem(0, new ItemStack(byId(1)));
            hopper.tick();
            if ((chest.getItem(0) == null) != (x == 10)) throw new AssertionError("Hopper push at " + x);
            put(world, x, 107, 107, 0, 0);
            put(world, x, 108, 107, 0, 0);
        }
        edge(world, 10, true);
        edge(world, 14, false);
        for (boolean protectedFirst : new boolean[]{true, false})
        {
            mixedPickup(world, protectedFirst, true);
            mixedPickup(world, protectedFirst, false);
        }
    }

    private static void mixedPickup(World world, boolean protectedFirst, boolean cart)
    {
        double y = cart ? 106.35 : 105.35;
        double z = cart ? 109.75 : 110.5;
        ItemEntity gold = new ItemEntity(world, 10.95, y, z, new ItemStack(byId(41)));
        ItemStack allowed = new ItemStack(byId(57));
        ItemEntity diamond = new ItemEntity(world, 11.25, y, z, allowed);
        if (!world.addEntity(protectedFirst ? gold : diamond) || !world.addEntity(protectedFirst ? diamond : gold))
            throw new AssertionError("Mixed drop spawn");
        ItemStack collected;
        if (cart)
        {
            HopperMinecartEntity collector = new HopperMinecartEntity(world, 11.15, 106.25, z);
            collector.transferItems();
            collected = collector.getItem(0);
        }
        else
        {
            put(world, 11, 104, 110, 154, 0);
            HopperBlockEntity hopper = (HopperBlockEntity) world.getBlockEntity(11, 104, 110);
            HopperBlockEntity.pullItem(hopper);
            collected = hopper.getItem(0);
            hopper.setItem(0, null);
            put(world, 11, 104, 110, 0, 0);
        }
        if (gold.removed || !diamond.removed || collected == null || collected.getItem() != allowed.getItem())
            throw new AssertionError("Mixed pickup, cart=" + cart + ", protected first=" + protectedFirst);
        gold.remove();
    }

    private static void edge(World world, int x, boolean blocked)
    {
        // x + 1 is always outside. Test against a control with both positions outside.
        put(world, x, 106, 106, 54, 0);
        put(world, x + 1, 106, 106, 158, 0);
        faceWest(world, x + 1, 106, 106);
        ChestBlockEntity destination = (ChestBlockEntity) world.getBlockEntity(x, 106, 106);
        DropperBlockEntity dropper = (DropperBlockEntity) world.getBlockEntity(x + 1, 106, 106);
        dropper.setItem(0, new ItemStack(byId(1)));
        byId(158).tick(world, x + 1, 106, 106, new Random(1));
        if ((destination.getItem(0) == null) != blocked || (dropper.getItem(0) != null) != blocked)
            throw new AssertionError("Dropper transfer at " + x);

        put(world, x, 105, 108, 54, 0);
        put(world, x + 1, 105, 108, 54, 0);
        put(world, x + 1, 104, 108, 154, 0);
        ChestBlockEntity half = (ChestBlockEntity) world.getBlockEntity(x, 105, 108);
        half.setItem(0, new ItemStack(byId(1)));
        HopperBlockEntity.pullItem((HopperBlockEntity) world.getBlockEntity(x + 1, 104, 108));
        if ((half.getItem(0) != null) != blocked) throw new AssertionError("Double chest at " + x);

        ChestMinecartEntity cart = new ChestMinecartEntity(world, x + .95, 104.25, 106.5);
        if (!world.addEntity(cart)) throw new AssertionError("Minecart spawn");
        if ((HopperBlockEntity.getInventoryAt(world, x + 1, 104, 106) == null) != blocked)
            throw new AssertionError("Overlapping minecart at " + x);
        cart.remove();

        HopperMinecartEntity collector = new HopperMinecartEntity(world, x + 1.15, 104.15, 109.5);
        ItemEntity loose = new ItemEntity(world, x + .95, 104.25, 109.5, new ItemStack(byId(1)));
        if (!world.addEntity(loose)) throw new AssertionError("Loose item spawn");
        // Select the exact item. transferItems() may choose an unrelated drop from
        // the preceding explosion, dispenser or boat tests within its search box.
        boolean pickedUp = HopperBlockEntity.pickUpItem(collector, loose);
        if (pickedUp == blocked || loose.removed != pickedUp || (collector.getItem(0) != null) != pickedUp)
            throw new AssertionError("Cart pickup at " + x);
        loose.remove();
    }

    static ServerPlayerEntity syntheticOwner(World world)
    {
        ServerPlayerEntity owner = (ServerPlayerEntity) world.getPlayer("ClaimOwner");
        ServerWorld level = (ServerWorld) world;
        return new ServerPlayerEntity(owner.server, level, owner.getGameProfile(), new ServerPlayerInteractionManager(level));
    }

    static boolean attack(ServerPlayerEntity player, BoatEntity boat)
    {
        PlayerInteractEntityC2SPacket packet = new PlayerInteractEntityC2SPacket();
        PacketByteBuf data = new PacketByteBuf(Unpooled.buffer(5).writeInt(boat.getNetworkId()).writeByte(1));
        try { packet.read(data); }
        finally { data.release(); }
        player.networkHandler.handleInteractEntity(packet);
        return damaged(boat);
    }

    static boolean damaged(BoatEntity boat)
    {
        return boat.getDamage() > 0;
    }

    static float health(ServerPlayerEntity player) { return player.getHealth(); }
    static void ignite(ArrowEntity arrow) { arrow.setOnFireFor(5); }
    static void checkFire(BoatEntity boat, boolean expected)
    {
        if (boat.isOnFire() != expected) throw new AssertionError("Arrow ignition");
    }

    static final Class<?> CHICKEN = ChickenEntity.class;
    static final Class<?> PIGMAN = ZombiePigmanEntity.class;
    static final int MIN_LAVA_STEPS = 0;

    static void smallFireball(ImpactProbe test, World world, ServerPlayerEntity shooter, int x, boolean allowed)
    {
        SmallFireballEntity shot = new SmallFireballEntity(world);
        shot.shooter = shooter;
        test.painting(world, shot, x, 119, allowed, "small fireball");
        put(world, x - 1, 115, 111, 1, 0);
        put(world, x, 114, 111, 87, 0);
        put(world, x, 115, 111, 0, 0);
        SmallFireballEntity spark = new SmallFireballEntity(world);
        spark.shooter = shooter;
        spark.setPosition(x + 1.5, 115.5, 111.5);
        spark.velocityX = -2.25;
        spark.tick();
        int result = get(world, x, 115, 111);
        test.expect(spark.removed && result == (allowed ? 51 : 0), "small fireball ignition x=" + x + " block=" + result);
        put(world, x, 115, 111, 0, 0);
        put(world, x - 1, 115, 111, 0, 0);
        put(world, x, 114, 111, 0, 0);
    }

    static void disconnect(ServerPlayerEntity player) { NetworkProbe.disconnect(player); }
    static void beforeAction(ServerPlayerEntity player, String action)
    {
        SplashProbe.run(player, action);
        if (action.equals("checkCached")) RailMachine.start(player.world);
        if (action.equals("checkRandom") || action.equals("deferred")) RailMachine.verify(player.world);
    }

    static PigEntity pig(World world) { return new PigEntity(world); }

    static LightningBoltEntity bolt(World world, int x)
    {
        Difficulty saved = world.difficulty;
        try
        {
            world.difficulty = Difficulty.NORMAL;
            return TestWorld.seededBolt(world, x);
        }
        finally
        {
            world.difficulty = saved;
        }
    }

    static void faceWest(World world, int x, int y, int z)
    {
        world.setBlockMetadata(x, y, z, 4, 2);
    }

    static boolean hit(ServerPlayerEntity attacker, ServerPlayerEntity target)
    {
        return target.takeDamage(net.minecraft.entity.damage.DamageSource.player(attacker), 1);
    }

    static void place(ServerPlayerEntity player)
    {
        player.interactionManager.useBlock(player, player.world, new ItemStack(byId(1)), 10, 103, 108, 1, .5f, 1, .5f);
    }

    static ChestMinecartEntity cart(World world) { return new ChestMinecartEntity(world, 12.25, 104, 108.5); }
    static ItemStack shovel() { return new ItemStack(Items.GOLDEN_SHOVEL); }
    static ItemStack stick() { return new ItemStack(Items.STICK); }
    private static final int CHEST_CART = 342, HOPPER_CART = 408;
    static final int[] RETAINED_TYPES = {54, 23, 61, 117, 154, CHEST_CART, HOPPER_CART};

    static Inventory retainedInventory(World world, int type, int x, int y, int z, boolean create)
    {
        if (type != CHEST_CART && type != HOPPER_CART)
        {
            if (create) put(world, x, y, z, type, 0);
            return (Inventory) world.getBlockEntity(x, y, z);
        }

        // Keep both rails below the random tick section and the Y=99 piston row.
        y = type == CHEST_CART ? 52 : 56;
        if (create)
        {
            put(world, x, y - 1, z, 1, 0);
            put(world, x, y, z, 66, 1);
            InventoryMinecartEntity cart = type == CHEST_CART
                    ? new ChestMinecartEntity(world, x + .5, y + .5, z + .5)
                    : new HopperMinecartEntity(world, x + .5, y + .5, z + .5);
            // Keep the hopper's own pickup out of the stack check on both boots.
            // Vanilla persists this cooldown. The mixed pickup probe tests active carts.
            if (cart instanceof HopperMinecartEntity) ((HopperMinecartEntity) cart).setTransferCooldown(12000);
            if (!world.addEntity(cart)) throw new AssertionError("Parked minecart spawn");
        }
        // Rediscover through the world even after restart. A fixture reference could
        // outlive a missing or displaced entity.
        if (get(world, x, y, z) != 66) throw new AssertionError("Missing rail at " + x + "," + y + "," + z);
        Class<?> expected = type == CHEST_CART ? ChestMinecartEntity.class : HopperMinecartEntity.class;
        List<?> carts = world.getEntitiesOfType(expected, Box.of(x, y, z, x + 1, y + 1, z + 1));
        if (carts.size() != 1) throw new AssertionError("Expected one parked cart at " + x + "," + y + "," + z);
        InventoryMinecartEntity cart = (InventoryMinecartEntity) carts.get(0);
        if (cart.removed || Math.floor(cart.x) != x || Math.floor(cart.y) != y || Math.floor(cart.z) != z)
            throw new AssertionError("Cart moved to " + cart.x + "," + cart.y + "," + cart.z);
        if (cart instanceof HopperMinecartEntity && !((HopperMinecartEntity) cart).hasTransferCooldown())
            throw new AssertionError("Parked hopper unexpectedly active");
        for (int slot = 2; slot < cart.getSize(); slot++)
            if (cart.getItem(slot) != null) throw new AssertionError("Unexpected parked cart item in slot " + slot);
        return cart;
    }

    static Block byId(int id) { return Block.byId(id); }
    static int get(World w, int x, int y, int z) { return Block.getId(w.getBlock(x, y, z)); }
    static void put(World w, int x, int y, int z, int id, int data) { w.setBlockWithMetadata(x, y, z, byId(id), data, 3); }
    static void endUpdates(ServerPlayerEntity p)
    {
        p.networkHandler.sendPacket(new BlockUpdateS2CPacket(8, 100, 108, p.world));
    }

    static void reply(ServerPlayerEntity p, String message) { p.sendMessage(new LiteralText(message)); }
}
