package com.griefprevention.forge.bootstrap;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Forge 1.7.10 has no cancellable events for these vanilla operations. Match exact SRG signatures. */
public final class ProtectionTransformer implements IClassTransformer, Opcodes
{
    private static final String HOOKS = "com/griefprevention/forge/runtime/WorldHooks";
    private static final String MACHINE = "com/griefprevention/forge/runtime/MachineHooks";
    // Crucible supplies the Bukkit mechanics. The companion contains only the tile guards.
    private final boolean machinesOnly = getClass().getResource("/gp3d-crucible.marker") != null;
    private static final String WORLD = "Lnet/minecraft/world/World;";
    private static final String CHUNK = "Lnet/minecraft/world/chunk/Chunk;";
    private static final String STACK = "Lnet/minecraft/item/ItemStack;";
    private static final String TILE = "Lnet/minecraft/tileentity/TileEntity;";
    private static final String TICK = "(" + WORLD + "IIILjava/util/Random;)V";

    @Override public byte[] transform(String name, String type, byte[] bytes)
    {
        if (bytes == null || type == null) return bytes;
        final boolean world = type.equals("net.minecraft.world.World");
        final boolean chunk = type.equals("net.minecraft.world.chunk.Chunk");
        final boolean inventory = type.equals("net.minecraft.tileentity.TileEntityChest")
                || type.equals("net.minecraft.tileentity.TileEntityHopper")
                || type.equals("net.minecraft.tileentity.TileEntityDispenser")
                || type.equals("net.minecraft.tileentity.TileEntityFurnace")
                || type.equals("net.minecraft.tileentity.TileEntityBrewingStand")
                || type.equals("net.minecraft.tileentity.TileEntityBeacon");
        final boolean machine = world || chunk || inventory;
        if (machinesOnly && !machine) return bytes;
        final boolean piston = type.equals("net.minecraft.block.BlockPistonBase");
        final boolean fluid = type.equals("net.minecraft.block.BlockDynamicLiquid");
        final boolean dispenser = type.equals("net.minecraft.block.BlockDispenser");
        final boolean fire = type.equals("net.minecraft.block.BlockFire");
        final boolean lava = type.equals("net.minecraft.block.BlockStaticLiquid");
        if (!machine && !piston && !fluid && !fire && !lava && !dispenser) return bytes;

        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        int changes = 0;
        for (Object entry : node.methods)
        {
            MethodNode method = (MethodNode) entry;
            String key = method.name + method.desc;
            if (piston && key.equals("func_149696_a(" + WORLD + "IIIII)Z"))
            {
                guard(method, "piston", 1, 5, IRETURN);
                changes++;
            }
            if ((fluid || lava || dispenser) && key.equals("func_149674_a" + TICK))
            {
                guard(method, dispenser ? "dispense" : fluid ? "fluid" : "lava", 1, 3, RETURN);
                changes++;
            }
            if (fire && (key.equals("tryCatchFire(" + WORLD + "IIIILjava/util/Random;ILnet/minecraftforge/common/util/ForgeDirection;)V")
                    || key.equals("func_149845_m(" + WORLD + "III)I")))
            {
                guard(method, "burn", 1, 3, key.endsWith("V") ? RETURN : IRETURN);
                changes++;
            }
            if (inventory)
            {
                switch (key)
                {
                    case "func_70301_a(I)" + STACK:
                    case "func_70298_a(II)" + STACK:
                    case "func_70304_b(I)" + STACK:
                    case "func_70299_a(I" + STACK + ")V":
                        guard(method, MACHINE, "inventory", TILE, 0, 0, key.endsWith("V") ? RETURN : ARETURN);
                        changes++;
                        break;
                }
            }
            if (chunk)
            {
                switch (key)
                {
                    case "func_150807_a(IIILnet/minecraft/block/Block;I)Z":
                    case "func_76589_b(IIII)Z":
                    case "func_150812_a(III" + TILE + ")V":
                    case "func_150805_f(III)V":
                    case "func_150806_e(III)" + TILE:
                        int result = key.endsWith("Z") ? IRETURN : key.endsWith("V") ? RETURN : ARETURN;
                        guard(method, MACHINE, "chunk", CHUNK, 0, 3, result);
                        changes++;
                        break;
                }
            }
            if (!world) continue;
            switch (key)
            {
                case "func_72939_s()V":
                    // Keep the actor on the stack for exactly one tile tick, even when a mod throws.
                    for (AbstractInsnNode insn : method.instructions.toArray())
                    {
                        if (!(insn instanceof MethodInsnNode)) continue;
                        MethodInsnNode call = (MethodInsnNode) insn;
                        if (call.owner.equals("net/minecraft/tileentity/TileEntity")
                                && call.name.equals("func_145845_h") && call.desc.equals("()V"))
                        {
                            method.instructions.set(call, new MethodInsnNode(INVOKESTATIC, MACHINE, "tick", "(" + TILE + ")V", false));
                            changes++;
                        }
                    }
                    break;
                case "func_147465_d(IIILnet/minecraft/block/Block;II)Z":
                case "func_72921_c(IIIII)Z":
                    guard(method, "machine", 0, 3, IRETURN);
                    changes++;
                    break;
                case "func_147455_a(III" + TILE + ")V":
                case "func_147475_p(III)V":
                    guard(method, "machine", 0, 3, RETURN);
                    changes++;
                    break;
                case "func_147438_o(III)" + TILE:
                    guard(method, "machine", 0, 3, ARETURN);
                    changes++;
                    break;
            }
        }
        if (changes != (world ? 6 : chunk ? 5 : inventory ? 4 : fire ? 2 : 1))
            throw new IllegalStateException("GP3D did not find all required protection hooks in " + type + " (" + changes + ")");
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static void guard(MethodNode method, String hook, int slot, int integers, int result)
    {
        guard(method, "machine".equals(hook) ? MACHINE : HOOKS, hook, WORLD, slot, integers, result);
    }

    private static void guard(MethodNode method, String owner, String hook, String receiver,
                              int slot, int integers, int result)
    {
        InsnList prefix = new InsnList();
        prefix.add(new VarInsnNode(ALOAD, slot));
        for (int i = 1; i <= integers; i++) prefix.add(new VarInsnNode(ILOAD, slot + i));
        String descriptor = "(" + receiver + "IIIII".substring(0, integers) + ")Z";
        prefix.add(new MethodInsnNode(INVOKESTATIC, owner, hook, descriptor, false));
        LabelNode proceed = new LabelNode();
        prefix.add(new JumpInsnNode(IFNE, proceed));
        if (result != RETURN) prefix.add(new InsnNode(result == ARETURN ? ACONST_NULL : ICONST_0));
        prefix.add(new InsnNode(result));
        prefix.add(proceed);
        prefix.add(new FrameNode(F_SAME, 0, null, 0, null));
        method.instructions.insert(prefix);
    }
}
