package com.griefprevention.historical;

import com.griefprevention.historical.mixin.BlockUpdateAccessor;
import com.griefprevention.historical.mixin.DoubleInventoryAccessor;
import com.griefprevention.legacy.LegacyChatPart;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.protection.BlockPoint;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.DropperBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BrewingStandBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.projectile.PotionEntity;
import net.minecraft.entity.projectile.SmallFireballEntity;
import net.minecraft.entity.vehicle.HopperMinecartEntity;
import net.minecraft.entity.vehicle.InventoryMinecartEntity;
import net.minecraft.inventory.DoubleInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.text.Formatting;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Style;
import net.minecraft.world.World;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class Game
{
    public static final String CLICK_SLOT = "handleInventoryMenuClickSlot(Lnet/minecraft/network/packet/c2s/play/InventoryMenuClickSlotC2SPacket;)V";
    public static final String PISTON_WRITE = "Lnet/minecraft/world/World;setBlockMetadata(IIIII)Z";
    public static final String LOAD_WORLD = "loadWorld(Ljava/lang/String;Ljava/lang/String;JLnet/minecraft/world/gen/WorldGeneratorType;Ljava/lang/String;)V";
    public static final String REMOVE_OP = "removeOp(Lcom/mojang/authlib/GameProfile;)V";
    public static final String RESPAWN = "respawn(Lnet/minecraft/server/entity/living/player/ServerPlayerEntity;IZ)Lnet/minecraft/server/entity/living/player/ServerPlayerEntity;";
    static boolean authenticated(MinecraftServer server) { return server.isOnlineMode(); }

    static final int MAX_Y = 255;
    static final Class<?>[] TARGETS = {ServerWorld.class, BlockUpdateS2CPacket.class, HopperBlockEntity.class, DropperBlock.class,
            BrewingStandBlockEntity.class, HopperMinecartEntity.class, InventoryMinecartEntity.class,
            SmallFireballEntity.class, PotionEntity.class};

    public static boolean inventory(Inventory target)
    {
        if (target instanceof BlockEntity) return MachineAccess.inventory((BlockEntity) target);
        // A cached wrapper has no coordinates. Check both backing inventories before
        // vanilla can consume a stack or remove a drop even if setItem is denied.
        if (target instanceof DoubleInventory)
        {
            DoubleInventoryAccessor pair = (DoubleInventoryAccessor) target;
            return inventory(pair.gp3d$first()) && inventory(pair.gp3d$second());
        }
        return !(target instanceof Entity) || accessible((Entity) target);
    }

    public static boolean accessible(Entity entity)
    {
        return MachineAccess.allowed(entity.world, (int) Math.floor(entity.x), (int) Math.floor(entity.y),
                (int) Math.floor(entity.z));
    }

    // Both pickup paths use only the first candidate. Skip inaccessible drops without
    // modifying the world's result list or delaying a legal pickup behind a blocked one.
    public static List<?> eligibleDrop(List<?> items, World world, double x, double y, double z)
    {
        for (int i = 0; i < items.size(); ++i)
        {
            ItemEntity item = (ItemEntity) items.get(i);
            if (HistoricalServer.sameClaim(world, x, y, z, item))
                return i == 0 ? items : Collections.singletonList(item);
        }
        return Collections.emptyList();
    }

    static World world(BlockEntity tile) { return tile.getWorld(); }

    static String name(ServerPlayerEntity player) { return player.getName(); }

    static UUID profile(ServerPlayerEntity player)
    {
        return player.getGameProfile() == null ? null : player.getGameProfile().getId();
    }

    // Keep the existing operator permission check independent of the chat label.
    static boolean admin(ServerPlayerEntity player) { return player.canUseCommand(3, "gp3d"); }

    // The optional Legacy Fabric permissions API has no tri-state query. Its stock provider only
    // checks operator status. Preserve the player default until a permissions mod takes over.
    static boolean canClaim3D(ServerPlayerEntity player)
    {
        String api = "net.legacyfabric.fabric.api.permission.v1.";
        Class<?> holder;
        try
        {
            holder = Class.forName(api + "PermissionsApiHolder");
        }
        catch (ClassNotFoundException absent)
        {
            return true;
        }
        try
        {
            Object provider = holder.getMethod("getPlayerPermissionsApi").invoke(null);
            if (provider == null) return true;
            Object id = Class.forName(api + "PlayerPermissionsApi").getMethod("getId").invoke(provider);
            if ("legacy-fabric-fallback-permissions-api".equals(id)) return true;
            return (boolean) Class.forName(api + "PermissibleCommandSource")
                    .getMethod("hasPermission", String.class).invoke(player, "griefprevention.3dclaims");
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError failure)
        {
            System.err.println("[GP3D] Could not check griefprevention.3dclaims: " + failure);
            return false;
        }
    }
    static Item kitItem(String name, int id)
    {
        return id > 0 ? Item.byId(id) : (Item) Item.REGISTRY.get(name.toLowerCase(Locale.ROOT));
    }

    static boolean plain(ItemStack stack) { return !stack.hasNbt(); }
    static int blockId(World world, int x, int y, int z) { return Block.getId(world.getBlock(x, y, z)); }

    static boolean solid(World world, int x, int y, int z)
    {
        if (y < 0 || y > MAX_Y || !world.isChunkLoaded(x, y, z)) return false;
        Material material = world.getBlock(x, y, z).getMaterial();
        return material != Material.SNOW_LAYER && (material.isSolid() || material.isLiquid());
    }

    static boolean normalPiston(World world, int x, int y, int z)
    {
        return world.getBlock(x, y, z) == Blocks.PISTON;
    }

    static int chestId(World world, int x, int y, int z)
    {
        Block block = world.getBlock(x, y, z);
        return block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST ? Block.getId(block) : 0;
    }

    static boolean container(World world, int x, int y, int z)
    {
        Block block = world.getBlock(x, y, z);
        return block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block == Blocks.DISPENSER
                || block == Blocks.FURNACE || block == Blocks.LIT_FURNACE || block == Blocks.DROPPER
                || block == Blocks.HOPPER || block == Blocks.BREWING_STAND || block == Blocks.ENDER_CHEST;
    }

    static boolean access(World world, int x, int y, int z)
    {
        Block block = world.getBlock(x, y, z);
        return block == Blocks.WOODEN_DOOR || block == Blocks.TRAPDOOR || block == Blocks.LEVER
                || block == Blocks.STONE_BUTTON || block == Blocks.WOODEN_BUTTON || block == Blocks.FENCE_GATE;
    }

    static void message(ServerPlayerEntity player, String text)
    {
        for (String line : text.split("\\r?\\n"))
        {
            List<LegacyChatPart> parts = LegacyChatPart.parse(line);
            // A neutral parent keeps later siblings from inheriting the first run's formatting.
            LiteralText root = parts.size() > 1 ? new LiteralText("") : null;
            for (LegacyChatPart part : parts)
            {
                LiteralText run = new LiteralText(part.text);
                Style style = run.getStyle();
                if (part.color != 0)
                    for (Formatting color : Formatting.values())
                        if (color.getCode() == part.color) style.setColor(color);
                if (part.bold) style.setBold(true);
                if (part.italic) style.setItalic(true);
                if (part.underlined) style.setUnderlined(true);
                if (part.strikethrough) style.setStrikethrough(true);
                if (part.obfuscated) style.setObfuscated(true);
                if (root == null) root = run;
                else root.append(run);
            }
            if (root != null) player.sendMessage(root);
        }
    }

    /** A null marker resends the current block and metadata. */
    static void update(ServerPlayerEntity player, BlockPoint pos, LegacyMarker marker)
    {
        if (player.networkHandler == null) return;
        BlockUpdateS2CPacket packet = new BlockUpdateS2CPacket(pos.x(), pos.y(), pos.z(), player.world);
        if (marker != null)
        {
            ((BlockUpdateAccessor) packet).gp3d$block(Block.byId(marker.blockId(Block.getId(Blocks.GOLD_BLOCK))));
            ((BlockUpdateAccessor) packet).gp3d$metadata(0);
        }
        player.networkHandler.sendPacket(packet);
    }
}
