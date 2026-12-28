package com.griefprevention.fixture;

import com.griefprevention.fixture.mixin.ScheduledTicksAccess;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.global.LightningBoltEntity;
import net.minecraft.entity.mob.monster.ZombiePigmanEntity;
import net.minecraft.entity.mob.animal.ChickenEntity;
import net.minecraft.entity.mob.animal.PigEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.entity.vehicle.MinecartEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.BlockUpdatePacket;
import net.minecraft.network.packet.PlayerInteractEntityPacket;
import net.minecraft.server.ServerPlayerInteractionManager;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.ScheduledTick;
import net.minecraft.world.World;

final class Blocks
{
    abstract static class TickBlock extends Block
    {
        static final int ID = 190;
        static final boolean SAVES_TICKS = false;

        TickBlock() { super(ID, Material.STONE); }

        void schedule(World world, int x, int y, int z, int delay)
        {
            world.scheduleTick(x, y, z, ID, delay);
        }

        boolean pending(World world, int x, int y, int z)
        {
            return ((ScheduledTicksAccess) world).gp3dTest$pending().contains(new ScheduledTick(x, y, z, ID));
        }
    }

    static final int[] INVENTORIES = {54, 23, 61}; // Chest, dispenser, furnace

    static void insert(TestMachine machine, Inventory chest, boolean allowed) { /* No hopper API in Beta. */ }

    static void hopper(World world) { /* No hoppers in Beta. */ }

    static ServerPlayerEntity syntheticOwner(World world)
    {
        ServerPlayerEntity owner = (ServerPlayerEntity) world.getPlayer("ClaimOwner");
        ServerWorld level = (ServerWorld) world;
        return new ServerPlayerEntity(owner.server, level, owner.name, new ServerPlayerInteractionManager(level));
    }

    static boolean attack(ServerPlayerEntity player, BoatEntity boat)
    {
        PlayerInteractEntityPacket packet = new PlayerInteractEntityPacket();
        packet.playerId = player.networkId;
        packet.targetId = boat.networkId;
        packet.action = 1;
        player.networkHandler.handleInteractEntity(packet);
        return damaged(boat);
    }

    static boolean damaged(BoatEntity boat)
    {
        return boat.damage > 0;
    }

    static float health(ServerPlayerEntity player) { return player.health; }
    static void ignite(ArrowEntity arrow) { /* No flame enchantment in Beta. */ }
    static void checkFire(BoatEntity boat, boolean expected)
    {
        /* Beta arrows cannot ignite entities. */
    }

    static final Class<?> CHICKEN = ChickenEntity.class;
    static final Class<?> PIGMAN = ZombiePigmanEntity.class;
    static final int MIN_LAVA_STEPS = 1;

    static void smallFireball(ImpactProbe test, World world, ServerPlayerEntity shooter, int x, boolean allowed)
    {
        // Beta has no blaze fireballs.
    }

    static void disconnect(ServerPlayerEntity player) { player.networkHandler.disconnect("Fixture complete"); }
    static void beforeAction(ServerPlayerEntity player, String action) {} // No release-specific probes in Beta.

    static PigEntity pig(World world) { return new PigEntity(world); }

    static LightningBoltEntity bolt(World world, int x)
    {
        int saved = world.difficulty;
        try
        {
            world.difficulty = 2;
            return TestWorld.seededBolt(world, x);
        }
        finally
        {
            world.difficulty = saved;
        }
    }

    static void faceWest(World world, int x, int y, int z)
    {
        world.setBlockMetadataQuietly(x, y, z, 4);
    }

    static boolean hit(ServerPlayerEntity attacker, ServerPlayerEntity target)
    {
        return target.takeDamage(attacker, 1);
    }

    static void place(ServerPlayerEntity player)
    {
        player.interactionManager.useBlock(player, player.world, new ItemStack(byId(1)), 10, 103, 108, 1);
    }

    static MinecartEntity cart(World world) { return new MinecartEntity(world, 12.25, 104, 108.5, 1); }
    static ItemStack shovel() { return new ItemStack(Item.GOLDEN_SHOVEL); }
    static ItemStack stick() { return new ItemStack(Item.STICK); }
    static final int[] RETAINED_TYPES = {54, 23, 61};

    static Inventory retainedInventory(World world, int type, int x, int y, int z, boolean create)
    {
        if (create) put(world, x, y, z, type, 0);
        return (Inventory) world.getBlockEntity(x, y, z);
    }

    static Block byId(int id) { return Block.BY_ID[id]; }
    static int get(World w, int x, int y, int z) { return w.getBlock(x, y, z); }
    static void put(World w, int x, int y, int z, int id, int data) { w.setBlockWithMetadata(x, y, z, id, data); }
    static void endUpdates(ServerPlayerEntity p)
    {
        p.networkHandler.sendPacket(new BlockUpdatePacket(8, 100, 108, p.world));
    }

    static void reply(ServerPlayerEntity p, String message) { p.networkHandler.sendMessage(message); }
}
