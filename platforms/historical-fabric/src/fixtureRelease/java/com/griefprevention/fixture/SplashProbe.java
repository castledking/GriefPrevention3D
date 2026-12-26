package com.griefprevention.fixture;

import com.griefprevention.fixture.mixin.PlayerAccess;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.living.effect.StatusEffectInstance;
import net.minecraft.entity.living.mob.monster.ZombieEntity;
import net.minecraft.entity.projectile.PotionEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import static net.minecraft.entity.living.effect.StatusEffect.*;

/** A real splash across two permission domains, mixing both vanilla delivery paths. */
final class SplashProbe
{
    static void run(ServerPlayerEntity player, String action)
    {
        World world = player.world;
        switch (action)
        {
            case "environment":
                // Keep clear of the lightning probe. Vanilla can still strike removed pigs in this tick.
                animals(world, null, 11, 150, 108, false, false);
                animals(world, Blocks.syntheticOwner(world), 11, 150, 108, false, false);
                animals(world, (ServerPlayerEntity) world.getPlayer("ClaimOwner"), 11, 150, 108, false, true);
                undead(world, player);
                break;
            case "denied":
            case "allowed":
                animals(world, player, 11, 150, 108, false, action.equals("allowed"));
                break;
            case "volume":
                animals(world, player, 6, 107, 106, true, false);
                break;
            case "shape":
                animals(world, player, 9, 150, 110, false, false);
                break;
            case "safe":
            case "pvp":
                players(player, (ServerPlayerEntity) world.getPlayer("ClaimOwner"), action.equals("pvp"));
                break;
            default:
                return;
        }
        System.out.println("[GP3D test] verified splash " + action);
    }

    private static void animals(World world, LivingEntity source, int x, int y, int z, boolean vertical, boolean allowed)
    {
        LivingEntity inside = Blocks.pig(world);
        LivingEntity outside = Blocks.pig(world);
        inside.setPosition(x + .5, y, z + .5);
        outside.setPosition(inside.x + (vertical ? 0 : 1), y + (vertical ? 1 : 0), inside.z);
        try
        {
            check(world.addEntity(inside) && world.addEntity(outside), "animal spawn");
            float protectedHealth = inside.getHealth();
            float wildHealth = outside.getHealth();
            throwAt(source, outside, 1.5, POISON, SPEED, JUMP_BOOST, INSTANT_DAMAGE);
            check(outside.hasStatusEffect(POISON) && outside.hasStatusEffect(SPEED)
                    && outside.hasStatusEffect(JUMP_BOOST) && outside.getHealth() < wildHealth, "wilderness animal");
            check(inside.hasStatusEffect(SPEED), "helpful effect inside");
            boolean poison = inside.hasStatusEffect(POISON);
            boolean jump = inside.hasStatusEffect(JUMP_BOOST);
            boolean harm = inside.getHealth() < protectedHealth;
            check(poison == allowed && jump == allowed && harm == allowed,
                    "animal expected " + allowed + ", poison=" + poison + ", jump=" + jump + ", harm=" + harm);
        }
        finally
        {
            inside.remove();
            outside.remove();
        }
    }

    private static void undead(World world, LivingEntity source)
    {
        LivingEntity zombie = new ZombieEntity(world);
        zombie.setPosition(11.5, 150, 108.5);
        try
        {
            check(world.addEntity(zombie), "zombie spawn");
            zombie.setHealth(10);
            throwAt(source, zombie, 2.5, INSTANT_HEALTH);
            check(zombie.getHealth() == 10, "healing potion damaging protected undead");
            throwAt(source, zombie, 2.5, INSTANT_DAMAGE);
            check(zombie.getHealth() > 10, "harming potion healing protected undead");
        }
        finally
        {
            zombie.remove();
        }
    }

    private static void players(ServerPlayerEntity source, ServerPlayerEntity target, boolean pvp)
    {
        double sourceX = source.x;
        double targetX = target.x;
        float health = source.getHealth();
        ((PlayerAccess) source).gp3dTest$immunity(0);
        ((PlayerAccess) target).gp3dTest$immunity(0);
        source.invulnerableTimer = 0;
        try
        {
            playerHit(source, target, pvp, "both inside");
            check(source.hasStatusEffect(POISON) && source.getHealth() < health, "self effects");
            source.clearStatusEffects();

            // Temporarily move only one endpoint outside, staying in the same chunk.
            source.setPosition(13.5, source.y, source.z);
            playerHit(source, target, pvp, "target inside");
            playerHit(null, target, false, "ownerless inside");
            source.setPosition(sourceX, source.y, source.z);
            target.setPosition(13.5, target.y, target.z);
            playerHit(source, target, pvp, "thrower inside");
            playerHit(null, target, true, "ownerless wilderness");
        }
        finally
        {
            source.setPosition(sourceX, source.y, source.z);
            target.setPosition(targetX, target.y, target.z);
            source.clearStatusEffects();
            source.setHealth(health);
            source.invulnerableTimer = 0;
        }
    }

    private static void playerHit(LivingEntity source, ServerPlayerEntity target, boolean allowed, String label)
    {
        float health = target.getHealth();
        target.invulnerableTimer = 0;
        try
        {
            throwAt(source, target, 2.5, POISON, SPEED, INSTANT_DAMAGE);
            check(target.hasStatusEffect(SPEED), "helpful effect " + label);
            check(target.hasStatusEffect(POISON) == allowed && (target.getHealth() < health) == allowed,
                    label + " expected " + allowed);
        }
        finally
        {
            target.clearStatusEffects();
            target.setHealth(health);
            target.invulnerableTimer = 0;
        }
    }

    private static void throwAt(LivingEntity source, LivingEntity target, double height, StatusEffect... effects)
    {
        NbtList list = new NbtList();
        for (StatusEffect effect : effects)
            list.addElement(new StatusEffectInstance(effect.id, 200).toNbt(new NbtCompound()));
        ItemStack stack = new ItemStack(Items.POTION, 1, 16384);
        stack.addToNbt("CustomPotionEffects", list);
        PotionEntity potion = source == null ? new PotionEntity(target.world, target.x, target.y + height, target.z, stack)
                : new PotionEntity(target.world, source, stack);
        potion.setPosition(target.x, target.y + height, target.z);
        potion.velocityX = potion.velocityZ = 0;
        potion.velocityY = -2;
        potion.tick();
        check(potion.removed, "collision");
    }

    private static void check(boolean result, String message)
    {
        if (!result) throw new AssertionError("splash " + message);
    }
}
