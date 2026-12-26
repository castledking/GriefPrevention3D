package com.griefprevention.fixture;

import io.netty.buffer.Unpooled;
import net.minecraft.block.Block;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.server.ServerPlayerInteractionManager;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.LiteralText;
import net.minecraft.world.World;

final class Blocks
{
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
        }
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

    static boolean hit(ServerPlayerEntity attacker, ServerPlayerEntity target)
    {
        return target.takeDamage(net.minecraft.entity.damage.DamageSource.player(attacker), 1);
    }

    static void place(ServerPlayerEntity player)
    {
        player.interactionManager.useBlock(player, player.world, new ItemStack(byId(1)), 10, 103, 108, 1, .5f, 1, .5f);
    }

    static ItemStack stick() { return new ItemStack(Items.STICK); }
    static Block byId(int id) { return Block.byId(id); }
    static int get(World w, int x, int y, int z) { return Block.getId(w.getBlock(x, y, z)); }
    static void put(World w, int x, int y, int z, int id, int data) { w.setBlockWithMetadata(x, y, z, byId(id), data, 3); }
    static void reply(ServerPlayerEntity p, String message) { p.sendMessage(new LiteralText(message)); }
}
