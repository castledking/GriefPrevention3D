package com.griefprevention.fabric.legacy.before1_20;

import com.griefprevention.fabric.ModPlatform;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * A client that uses an entity first says where on it, and says so again without a place if nothing
 * came of that, which is what trades, leads, name tags and mounts go by. Fabric API only told of the
 * first until well into 1.19, so the mod's own mixin asks again for the second.
 */
@Static
@ShimFor("com.griefprevention.fabric.FabricUseEntityEvent")
public final class EntityUse
{
    private static final List<ModPlatform.UseEntityListener> LISTENERS = new ArrayList<>();

    private EntityUse()
    {
    }

    static void register(ModPlatform.UseEntityListener listener)
    {
        UseEntityCallback.EVENT.register(listener::onUseEntity);
        LISTENERS.add(listener);
    }

    public static InteractionResult ask(Player player, Level level, InteractionHand hand, Entity entity)
    {
        for (ModPlatform.UseEntityListener listener : LISTENERS)
        {
            InteractionResult result = listener.onUseEntity(player, level, hand, entity, null);
            if (result != InteractionResult.PASS)
            {
                return result;
            }
        }
        return InteractionResult.PASS;
    }
}
