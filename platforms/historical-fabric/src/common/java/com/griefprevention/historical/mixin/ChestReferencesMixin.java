package com.griefprevention.historical.mixin;

import com.griefprevention.historical.ChestReferences;
import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(ChestBlockEntity.class)
abstract class ChestReferencesMixin implements ChestReferences.Storage
{
    @Shadow private ItemStack[] inventory;

    @Inject(method = "getItem(I)Lnet/minecraft/item/ItemStack;", at = @At("RETURN"))
    private void gp3d$readStack(CallbackInfoReturnable<ItemStack> ci)
    {
        MachineAccess.shared((ChestBlockEntity) (Object) this, ci.getReturnValue());
    }

    @Inject(method = "setItem(ILnet/minecraft/item/ItemStack;)V", at = @At("TAIL"))
    private void gp3d$insertStack(int slot, ItemStack item, CallbackInfo ci)
    {
        if (item != null && inventory[slot] == item) MachineAccess.shared((ChestBlockEntity) (Object) this, item);
    }

    @Override
    public void gp3d$detach(Set<ItemStack> exposed)
    {
        // Only replace stacks still in this chest. Preserve vanilla contents
        // without calling a guarded setter or causing another block update.
        for (int slot = 0; slot < inventory.length; ++slot)
        {
            ItemStack stack = inventory[slot];
            if (stack != null && exposed.contains(stack)) inventory[slot] = stack.copy();
        }
    }
}
