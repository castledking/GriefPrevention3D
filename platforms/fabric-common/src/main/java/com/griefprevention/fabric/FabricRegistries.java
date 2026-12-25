package com.griefprevention.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/**
 * Blocks, items and entity types by id, for what no field names on every release an adapter serves.
 * Everything that touches the registries themselves is here, so that the adapters for older releases,
 * whose registries work differently, have one class to replace.
 */
@ApiStatus.Internal
public final class FabricRegistries
{
    private FabricRegistries()
    {
    }

    public static @NotNull Block block(@NotNull String vanillaId)
    {
        return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(vanillaId));
    }

    public static @NotNull Item item(@NotNull String vanillaId)
    {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(vanillaId));
    }

    static @NotNull Optional<Item> findItem(@NotNull Identifier id)
    {
        return BuiltInRegistries.ITEM.getOptional(id);
    }

    static @NotNull EntityType<?> entityType(@NotNull String vanillaId)
    {
        return BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(vanillaId));
    }

    static @NotNull Identifier id(@NotNull Block block)
    {
        return BuiltInRegistries.BLOCK.getKey(block);
    }

    static @NotNull Identifier id(@NotNull Item item)
    {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    static @NotNull Identifier typeId(@NotNull Entity entity)
    {
        return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
    }

    /** @return the path of the biome's id, or nothing for a biome that is not registered */
    static @NotNull String biomeName(@NotNull ServerLevel level, @NotNull BlockPos pos)
    {
        return level.getBiome(pos).unwrapKey().map(key -> key.identifier().getPath()).orElse("");
    }
}
