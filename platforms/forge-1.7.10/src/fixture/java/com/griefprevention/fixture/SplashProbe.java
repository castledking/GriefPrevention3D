package com.griefprevention.fixture;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.EntityWitch;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityPotion;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayerFactory;

import static com.griefprevention.fixture.ForgeFixture.check;

/** Tick a real projectile with multiple effects. The direct hit and the secondary target can differ in trust. */
final class SplashProbe
{
    private static final Potion SPEED = Potion.field_76424_c, POISON = Potion.field_76436_u,
            JUMP = Potion.field_76430_j, HARM = Potion.field_76433_i, HEAL = Potion.field_76432_h;

    static void verify(WorldServer world, String phase, EntityPlayerMP owner, EntityPlayerMP guest)
    {
        switch (phase)
        {
            case "boundary":
                pigs(world, null, 4, 150, 1, false, false);
                pigs(world, guest, 4, 160, 1, false, false);
                pigs(world, FakePlayerFactory.get(world, owner.func_146103_bH()), 4, 170, 1, false, false);
                pigs(world, owner, 4, 180, 1, false, true);
                undead(world);
                break;
            case "trusted": case "container":
                pigs(world, guest, 4, 150, 1, false, phase.equals("trusted"));
                break;
            case "3d": pigs(world, guest, -2, 6, -2, true, false); break;
            case "shape": pigs(world, guest, 42, 150, 45, false, false); break;
            case "pvp": case "safe": players(guest, owner, phase.equals("pvp")); break;
            default: throw new AssertionError(phase);
        }
    }

    private static void pigs(WorldServer world, EntityLivingBase source, int x, int y, int z,
                             boolean vertical, boolean allowed)
    {
        EntityPig inside = new EntityPig(world), outside = new EntityPig(world);
        inside.func_70107_b(x + .5, y, z + .5);
        outside.func_70107_b(x + (vertical ? .5 : 1.5), vertical ? y + 1 : y, z + .5);
        try
        {
            check(world.func_72838_d(inside) && world.func_72838_d(outside), "splash spawn");
            float health = inside.func_110143_aJ(), wildHealth = outside.func_110143_aJ();
            throwAt(source, outside, 1.5, POISON, SPEED, JUMP, HARM);
            check(outside.func_70644_a(POISON) && outside.func_70644_a(SPEED)
                    && outside.func_70644_a(JUMP) && outside.func_110143_aJ() < wildHealth, "splash wilderness");
            check(inside.func_70644_a(SPEED), "splash beneficial effect in claim");
            boolean poison = inside.func_70644_a(POISON), jump = inside.func_70644_a(JUMP);
            boolean harm = inside.func_110143_aJ() < health;
            check(poison == allowed && jump == allowed && harm == allowed,
                    "splash claimed animal expected " + allowed + ", poison=" + poison + ", jump=" + jump + ", harm=" + harm);
        }
        finally
        {
            inside.func_70106_y();
            outside.func_70106_y();
        }
    }

    private static void undead(WorldServer world)
    {
        EntityZombie zombie = new EntityZombie(world);
        zombie.func_70107_b(4.5, 190, 1.5);
        try
        {
            check(world.func_72838_d(zombie), "splash zombie spawn");
            zombie.func_70606_j(10);
            throwAt(null, zombie, 2.5, HEAL);
            check(zombie.func_110143_aJ() == 10, "splash healing must not hurt claimed undead");
            throwAt(null, zombie, 2.5, HARM);
            check(zombie.func_110143_aJ() > 10, "splash harming can heal claimed undead");
        }
        finally
        {
            zombie.func_70106_y();
        }
    }

    private static void players(EntityPlayerMP guest, EntityPlayerMP owner, boolean pvp)
    {
        double gx = guest.field_70165_t, ox = owner.field_70165_t;
        boolean immune = guest.field_71075_bZ.field_75102_a;
        float health = guest.func_110143_aJ();
        try
        {
            // Both test clients normally use creative mode. Check actual damage as well as poison.
            guest.field_71075_bZ.field_75102_a = false;
            guest.field_70172_ad = 0;
            playerHit(guest, owner, pvp);
            check(guest.func_70644_a(POISON) && guest.func_110143_aJ() < health, "splash self hit");
            guest.func_70107_b(5.5, guest.field_70163_u, guest.field_70161_v);
            playerHit(guest, owner, pvp);
            playerHit(null, owner, false);
            playerHit(new EntityWitch(owner.field_70170_p), owner, true);
            guest.func_70107_b(gx, guest.field_70163_u, guest.field_70161_v);
            owner.func_70107_b(5.5, owner.field_70163_u, owner.field_70161_v);
            playerHit(guest, owner, pvp);
            playerHit(null, owner, true);
        }
        finally
        {
            guest.func_70107_b(gx, guest.field_70163_u, guest.field_70161_v);
            owner.func_70107_b(ox, owner.field_70163_u, owner.field_70161_v);
            guest.func_70674_bp();
            guest.func_70606_j(health);
            guest.field_70172_ad = 0;
            guest.field_71075_bZ.field_75102_a = immune;
        }
    }

    private static void playerHit(EntityLivingBase source, EntityPlayerMP target, boolean allowed)
    {
        float health = target.func_110143_aJ();
        boolean immune = target.field_71075_bZ.field_75102_a;
        try
        {
            target.field_71075_bZ.field_75102_a = false;
            target.field_70172_ad = 0;
            throwAt(source, target, 2.5, POISON, SPEED, HARM);
            boolean poison = target.func_70644_a(POISON), harm = target.func_110143_aJ() < health;
            check(target.func_70644_a(SPEED) && poison == allowed && harm == allowed,
                    "splash player expected " + allowed + ", poison=" + poison + ", harm=" + harm);
        }
        finally
        {
            target.func_70674_bp();
            target.func_70606_j(health);
            target.field_70172_ad = 0;
            target.field_71075_bZ.field_75102_a = immune;
        }
    }

    private static void throwAt(EntityLivingBase source, EntityLivingBase target, double height, Potion... effects)
    {
        NBTTagList list = new NBTTagList();
        for (Potion effect : effects)
            list.func_74742_a(new PotionEffect(effect.field_76415_H, 200).func_82719_a(new NBTTagCompound()));
        ItemStack stack = new ItemStack(Items.field_151068_bn, 1, 16384);
        stack.func_77983_a("CustomPotionEffects", list);
        EntityPotion shot = source == null ? new EntityPotion(target.field_70170_p, 0, 0, 0, stack)
                : new EntityPotion(target.field_70170_p, source, stack);
        shot.func_70107_b(target.field_70165_t, target.field_70163_u + height, target.field_70161_v);
        shot.field_70159_w = shot.field_70179_y = 0;
        shot.field_70181_x = -2;
        shot.func_70071_h_();
        check(shot.field_70128_L, "splash collision");
    }
}
