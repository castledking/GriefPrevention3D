package com.griefprevention.historical;

import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.protection.BlockPoint;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.material.Material;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.BlockUpdatePacket;
import net.minecraft.network.packet.ChatMessagePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import java.util.UUID;

public final class Game
{
    public static final String CLICK_SLOT = "handleInventoryMenuClickSlot(Lnet/minecraft/network/packet/InventoryMenuClickSlotPacket;)V";
    public static final String PISTON_WRITE = "Lnet/minecraft/world/World;setBlockMetadataQuietly(IIII)Z";
    public static final String LOAD_WORLD = "loadWorld(Lnet/minecraft/world/storage/WorldStorageSource;Ljava/lang/String;J)V";
    public static final String REMOVE_OP = "removeOp(Ljava/lang/String;)V";
    public static final String RESPAWN = "respawn(Lnet/minecraft/server/entity/living/player/ServerPlayerEntity;I)Lnet/minecraft/server/entity/living/player/ServerPlayerEntity;";
    static boolean authenticated(MinecraftServer server) { return false; }

    static final int MAX_Y = 127;
    static final Class<?>[] TARGETS = {BlockUpdatePacket.class};

    static World world(BlockEntity tile) { return tile.world; }

    static String name(ServerPlayerEntity player) { return player.name; }
    static UUID profile(ServerPlayerEntity player) { return null; }
    static boolean admin(ServerPlayerEntity player) { return player.server.playerManager.isOp(player.name); }
    static boolean canClaim3D(ServerPlayerEntity player) { return true; }
    static Item kitItem(String name, int id)
    {
        return id > 0 && id < Item.BY_ID.length ? Item.BY_ID[id] : null;
    }

    static boolean plain(ItemStack stack) { return true; }
    static int blockId(World world, int x, int y, int z) { return world.getBlock(x, y, z); }

    static boolean solid(World world, int x, int y, int z)
    {
        if (y < 0 || y > MAX_Y || !world.isChunkLoaded(x, y, z)) return false;
        Material material = world.getMaterial(x, y, z);
        return material != Material.SNOW_LAYER && (material.isSolid() || material.isLiquid());
    }

    static boolean normalPiston(World world, int x, int y, int z)
    {
        return world.getBlock(x, y, z) == Block.PISTON.id;
    }

    static int chestId(World world, int x, int y, int z)
    {
        return world.getBlock(x, y, z) == Block.CHEST.id ? Block.CHEST.id : 0;
    }

    static boolean container(World world, int x, int y, int z)
    {
        int block = world.getBlock(x, y, z);
        return block == Block.CHEST.id || block == Block.DISPENSER.id || block == Block.FURNACE.id
                || block == Block.LIT_FURNACE.id;
    }

    static boolean access(World world, int x, int y, int z)
    {
        int block = world.getBlock(x, y, z);
        return block == Block.WOODEN_DOOR.id || block == Block.TRAPDOOR.id || block == Block.LEVER.id
                || block == Block.STONE_BUTTON.id;
    }

    static void message(ServerPlayerEntity player, String text)
    {
        // sendMessage prepends gray, which would also truncate lines at the protocol limit.
        LegacyMessages.sendBeta(text, line -> player.networkHandler.sendPacket(new ChatMessagePacket(line)));
    }

    /** A null marker resends the current block and metadata. */
    static void update(ServerPlayerEntity player, BlockPoint pos, LegacyMarker marker)
    {
        if (player.networkHandler == null) return;
        BlockUpdatePacket packet = new BlockUpdatePacket(pos.x(), pos.y(), pos.z(), player.world);
        if (marker != null)
        {
            packet.block = marker.blockId(Block.GOLD_BLOCK.id);
            packet.metadata = 0;
        }
        player.networkHandler.sendPacket(packet);
    }
}
