package com.griefprevention.fabric.legacy.before1_19_3;

import com.griefprevention.fabric.legacy.ChatHook;
import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.Field;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;

import java.util.Optional;
import java.util.function.BiConsumer;

@Absent({
        "net.minecraft.world.level.block.CeilingHangingSignBlock as net.minecraft.world.level.block.Block",
        "net.minecraft.world.level.block.WallHangingSignBlock as net.minecraft.world.level.block.Block",
        "com.griefprevention.fabric.FabricRegistries",
        "com.griefprevention.fabric.FabricChatEvent"
})
final class Shims
{
    private Shims()
    {
    }

    @Static
    @ShimFor("com.griefprevention.fabric.FabricRegistries")
    static final class Registries
    {
        static Block block(String vanillaId)
        {
            return Registry.BLOCK.get(new Identifier(vanillaId));
        }

        static Item item(String vanillaId)
        {
            return Registry.ITEM.get(new Identifier(vanillaId));
        }

        static Optional<Item> findItem(Identifier id)
        {
            return Registry.ITEM.getOptional(id);
        }

        static EntityType<?> entityType(String vanillaId)
        {
            return Registry.ENTITY_TYPE.get(new Identifier(vanillaId));
        }

        static Identifier id(Block block)
        {
            return Registry.BLOCK.getKey(block);
        }

        static Identifier id(Item item)
        {
            return Registry.ITEM.getKey(item);
        }

        static Identifier typeId(Entity entity)
        {
            return Registry.ENTITY_TYPE.getKey(entity.getType());
        }

        static String biomeName(ServerLevel level, BlockPos pos)
        {
            return level.getBiome(pos).unwrapKey().map(key -> key.identifier().getPath()).orElse("");
        }
    }

    @ShimFor("net.minecraft.world.level.Explosion$BlockInteraction")
    static final class BlockInteractions
    {
        @Field
        static Explosion.BlockInteraction KEEP()
        {
            return Explosion.BlockInteraction.NONE;
        }
    }

    @ShimFor("net.minecraft.world.level.block.Blocks")
    static final class BlockConstants
    {
        @Field
        static Block CHISELED_BOOKSHELF()
        {
            return null;
        }
    }

    @Static
    @ShimFor("com.griefprevention.fabric.FabricChatEvent")
    static final class ChatEvent
    {
        static void register(BiConsumer<ServerPlayer, String> listener)
        {
            ChatHook.listen(listener);
        }
    }
}
