package com.griefprevention.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.material.Directional;
import org.bukkit.material.MaterialData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class BlockDataCompat {

    private static final String BLOCK_DATA_CLASS = "org.bukkit.block.data.BlockData";
    private static final String CHEST_CLASS = "org.bukkit.block.data.type.Chest";
    private static final String CHEST_TYPE_CLASS = "org.bukkit.block.data.type.Chest$Type";
    private static final String DISPENSER_CLASS = "org.bukkit.block.data.type.Dispenser";
    private static final String LIGHTABLE_CLASS = "org.bukkit.block.data.Lightable";
    private static final String WATERLOGGED_CLASS = "org.bukkit.block.data.Waterlogged";
    private static final String SLAB_CLASS = "org.bukkit.block.data.type.Slab";
    private static final String WALL_SIGN_CLASS = "org.bukkit.block.data.type.WallSign";
    private static final String END_PORTAL_FRAME_CLASS = "org.bukkit.block.data.type.EndPortalFrame";

    private BlockDataCompat() {}

    public static boolean isModernChest(@NotNull Block block) {
        Object blockData = getBlockData(block);
        Class<?> chestClass = getClass(CHEST_CLASS);
        return blockData != null && chestClass != null && chestClass.isInstance(blockData);
    }

    public static boolean disconnectModernChest(@NotNull Block block, @NotNull Block relative, @NotNull Player player) {
        Object blockData = getBlockData(block);
        Object relativeData = getBlockData(relative);
        Class<?> chestClass = getClass(CHEST_CLASS);
        Class<?> chestTypeClass = getClass(CHEST_TYPE_CLASS);
        if (
            blockData == null ||
            relativeData == null ||
            chestClass == null ||
            chestTypeClass == null ||
            !chestClass.isInstance(blockData) ||
            !chestClass.isInstance(relativeData)
        ) {
            return false;
        }

        try {
            Object single = enumValue(chestTypeClass, "SINGLE");
            Method setType = chestClass.getMethod("setType", chestTypeClass);
            setType.invoke(blockData, single);
            setType.invoke(relativeData, single);
            setBlockData(block, blockData);
            setBlockData(relative, relativeData);
            sendBlockChange(player, relative.getLocation(), relativeData);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return false;
        }
    }

    public static boolean isChestTypeSingle(@NotNull Block block) {
        Object blockData = getBlockData(block);
        Class<?> chestClass = getClass(CHEST_CLASS);
        Class<?> chestTypeClass = getClass(CHEST_TYPE_CLASS);
        if (blockData == null || chestClass == null || chestTypeClass == null || !chestClass.isInstance(blockData)) {
            return true;
        }

        try {
            Object type = chestClass.getMethod("getType").invoke(blockData);
            Object single = enumValue(chestTypeClass, "SINGLE");
            return single.equals(type);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return true;
        }
    }

    public static boolean setChestType(@NotNull Block block, @NotNull String typeName) {
        Object blockData = getBlockData(block);
        Class<?> chestClass = getClass(CHEST_CLASS);
        Class<?> chestTypeClass = getClass(CHEST_TYPE_CLASS);
        if (blockData == null || chestClass == null || chestTypeClass == null || !chestClass.isInstance(blockData)) {
            return false;
        }

        try {
            Object typeValue = enumValue(chestTypeClass, typeName);
            Method setType = chestClass.getMethod("setType", chestTypeClass);
            setType.invoke(blockData, typeValue);
            setBlockData(block, blockData);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return false;
        }
    }

    public static @Nullable String getChestTypeName(@NotNull Block block) {
        Object blockData = getBlockData(block);
        Class<?> chestClass = getClass(CHEST_CLASS);
        Class<?> chestTypeClass = getClass(CHEST_TYPE_CLASS);
        if (blockData == null || chestClass == null || chestTypeClass == null || !chestClass.isInstance(blockData)) {
            return null;
        }
        try {
            Object type = chestClass.getMethod("getType").invoke(blockData);
            return type instanceof Enum ? ((Enum<?>) type).name() : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    public static @Nullable BlockFace getChestFacing(@NotNull Block block) {
        Object blockData = getBlockData(block);
        Class<?> chestClass = getClass(CHEST_CLASS);
        if (blockData == null || chestClass == null || !chestClass.isInstance(blockData)) {
            return null;
        }
        try {
            Object facing = chestClass.getMethod("getFacing").invoke(blockData);
            return facing instanceof BlockFace ? (BlockFace) facing : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    public static boolean setChestFacing(@NotNull Block block, @NotNull BlockFace facing) {
        Object blockData = getBlockData(block);
        Class<?> chestClass = getClass(CHEST_CLASS);
        if (blockData == null || chestClass == null || !chestClass.isInstance(blockData)) {
            return false;
        }
        try {
            chestClass.getMethod("setFacing", BlockFace.class).invoke(blockData, facing);
            setBlockData(block, blockData);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return false;
        }
    }

    public static @Nullable BlockFace getDispenserFacing(@NotNull Block block) {
        Object blockData = getBlockData(block);
        Class<?> dispenserClass = getClass(DISPENSER_CLASS);
        if (blockData != null && dispenserClass != null && dispenserClass.isInstance(blockData)) {
            try {
                Object facing = dispenserClass.getMethod("getFacing").invoke(blockData);
                if (facing instanceof BlockFace) {
                    return (BlockFace) facing;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Fall through to legacy material data.
            }
        }

        @SuppressWarnings("deprecation")
        MaterialData materialData = block.getState().getData();
        if (materialData instanceof Directional) {
            return ((Directional) materialData).getFacing();
        }
        return null;
    }

    public static @Nullable EntityChangeBlockEvent createLitChangeBlockEvent(
        @NotNull Entity entity,
        @NotNull Block block
    ) {
        Object blockData = getBlockData(block);
        Class<?> lightableClass = getClass(LIGHTABLE_CLASS);
        Class<?> blockDataClass = getClass(BLOCK_DATA_CLASS);
        if (
            blockData == null ||
            lightableClass == null ||
            blockDataClass == null ||
            !lightableClass.isInstance(blockData)
        ) {
            return null;
        }

        try {
            lightableClass.getMethod("setLit", boolean.class).invoke(blockData, true);
            Constructor<EntityChangeBlockEvent> constructor = EntityChangeBlockEvent.class.getConstructor(
                Entity.class,
                Block.class,
                blockDataClass
            );
            return constructor.newInstance(entity, block, blockData);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    public static boolean isWaterlogged(@NotNull Block block) {
        return Boolean.TRUE.equals(waterloggedState(getBlockData(block)));
    }

    /** For servers with waterlogging but no bucket destination in the event. */
    public static boolean canWaterlog(@NotNull Block block) {
        Object blockData = getBlockData(block);
        if (!Boolean.FALSE.equals(waterloggedState(blockData))) return false;

        // Double slabs implement Waterlogged, but divert water to the neighboring block.
        Class<?> slabClass = getClass(SLAB_CLASS);
        if (slabClass == null || !slabClass.isInstance(blockData)) return true;
        try {
            Object type = slabClass.getMethod("getType").invoke(blockData);
            return type instanceof Enum<?> && !"DOUBLE".equals(((Enum<?>) type).name());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return false;
        }
    }

    // Only a dry Waterlogged block returns false. Ordinary blocks have no waterlogged state.
    private static @Nullable Boolean waterloggedState(@Nullable Object blockData) {
        Class<?> waterloggedClass = getClass(WATERLOGGED_CLASS);
        if (blockData == null || waterloggedClass == null || !waterloggedClass.isInstance(blockData)) {
            return null;
        }
        try {
            return (Boolean) waterloggedClass.getMethod("isWaterlogged").invoke(blockData);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    public static boolean isWallSign(@NotNull Block block) {
        Object blockData = getBlockData(block);
        Class<?> wallSignClass = getClass(WALL_SIGN_CLASS);
        return blockData != null && wallSignClass != null && wallSignClass.isInstance(blockData);
    }

    public static boolean isWallSignFromBlockData(@Nullable Object blockData) {
        Class<?> wallSignClass = getClass(WALL_SIGN_CLASS);
        return blockData != null && wallSignClass != null && wallSignClass.isInstance(blockData);
    }

    public static @Nullable BlockFace getWallSignFacing(@NotNull Block block) {
        Object blockData = getBlockData(block);
        Class<?> wallSignClass = getClass(WALL_SIGN_CLASS);
        if (blockData == null || wallSignClass == null || !wallSignClass.isInstance(blockData)) {
            return null;
        }
        try {
            Object facing = wallSignClass.getMethod("getFacing").invoke(blockData);
            if (facing instanceof BlockFace) {
                return (BlockFace) facing;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
        return null;
    }

    public static @Nullable BlockFace getWallSignFacingFromBlockData(@Nullable Object blockData) {
        Class<?> wallSignClass = getClass(WALL_SIGN_CLASS);
        if (blockData == null || wallSignClass == null || !wallSignClass.isInstance(blockData)) {
            return null;
        }
        try {
            Object facing = wallSignClass.getMethod("getFacing").invoke(blockData);
            if (facing instanceof BlockFace) {
                return (BlockFace) facing;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
        return null;
    }

    public static boolean setBlockDataLit(@NotNull Block block, boolean lit) {
        Object blockData = getBlockData(block);
        Class<?> lightableClass = getClass(LIGHTABLE_CLASS);
        if (blockData == null || lightableClass == null || !lightableClass.isInstance(blockData)) {
            return false;
        }
        try {
            lightableClass.getMethod("setLit", boolean.class).invoke(blockData, lit);
            setBlockData(block, blockData);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return false;
        }
    }

    public static @Nullable Object createBlockData(@NotNull Material material) {
        try {
            return Material.class.getMethod("createBlockData").invoke(material);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    /**
     * Check whether an end portal frame already holds an eye of ender.
     *
     * @return null when the block's state can't be determined, e.g. a modded block data type
     */
    public static @Nullable Boolean endPortalFrameHasEye(@NotNull Block block) {
        Object blockData = getBlockData(block);
        if (blockData != null) {
            Class<?> frameClass = getClass(END_PORTAL_FRAME_CLASS);
            if (frameClass == null || !frameClass.isInstance(blockData)) return null;

            try {
                return (Boolean) frameClass.getMethod("hasEye").invoke(blockData);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
                return null;
            }
        }

        // Pre-1.13: the eye flag is bit 0x4 of the block's legacy data value
        return (getLegacyData(block) & 0x4) != 0;
    }

    private static int getLegacyData(@NotNull Block block) {
        try {
            Object data = Block.class.getMethod("getData").invoke(block);
            return data instanceof Byte ? ((Byte) data) & 0xFF : 0;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return 0;
        }
    }

    public static @Nullable Object getBlockData(@NotNull Block block) {
        try {
            return Block.class.getMethod("getBlockData").invoke(block);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    private static void setBlockData(@NotNull Block block, @NotNull Object blockData)
        throws ReflectiveOperationException {
        Class<?> blockDataClass = Class.forName(BLOCK_DATA_CLASS, false, BlockDataCompat.class.getClassLoader());
        Block.class.getMethod("setBlockData", blockDataClass).invoke(block, blockData);
    }

    private static void sendBlockChange(@NotNull Player player, @NotNull Location location, @NotNull Object blockData)
        throws ReflectiveOperationException {
        Class<?> blockDataClass = Class.forName(BLOCK_DATA_CLASS, false, BlockDataCompat.class.getClassLoader());
        Player.class.getMethod("sendBlockChange", Location.class, blockDataClass).invoke(player, location, blockData);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static @NotNull Object enumValue(@NotNull Class<?> enumClass, @NotNull String name) {
        return Enum.valueOf((Class<? extends Enum>) enumClass.asSubclass(Enum.class), name);
    }

    private static @Nullable Class<?> getClass(@NotNull String className) {
        try {
            return Class.forName(className, false, BlockDataCompat.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError exception) {
            return null;
        }
    }
}
