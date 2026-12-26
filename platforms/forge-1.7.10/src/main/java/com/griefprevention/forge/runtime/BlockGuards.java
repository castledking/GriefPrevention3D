package com.griefprevention.forge.runtime;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.BonemealEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.UseHoeEvent;
import net.minecraftforge.event.world.BlockEvent;

/** Both hosts must check each block of a placement and both ends of bucket use. */
public abstract class BlockGuards
{
    protected abstract boolean build(EntityPlayer player, World world, int x, int y, int z);

    protected boolean replace(EntityPlayer player, World world, int x, int y, int z)
    {
        return build(player, world, x, y, z);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void breaking(BlockEvent.BreakEvent e)
    {
        if (!replace(e.getPlayer(), e.world, e.x, e.y, e.z))
            e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void placing(BlockEvent.PlaceEvent e)
    {
        if (!replace(e.player, e.world, e.x, e.y, e.z))
            e.setCanceled(true);
        if (e instanceof BlockEvent.MultiPlaceEvent)
        {
            for (BlockSnapshot b : ((BlockEvent.MultiPlaceEvent) e).getReplacedBlockSnapshots())
            {
                if (!replace(e.player, b.world, b.x, b.y, b.z))
                    e.setCanceled(true);
            }
        }
    }

    @SubscribeEvent public void hoe(UseHoeEvent e)
    {
        if (!build(e.entityPlayer, e.world, e.x, e.y, e.z)) e.setCanceled(true);
    }

    @SubscribeEvent public void meal(BonemealEvent e)
    {
        if (!build(e.entityPlayer, e.world, e.x, e.y, e.z)) e.setCanceled(true);
    }

    @SubscribeEvent public void bucket(FillBucketEvent e)
    {
        MovingObjectPosition p = e.target;
        if (p == null) return;
        ForgeDirection face = ForgeDirection.getOrientation(p.field_72310_e);
        if (!build(e.entityPlayer, e.world, p.field_72311_b, p.field_72312_c, p.field_72309_d)
                || !build(e.entityPlayer, e.world, p.field_72311_b + face.offsetX, p.field_72312_c + face.offsetY,
                p.field_72309_d + face.offsetZ)) e.setCanceled(true);
    }
}
