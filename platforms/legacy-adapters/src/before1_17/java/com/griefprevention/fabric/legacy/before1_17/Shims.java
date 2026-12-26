package com.griefprevention.fabric.legacy.before1_17;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.Constants;
import com.griefprevention.fabric.legacy.annotation.InstanceOf;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import com.griefprevention.fabric.mixin.before1_17.FallingBlockEntityAccessor;
import com.griefprevention.fabric.mixin.before1_17.MobEffectAccessor;
import com.griefprevention.fabric.mixin.before1_17.PistonStructureResolverAccessor;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.phys.Vec3;

import java.util.List;

@Absent({
        "net.minecraft.world.level.block.CandleCakeBlock as net.minecraft.world.level.block.Block",
        "net.minecraft.world.level.block.CauldronBlock as net.minecraft.world.level.block.Block",
        "net.minecraft.world.level.block.CaveVinesBlock as net.minecraft.world.level.block.Block",
        "net.minecraft.world.level.block.CaveVinesPlantBlock as net.minecraft.world.level.block.Block",
        "net.minecraft.world.level.block.WoolCarpetBlock as net.minecraft.world.level.block.Block",
        "net.minecraft.world.item.HoneycombItem as net.minecraft.world.item.Item",
        "net.minecraft.world.item.SolidBucketItem as net.minecraft.world.item.Item",
        "com.griefprevention.fabric.FabricInventories"
})
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.level.block.Blocks")
    static final class BlockConstants
    {
        /** Nothing is ever one of these. */
        @Constants({"COPPER_ORE", "DEEPSLATE", "DEEPSLATE_COAL_ORE", "DEEPSLATE_COPPER_ORE", "DEEPSLATE_DIAMOND_ORE",
                "DEEPSLATE_EMERALD_ORE", "DEEPSLATE_GOLD_ORE", "DEEPSLATE_IRON_ORE", "DEEPSLATE_LAPIS_ORE",
                "DEEPSLATE_REDSTONE_ORE"})
        static Block missing(String id)
        {
            return null;
        }
    }

    /** One block was every kind of cauldron, and it is the one now called abstract. */
    @ShimFor("net.minecraft.world.level.block.CauldronBlock")
    static final class Cauldrons
    {
        @InstanceOf
        static boolean isCauldron(Object block)
        {
            return block instanceof AbstractCauldronBlock;
        }
    }

    @Static
    @ShimFor("com.griefprevention.fabric.FabricInventories")
    static final class Inventories
    {
        static void resend(ServerPlayer player, AbstractContainerMenu menu)
        {
            player.refreshContainer(menu);
        }

        // The field is a List here and a NonNullList on 1.17 and later.
        static List<Slot> slots(AbstractContainerMenu menu)
        {
            return menu.slots;
        }
    }

    @ShimFor("net.minecraft.world.level.LevelHeightAccessor")
    static final class Heights
    {
        static int getMinY(BlockGetter level)
        {
            return 0;
        }

        static int getMaxY(BlockGetter level)
        {
            return level.getMaxBuildHeight() - 1;
        }
    }

    @Static
    @ShimFor("net.minecraft.ChatFormatting")
    static final class ChatFormattings
    {
        static ChatFormatting getByCode(char code)
        {
            for (ChatFormatting formatting : ChatFormatting.values())
            {
                if (formatting.toString().charAt(1) == Character.toLowerCase(code))
                {
                    return formatting;
                }
            }
            return null;
        }
    }

    @ShimFor("net.minecraft.network.chat.Style")
    static final class Styles
    {
        static Style withColor(Style style, int rgb)
        {
            return style.withColor(TextColor.fromRgb(rgb));
        }

        static Style withObfuscated(Style style, Boolean on)
        {
            return on ? style.applyFormat(ChatFormatting.OBFUSCATED) : style;
        }

        static Style withStrikethrough(Style style, Boolean on)
        {
            return on ? style.applyFormat(ChatFormatting.STRIKETHROUGH) : style;
        }

        static Style withUnderlined(Style style, Boolean on)
        {
            return on ? style.applyFormat(ChatFormatting.UNDERLINE) : style;
        }
    }

    @ShimFor("net.minecraft.world.entity.Entity")
    static final class Entities
    {
        static void discard(Entity entity)
        {
            entity.remove();
        }

        static Entity getFirstPassenger(Entity entity)
        {
            return entity.getPassengers().isEmpty() ? null : entity.getPassengers().get(0);
        }

        static int getBlockY(Entity entity)
        {
            return Mth.floor(entity.getY());
        }

        static Vec3 getEyePosition(Entity entity)
        {
            return entity.getEyePosition(1.0F);
        }

        static float getXRot(Entity entity)
        {
            return entity.xRot;
        }

        static float getYRot(Entity entity)
        {
            return entity.yRot;
        }
    }

    @ShimFor("net.minecraft.world.entity.player.Player")
    static final class Players
    {
        static Abilities getAbilities(Player player)
        {
            return player.abilities;
        }

        static Inventory getInventory(Player player)
        {
            return player.inventory;
        }
    }

    @ShimFor("net.minecraft.world.entity.item.FallingBlockEntity")
    static final class FallingBlocks
    {
        static BlockPos getStartPos(FallingBlockEntity entity)
        {
            return entity.getEntityData().get(FallingBlockEntityAccessor.griefPrevention$startPos());
        }
    }

    @ShimFor("net.minecraft.world.item.ItemStack")
    static final class ItemStacks
    {
        static boolean is(ItemStack stack, Item item)
        {
            return stack.getItem() == item;
        }
    }

    @ShimFor("net.minecraft.world.effect.MobEffect")
    static final class Effects
    {
        static boolean isBeneficial(MobEffect effect)
        {
            return ((MobEffectAccessor) effect).griefPrevention$getCategory() == MobEffectCategory.BENEFICIAL;
        }
    }

    @ShimFor("net.minecraft.world.level.block.piston.PistonStructureResolver")
    static final class PistonResolvers
    {
        static Direction getPushDirection(PistonStructureResolver resolver)
        {
            return ((PistonStructureResolverAccessor) resolver).griefPrevention$getPushDirection();
        }
    }
}
