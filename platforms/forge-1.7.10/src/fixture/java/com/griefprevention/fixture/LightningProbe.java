package com.griefprevention.fixture;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.EntityLightningBolt;
import net.minecraft.entity.monster.EntityPigZombie;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.init.Blocks;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityStruckByLightningEvent;

/** The 2D claim ends at x=4. Strike each side with pigs and flammable sites on both sides. */
public final class LightningProbe
{
    private final World world;
    private final Strike inside, outside;
    private int ticks;

    static void start(World world)
    {
        LightningProbe probe = new LightningProbe(world);
        MinecraftForge.EVENT_BUS.register(probe);
        FMLCommonHandler.instance().bus().register(probe);
    }

    private LightningProbe(World world)
    {
        this.world = world;
        EnumDifficulty difficulty = world.field_73013_u;
        try
        {
            // Initial ignition requires normal or hard. Later flashes run at the server's usual setting.
            world.field_73013_u = EnumDifficulty.NORMAL;
            inside = new Strike(4, 64);
            outside = new Strike(5, 80);
        }
        finally
        {
            world.field_73013_u = difficulty;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void struck(EntityStruckByLightningEvent event)
    {
        Strike strike = event.lightning == inside.bolt ? inside : event.lightning == outside.bolt ? outside : null;
        if (strike == null) return;
        if (event.entity == strike.claimed) strike.denied = event.isCanceled();
        if (event.entity == strike.wild) strike.allowed = !event.isCanceled();
    }

    @SubscribeEvent public void tick(TickEvent.WorldTickEvent event)
    {
        if (event.world != world || event.phase != TickEvent.Phase.END) return;
        if (++ticks < 40 && (!inside.bolt.field_70128_L || !outside.bolt.field_70128_L)) return;
        FMLCommonHandler.instance().bus().unregister(this);
        MinecraftForge.EVENT_BUS.unregister(this);
        boolean insideOk = inside.verify();
        boolean outsideOk = outside.verify();
        ForgeFixture.check(insideOk && outsideOk, "lightning protection");
        System.out.println("GP3D lightning checks passed");
    }

    private final class Strike
    {
        final int x, y;
        final EntityLightningBolt bolt;
        final EntityPig claimed, wild;
        final String first;
        boolean denied, allowed;

        Strike(int x, int y)
        {
            this.x = x;
            this.y = y;
            for (int i = 3; i <= 6; i++) world.func_147449_b(i, y - 1, 0, Blocks.field_150424_aL);
            claimed = pig(4);
            wild = pig(6);
            bolt = new EntityLightningBolt(world, x + 0.5, y, 0.5) {
                @Override protected void func_70088_a()
                {
                    super.func_70088_a();
                    // Before the constructor rolls its offsets, select x+1 and x-1 at the same height.
                    field_70146_Z.setSeed(197L);
                }
            };
            first = fire();
            // Clear all initial fire. Only a later flash can light the center again.
            for (int i = 3; i <= 6; i++) world.func_147468_f(i, y, 0);
            ForgeFixture.check(world.func_72942_c(bolt), "lightning spawn");
        }

        EntityPig pig(int px)
        {
            for (int i = px - 1; i <= px + 1; i++)
                for (int z = 1; z <= 3; z++)
                    for (int j = y - 1; j <= y + 1; j++)
                        if (j < y || i != px || z != 2) world.func_147449_b(i, j, z, Blocks.field_150348_b);
            EntityPig pig = new EntityPig(world);
            pig.func_70107_b(px + 0.5, y, 2.5);
            ForgeFixture.check(world.func_72838_d(pig), "pig spawn");
            return pig;
        }

        String fire()
        {
            StringBuilder row = new StringBuilder();
            for (int i = 3; i <= 6; i++)
                row.append(world.func_147437_c(i, y, 0) ? '.' :
                        world.func_147439_a(i, y, 0) == Blocks.field_150480_ab ? 'F' : '?');
            return row.toString();
        }

        boolean verify()
        {
            int claimedZombies = 0, wildZombies = 0;
            for (Object raw : world.field_72996_f)
            {
                if (!(raw instanceof EntityPigZombie)) continue;
                Entity entity = (Entity) raw;
                if (entity.field_70128_L || Math.floor(entity.field_70163_u) != y || Math.floor(entity.field_70161_v) != 2)
                    continue;
                if (Math.floor(entity.field_70165_t) == 6) wildZombies++;
                else claimedZombies++;
                entity.func_70106_y();
            }
            String later = fire();
            System.out.println("GP3D lightning x=" + x + " first=" + first + " later=" + later
                    + " denied=" + denied + " allowed=" + allowed + " dead=" + claimed.field_70128_L
                    + "," + wild.field_70128_L + " zombies=" + claimedZombies + "," + wildZombies);
            boolean ok = bolt.field_70128_L && denied && allowed && !claimed.field_70128_L && wild.field_70128_L
                    && claimedZombies == 0 && wildZombies == 1
                    && first.equals(x == 4 ? "..F." : "..FF") && later.equals(x == 4 ? "...." : "..F.");
            claimed.func_70106_y();
            for (int i = 3; i <= 7; i++)
                for (int z = 0; z <= 3; z++)
                    for (int j = y + 1; j >= y - 1; j--) world.func_147468_f(i, j, z);
            return ok;
        }
    }
}
