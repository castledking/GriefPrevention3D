package com.griefprevention.forge.bootstrap;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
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
    private static final String PROTECTION = "com/griefprevention/forge/runtime/ForgeProtection";
    private static final String FIREBALL = "Lnet/minecraft/entity/projectile/EntityFireball;";
    private static final String LIVING = "Lnet/minecraft/entity/EntityLivingBase;";
    private static final String HOPPERS = "com/griefprevention/forge/runtime/HopperHooks";
    private static final String MACHINE = "com/griefprevention/forge/runtime/MachineHooks";
    // Crucible supplies the Bukkit mechanics. The companion contains only the tile guards.
    private final boolean machinesOnly = getClass().getResource("/gp3d-crucible.marker") != null;
    private static final String WORLD = "Lnet/minecraft/world/World;";
    private static final String BLOCK = "Lnet/minecraft/block/Block;";
    private static final String CHUNK = "Lnet/minecraft/world/chunk/Chunk;";
    private static final String INVENTORY = "Lnet/minecraft/inventory/IInventory;";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String DIRECTION = "Lnet/minecraftforge/common/util/ForgeDirection;";
    private static final String FLUID_STACK = "Lnet/minecraftforge/fluids/FluidStack;";
    private static final String PIPE_ITEMS = "buildcraft/transport/PipeTransportItems";
    private static final String PIPE_FLUIDS = "buildcraft/transport/PipeTransportFluids";
    private static final String PIPE_TILE = "buildcraft/transport/TileGenericPipe";
    private static final String BLOCKED_FACES = "gp3d$blockedFaces";
    private static final String TRAVELER = "buildcraft/transport/TravelingItem";
    private static final String TANK = "Lbuildcraft/factory/TileTank;";
    private static final String HOPPER = "Lnet/minecraft/tileentity/IHopper;";
    private static final String HOPPER_CLASS = "net/minecraft/tileentity/TileEntityHopper";
    private static final String LIST = "Ljava/util/List;";
    private static final String ITEM = "Lnet/minecraft/entity/item/EntityItem;";
    private static final String STACK = "Lnet/minecraft/item/ItemStack;";
    private static final String TILE = "Lnet/minecraft/tileentity/TileEntity;";
    private static final String TICK = "(" + WORLD + "IIILjava/util/Random;)V";

    @Override public byte[] transform(String name, String type, byte[] bytes)
    {
        if (bytes == null || type == null) return bytes;
        final boolean world = type.equals("net.minecraft.world.World");
        final boolean server = type.equals("net.minecraft.world.WorldServer");
        final boolean connection = type.equals("net.minecraft.network.NetHandlerPlayServer");
        final boolean players = type.equals("net.minecraft.server.management.ServerConfigurationManager");
        final boolean chunk = type.equals("net.minecraft.world.chunk.Chunk");
        final boolean anvil = type.equals("net.minecraft.world.chunk.storage.AnvilChunkLoader");
        final boolean hopper = type.equals("net.minecraft.tileentity.TileEntityHopper");
        final boolean combined = type.equals("net.minecraft.inventory.InventoryLargeChest");
        final boolean inventory = combined || hopper || type.equals("net.minecraft.tileentity.TileEntityChest")
                || type.equals("net.minecraft.entity.item.EntityMinecartContainer")
                || type.equals("net.minecraft.tileentity.TileEntityDispenser")
                || type.equals("net.minecraft.tileentity.TileEntityFurnace")
                || type.equals("net.minecraft.tileentity.TileEntityBrewingStand")
                || type.equals("net.minecraft.tileentity.TileEntityBeacon");
        final boolean machine = world || server || chunk || anvil || inventory;
        final boolean cart = type.equals("net.minecraft.entity.item.EntityMinecartHopper");
        final boolean piston = type.equals("net.minecraft.block.BlockPistonBase");
        final boolean fluid = type.equals("net.minecraft.block.BlockDynamicLiquid");
        final boolean dispenser = type.equals("net.minecraft.block.BlockDispenser");
        final boolean fire = type.equals("net.minecraft.block.BlockFire");
        final boolean smallFireball = type.equals("net.minecraft.entity.projectile.EntitySmallFireball");
        final boolean fireball = smallFireball || type.equals("net.minecraft.entity.projectile.EntityLargeFireball");
        final boolean potion = type.equals("net.minecraft.entity.projectile.EntityPotion");
        final boolean lightning = type.equals("net.minecraft.entity.effect.EntityLightningBolt");
        final boolean lava = type.equals("net.minecraft.block.BlockStaticLiquid");
        final boolean custom = !type.startsWith("net.minecraft.");
        if (!custom && !machine && (machinesOnly || !(players || connection || cart || piston || fluid || fire || fireball
                || potion || lightning || lava || dispenser))) return bytes;

        ClassReader reader = new ClassReader(bytes);
        int declaredTransfers = 0;
        if (custom)
        {
            // Do not resolve a mod's class hierarchy while FML is still loading it.
            // A subclass may override a single slot or fluid method.
            TransferMethods transfers = new TransferMethods(type);
            reader.accept(transfers, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            declaredTransfers = transfers.count;
            if (declaredTransfers == 0) return bytes;
        }
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        if (PIPE_FLUIDS.equals(node.name))
            node.visitField(ACC_PRIVATE | ACC_TRANSIENT | ACC_SYNTHETIC, BLOCKED_FACES, "I", null, null).visitEnd();
        int changes = 0;
        for (Object entry : node.methods)
        {
            MethodNode method = (MethodNode) entry;
            String key = method.name + method.desc;
            if (connection && (key.equals("func_147355_a(Lnet/minecraft/network/play/client/C09PacketHeldItemChange;)V")
                    || key.equals("func_147345_a(Lnet/minecraft/network/play/client/C07PacketPlayerDigging;)V")))
            {
                InsnList prefix = new InsnList();
                prefix.add(new VarInsnNode(ALOAD, 0));
                prefix.add(new VarInsnNode(ALOAD, 1));
                String hook = method.name.equals("func_147355_a") ? "passSlot" : "passDig";
                prefix.add(new MethodInsnNode(INVOKESTATIC, PROTECTION, hook,
                        "(Lnet/minecraft/network/NetHandlerPlayServer;" + method.desc.substring(1, method.desc.length() - 1) + "Z", false));
                insertGuard(method, prefix, RETURN);
                changes++;
            }
            if (players && key.equals("func_152610_b(Lcom/mojang/authlib/GameProfile;)V"))
            {
                // A window click can be processed before the next tick after /deop.
                for (AbstractInsnNode insn : method.instructions.toArray())
                {
                    if (insn.getOpcode() != RETURN) continue;
                    method.instructions.insertBefore(insn, new MethodInsnNode(INVOKESTATIC,
                            PROTECTION, "operatorsChanged", "()V", false));
                    changes++;
                }
            }
            if (piston && key.equals("func_149696_a(" + WORLD + "IIIII)Z"))
            {
                guard(method, "piston", 1, 5, IRETURN);
                changes++;
            }
            if ((fluid || dispenser) && key.equals("func_149674_a" + TICK))
            {
                guard(method, dispenser ? "dispense" : "fluid", 1, 3, RETURN);
                changes++;
            }
            if (fire && (key.equals("tryCatchFire(" + WORLD + "IIIILjava/util/Random;ILnet/minecraftforge/common/util/ForgeDirection;)V")
                    || key.equals("func_149845_m(" + WORLD + "III)I")))
            {
                guard(method, "burn", 1, 3, key.endsWith("V") ? RETURN : IRETURN);
                changes++;
            }
            if (potion && key.equals("func_70184_a(Lnet/minecraft/util/MovingObjectPosition;)V"))
            {
                // Preserve vanilla's distance, duration and direct-hit calculation for each recipient.
                String instantArgs = LIVING + LIVING + "ID";
                MethodInsnNode instant = requireCall(method, "net/minecraft/potion/Potion",
                        "func_76402_a", "(" + instantArgs + ")V");
                method.instructions.set(instant, new MethodInsnNode(INVOKESTATIC, PROTECTION, "instantSplash",
                        "(Lnet/minecraft/potion/Potion;" + instantArgs + ")V", false));
                String effect = "Lnet/minecraft/potion/PotionEffect;";
                MethodInsnNode timed = requireCall(method, "net/minecraft/entity/EntityLivingBase",
                        "func_70690_d", "(" + effect + ")V");
                method.instructions.insertBefore(timed, new VarInsnNode(ALOAD, 0));
                method.instructions.set(timed, new MethodInsnNode(INVOKESTATIC, PROTECTION, "timedSplash",
                        "(" + LIVING + effect + "Lnet/minecraft/entity/projectile/EntityPotion;)V", false));
                changes++;
            }
            if (fireball && key.equals("func_70227_a(Lnet/minecraft/util/MovingObjectPosition;)V"))
            {
                String damage = "Lnet/minecraft/util/DamageSource;F";
                MethodInsnNode hit = requireCall(method, "net/minecraft/entity/Entity", "func_70097_a", "(" + damage + ")Z");
                method.instructions.insertBefore(hit, new VarInsnNode(ALOAD, 0));
                method.instructions.set(hit, new MethodInsnNode(INVOKESTATIC, PROTECTION, "fireballHit",
                        "(Lnet/minecraft/entity/Entity;" + damage + FIREBALL + ")Z", false));
                if (smallFireball)
                {
                    MethodInsnNode place = requireCall(method, "net/minecraft/world/World", "func_147449_b", "(III" + BLOCK + ")Z");
                    method.instructions.insertBefore(place, new VarInsnNode(ALOAD, 0));
                    method.instructions.set(place, new MethodInsnNode(INVOKESTATIC, PROTECTION, "fireballIgnite",
                            "(" + WORLD + "III" + BLOCK + FIREBALL + ")Z", false));
                }
                changes++;
            }
            if ((lava && key.equals("func_149674_a" + TICK))
                    || (lightning && (key.equals("<init>(" + WORLD + "DDD)V") || key.equals("func_70071_h_()V"))))
            {
                // One lava tick or lightning strike can target both sides of a claim.
                int sites = 0;
                for (AbstractInsnNode insn : method.instructions.toArray())
                {
                    if (!(insn instanceof MethodInsnNode)) continue;
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if (!call.owner.equals("net/minecraft/world/World") || !call.name.equals("func_147449_b")
                            || !call.desc.equals("(III" + BLOCK + ")Z")) continue;
                    method.instructions.set(call, new MethodInsnNode(INVOKESTATIC, HOOKS, "ignite",
                            "(" + WORLD + "III" + BLOCK + ")Z", false));
                    sites++;
                }
                if (sites != (lava || method.name.equals("<init>") ? 2 : 1))
                    throw new IllegalStateException("GP3D unexpected ignition count in " + type + "." + method.name + ": " + sites);
                changes++;
            }
            if (!machinesOnly && (hopper || cart) && hookHopper(method, key, cart)) changes++;
            if (hopper && key.equals("func_145889_a(" + INVENTORY + STACK + "I)" + STACK))
            {
                // Reject before vanilla consumes an incoming stack, returning it unchanged.
                InsnList prefix = new InsnList();
                prefix.add(new VarInsnNode(ALOAD, 0));
                prefix.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "inventory", "(" + OBJECT + ")Z", false));
                insertGuard(method, prefix, ARETURN, new VarInsnNode(ALOAD, 1));
                changes++;
            }
            if (custom && fluidMethod(method.access, key))
            {
                guard(method, MACHINE, "fluid", OBJECT, 0, 0, key.endsWith("I") ? IRETURN : ARETURN);
                changes++;
            }
            if (custom && pipeMethod(type, method.name, method.desc))
            {
                hookPipe(method);
                changes++;
            }
            if (type.equals("buildcraft.factory.TileTank") && tankLink(method.access, key))
            {
                // BuildCraft also moves fluid between physical tanks via private storage,
                // without calling the neighboring tile's IFluidHandler methods.
                InsnList prefix = new InsnList();
                prefix.add(new VarInsnNode(ALOAD, 0));
                prefix.add(new InsnNode(method.name.equals("getTankBelow") ? ICONST_M1 : ICONST_1));
                prefix.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "tankLink", "(" + TILE + "I)Z", false));
                insertGuard(method, prefix, ARETURN);
                changes++;
            }
            if ((inventory || custom) && slotMethod(method.access, key))
            {
                // Track live slot reads and writes on the backing inventories. The double
                // chest delegates to a real tile and extraction transfers ownership.
                if (inventory && !combined && (key.equals("func_70301_a(I)" + STACK) || key.equals("func_70299_a(I" + STACK + ")V")))
                {
                    boolean read = key.endsWith(STACK);
                    for (AbstractInsnNode insn : method.instructions.toArray())
                    {
                        if (insn.getOpcode() != (read ? ARETURN : RETURN)) continue;
                        InsnList share = new InsnList();
                        share.add(read ? new InsnNode(DUP) : new VarInsnNode(ALOAD, 2));
                        share.add(new VarInsnNode(ALOAD, 0));
                        share.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "shared",
                                "(" + STACK + INVENTORY + ")V", false));
                        method.instructions.insertBefore(insn, share);
                    }
                }
                guard(method, MACHINE, "inventory", OBJECT, 0, 0, key.endsWith("V") ? RETURN : ARETURN);
                changes++;
            }
            if (anvil && key.equals("loadEntities(" + WORLD + "Lnet/minecraft/nbt/NBTTagCompound;" + CHUNK + ")V"))
            {
                // Forge registers saved tiles before the provider makes the chunk visible to World.getBlock.
                MethodInsnNode add = requireCall(method, "net/minecraft/world/chunk/Chunk", "func_150813_a", "(" + TILE + ")V");
                method.instructions.set(add, new MethodInsnNode(INVOKESTATIC, MACHINE, "restoreTile",
                        "(" + CHUNK + TILE + ")V", false));
                MethodInsnNode tick = requireCall(method, "net/minecraft/world/World", "func_147446_b", "(III" + BLOCK + "II)V");
                method.instructions.set(tick, new MethodInsnNode(INVOKESTATIC, MACHINE, "restoreTick",
                        "(" + WORLD + "III" + BLOCK + "II)V", false));
                changes++;
            }
            if (chunk)
            {
                switch (key)
                {
                    case "func_150812_a(III" + TILE + ")V":
                        InsnList prefix = new InsnList();
                        prefix.add(new VarInsnNode(ALOAD, 0));
                        for (int i = 1; i <= 3; ++i) prefix.add(new VarInsnNode(ILOAD, i));
                        prefix.add(new VarInsnNode(ALOAD, 4));
                        prefix.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "setTile", "(" + CHUNK + "III" + TILE + ")Z", false));
                        insertGuard(method, prefix, RETURN);
                        changes++;
                        break;
                    case "func_150807_a(IIILnet/minecraft/block/Block;I)Z":
                    case "func_76589_b(IIII)Z":
                    case "func_150805_f(III)V":
                    case "func_150806_e(III)" + TILE:
                        int result = key.endsWith("Z") ? IRETURN : key.endsWith("V") ? RETURN : ARETURN;
                        guard(method, MACHINE, "chunk", CHUNK, 0, 3, result);
                        changes++;
                        break;
                }
            }
            if (server && (key.equals("func_147454_a(III" + BLOCK + "II)V")
                    || key.equals("func_147446_b(III" + BLOCK + "II)V")
                    || key.equals("func_72955_a(Z)Z") || key.equals("func_147456_g()V")))
            {
                // Both scheduling methods are public. Only Anvil's exact restoration
                // may queue a custom tick on behalf of a different claim.
                boolean load = method.name.equals("func_147446_b");
                if (load || method.name.equals("func_147454_a"))
                {
                    InsnList prefix = new InsnList();
                    prefix.add(new VarInsnNode(ALOAD, 0));
                    for (int i = 1; i <= 3; ++i) prefix.add(new VarInsnNode(ILOAD, i));
                    prefix.add(new VarInsnNode(ALOAD, 4));
                    prefix.add(new MethodInsnNode(INVOKESTATIC, MACHINE, load ? "loadTick" : "schedule",
                            "(" + WORLD + "III" + BLOCK + ")Z", false));
                    insertGuard(method, prefix, RETURN);
                    changes++;
                    if (load) continue;
                }
                // Immediate, pending and random ticks invoke the same Block.updateTick.
                MethodInsnNode call = requireCall(method, "net/minecraft/block/Block", "func_149674_a", TICK);
                method.instructions.set(call, new MethodInsnNode(INVOKESTATIC, MACHINE, "scheduled",
                        "(" + BLOCK + TICK.substring(1), false));
                changes++;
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
        int expected = world ? 6 : server ? 5 : chunk ? 5 : inventory ? 4 : fire || lightning || connection ? 2 : custom ? declaredTransfers : 1;
        if (hopper) expected += machinesOnly ? 1 : 5; // shared insertion, native lookups, drop scan and pickup
        if (changes != expected)
            throw new IllegalStateException("GP3D did not find all required protection hooks in " + type + " (" + changes + ")");
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static final class TransferMethods extends ClassVisitor
    {
        private final String type;
        private int count;

        private TransferMethods(String type) { super(ASM5); this.type = type; }

        @Override public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions)
        {
            if (name.startsWith("func_70") && slotMethod(access, name + desc)
                    || (name.equals("fill") || name.equals("drain")) && fluidMethod(access, name + desc)
                    || type.equals("buildcraft.factory.TileTank") && tankLink(access, name + desc)
                    || pipeMethod(type, name, desc)) ++count;
            return null;
        }
    }

    private static boolean pipeMethod(String type, String name, String desc)
    {
        switch (type)
        {
            case "buildcraft.transport.TileGenericPipe":
                return name.equals("getTile") && desc.equals("(" + DIRECTION + "Z)" + TILE);
            case "buildcraft.transport.PipeTransportFluids":
                return name.equals("computeCurrentConnectionStatesAndTickFlows") && desc.equals("(S)I")
                        || name.equals("onNeighborChange") && desc.equals("(" + DIRECTION + ")V");
            case "buildcraft.transport.PipeTransportItems":
                return name.equals("getPossibleMovements") && desc.equals("(L" + TRAVELER + ";)" + LIST)
                        || name.equals("reverseItem") && desc.equals("(L" + TRAVELER + ";)V")
                        || name.equals("handleTileReached") && desc.equals("(L" + TRAVELER + ";" + TILE + ")V");
            default:
                return false;
        }
    }

    private static void hookPipe(MethodNode method)
    {
        if (method.name.equals("getTile"))
        {
            // BuildCraft caches adjacent tiles and can deliver directly to another
            // pipe, without going back through World or the inventory interfaces.
            for (AbstractInsnNode exit : method.instructions.toArray())
            {
                if (exit.getOpcode() != ARETURN) continue;
                InsnList check = new InsnList();
                check.add(new VarInsnNode(ALOAD, 0));
                check.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "pipeNeighbor", "(" + TILE + TILE + ")" + TILE, false));
                method.instructions.insertBefore(exit, check);
            }
        }
        else if (method.name.equals("handleTileReached"))
        {
            // The output was chosen before travel. A boundary can move by
            // the time the item reaches the next tile. Use the normal return
            // path instead of treating a now-inaccessible tile as open air.
            InsnList check = new InsnList();
            check.add(new VarInsnNode(ALOAD, 1));
            check.add(new FieldInsnNode(GETFIELD, TRAVELER, "output", DIRECTION));
            check.add(new VarInsnNode(ALOAD, 1));
            check.add(new FieldInsnNode(GETFIELD, TRAVELER, "input", DIRECTION));
            check.add(new VarInsnNode(ALOAD, 1));
            check.add(new FieldInsnNode(GETFIELD, TRAVELER, "blacklist", "Ljava/util/EnumSet;"));
            check.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "pipeHandoff",
                    "(" + DIRECTION + DIRECTION + "Ljava/util/Set;)Z", false));
            LabelNode proceed = new LabelNode();
            check.add(new JumpInsnNode(IFNE, proceed));
            check.add(new VarInsnNode(ALOAD, 0));
            check.add(new VarInsnNode(ALOAD, 1));
            check.add(new MethodInsnNode(INVOKEVIRTUAL, PIPE_ITEMS, "reverseItem", "(L" + TRAVELER + ";)V", false));
            check.add(new InsnNode(RETURN));
            check.add(proceed);
            check.add(new FrameNode(F_SAME, 0, null, 0, null));
            method.instructions.insert(check);
        }
        else if (method.name.equals("reverseItem"))
        {
            // Keep the chosen return visible to both the client packet and the save file.
            for (AbstractInsnNode insn : method.instructions.toArray())
            {
                if (insn.getOpcode() != INVOKEVIRTUAL) continue;
                MethodInsnNode resolve = (MethodInsnNode) insn;
                if (!resolve.owner.equals(PIPE_ITEMS) || !resolve.name.equals("resolveDestination")
                        || !resolve.desc.equals("(L" + TRAVELER + ";)" + DIRECTION)) continue;
                InsnList retry = new InsnList();
                retry.add(new VarInsnNode(ALOAD, 1));
                retry.add(new FieldInsnNode(GETFIELD, TRAVELER, "output", DIRECTION));
                retry.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "pipeReturn",
                        "(" + DIRECTION + DIRECTION + ")" + DIRECTION, false));
                method.instructions.insert(resolve, retry);
            }
        }
        else if (method.name.equals("onNeighborChange"))
        {
            // BuildCraft caches a denied face as disconnected until another
            // block update. Claim edits don't generate block updates.
            InsnList remember = new InsnList();
            remember.add(new VarInsnNode(ALOAD, 0));
            remember.add(new InsnNode(DUP));
            remember.add(new FieldInsnNode(GETFIELD, PIPE_FLUIDS, BLOCKED_FACES, "I"));
            remember.add(new VarInsnNode(ALOAD, 1));
            remember.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "pipeBlockedFaces", "(I" + DIRECTION + ")I", false));
            remember.add(new FieldInsnNode(PUTFIELD, PIPE_FLUIDS, BLOCKED_FACES, "I"));
            method.instructions.insert(remember);
            // On a claim edit a cached connection can disappear while this face
            // still holds fluid. Clear BuildCraft's connection state as usual,
            // but let moveToCenter recover the fluid on the next pipe tick.
            for (AbstractInsnNode insn : method.instructions.toArray())
            {
                if (insn.getOpcode() != INVOKEVIRTUAL) continue;
                MethodInsnNode reset = (MethodInsnNode) insn;
                if (!reset.owner.equals("buildcraft/transport/PipeTransportFluids$PipeSection")
                        || !reset.name.equals("reset") || !reset.desc.equals("()V")) continue;
                LabelNode clear = new LabelNode(), done = new LabelNode();
                InsnList check = new InsnList();
                check.add(new VarInsnNode(ALOAD, 1));
                check.add(new InsnNode(ICONST_1));
                check.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "pipeOutput", "(" + DIRECTION + "Z)Z", false));
                check.add(new JumpInsnNode(IFNE, clear));
                check.add(new InsnNode(POP));
                check.add(new JumpInsnNode(GOTO, done));
                check.add(clear);
                check.add(new FrameNode(F_SAME1, 0, null, 1, new Object[]{reset.owner}));
                method.instructions.insertBefore(reset, check);
                method.instructions.insert(reset, done);
                method.instructions.insert(done, new FrameNode(F_SAME, 0, null, 0, null));
            }
        }
        else if (method.name.equals("computeCurrentConnectionStatesAndTickFlows"))
        {
            // Let BuildCraft rebuild its physical connections and canReceive
            // cache itself, including any routing rules installed by the mod.
            LabelNode ready = new LabelNode();
            InsnList reconnect = new InsnList();
            reconnect.add(new VarInsnNode(ALOAD, 0));
            reconnect.add(new FieldInsnNode(GETFIELD, PIPE_FLUIDS, BLOCKED_FACES, "I"));
            reconnect.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "pipeReopened", "(I)Z", false));
            reconnect.add(new JumpInsnNode(IFEQ, ready));
            reconnect.add(new VarInsnNode(ALOAD, 0));
            reconnect.add(new FieldInsnNode(GETFIELD, PIPE_FLUIDS, "container", "L" + PIPE_TILE + ";"));
            reconnect.add(new MethodInsnNode(INVOKEVIRTUAL, PIPE_TILE, "scheduleNeighborChange", "()V", false));
            reconnect.add(ready);
            reconnect.add(new FrameNode(F_SAME, 0, null, 0, null));
            method.instructions.insert(reconnect);
            // BuildCraft caches canReceive across claim edits. Don't move fluid
            // into a disconnected output section that will reset on reload.
            for (AbstractInsnNode insn : method.instructions.toArray())
            {
                if (!(insn instanceof MethodInsnNode)) continue;
                MethodInsnNode output = (MethodInsnNode) insn;
                if (!output.owner.equals("buildcraft/transport/Pipe") || !output.name.equals("outputOpen")
                        || !output.desc.equals("(" + DIRECTION + ")Z")) continue;
                // Retain the face while letting the mod evaluate both existing and new outputs.
                method.instructions.insertBefore(output, new InsnNode(DUP_X1));
                method.instructions.insert(output, new MethodInsnNode(INVOKESTATIC, MACHINE, "pipeOutput",
                        "(" + DIRECTION + "Z)Z", false));
            }
        }
        else
        {
            // Use the mod's own return-path check if its default dead-end action
            // would launch the item into a different claim.
            for (AbstractInsnNode insn : method.instructions.toArray())
            {
                if (insn.getOpcode() != GETFIELD) continue;
                FieldInsnNode field = (FieldInsnNode) insn;
                if (!field.owner.equals(PIPE_ITEMS) || !field.name.equals("allowBouncing") || !field.desc.equals("Z")) continue;
                InsnList check = new InsnList();
                check.add(new VarInsnNode(ALOAD, 0));
                check.add(new FieldInsnNode(GETFIELD, PIPE_ITEMS, "container", "L" + PIPE_TILE + ";"));
                check.add(new VarInsnNode(ALOAD, 1));
                check.add(new FieldInsnNode(GETFIELD, TRAVELER, "input", DIRECTION));
                check.add(new MethodInsnNode(INVOKESTATIC, MACHINE, "bounce", "(Z" + TILE + DIRECTION + ")Z", false));
                method.instructions.insert(insn, check);
            }
        }
    }

    private static boolean tankLink(int access, String key)
    {
        return (access & (ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) == ACC_STATIC
                && (key.equals("getTankBelow(" + TANK + ")" + TANK) || key.equals("getTankAbove(" + TANK + ")" + TANK));
    }

    private static boolean fluidMethod(int access, String key)
    {
        if ((access & (ACC_PUBLIC | ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) != ACC_PUBLIC) return false;
        return key.equals("fill(" + DIRECTION + FLUID_STACK + "Z)I")
                || key.equals("drain(" + DIRECTION + FLUID_STACK + "Z)" + FLUID_STACK)
                || key.equals("drain(" + DIRECTION + "IZ)" + FLUID_STACK);
    }

    private static boolean slotMethod(int access, String key)
    {
        if ((access & (ACC_PUBLIC | ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) != ACC_PUBLIC) return false;
        switch (key)
        {
            case "func_70301_a(I)" + STACK:
            case "func_70298_a(II)" + STACK:
            case "func_70304_b(I)" + STACK:
            case "func_70299_a(I" + STACK + ")V":
                return true;
            default:
                return false;
        }
    }

    private static boolean hookHopper(MethodNode method, String key, boolean cart)
    {
        if (cart ? key.equals("func_96112_aD()Z") : key.equals("func_145897_a(" + WORLD + "DDD)" + ITEM))
        {
            // Both vanilla scans only inspect the first result. Filter before selection
            // so an inaccessible drop cannot prevent a permitted drop from being collected.
            MethodInsnNode query = requireCall(method, "net/minecraft/world/World", "func_82733_a",
                    "(Ljava/lang/Class;Lnet/minecraft/util/AxisAlignedBB;Lnet/minecraft/command/IEntitySelector;)" + LIST);
            InsnList filter = new InsnList();
            filter.add(new VarInsnNode(ALOAD, 0));
            if (!cart)
            {
                filter.add(new VarInsnNode(DLOAD, 1));
                filter.add(new VarInsnNode(DLOAD, 3));
                filter.add(new VarInsnNode(DLOAD, 5));
            }
            filter.add(new MethodInsnNode(INVOKESTATIC, HOPPERS, "eligible",
                    "(" + LIST + (cart ? HOPPER : WORLD + "DDD") + ")" + LIST, false));
            method.instructions.insert(query, filter);
            return true;
        }
        if (cart) return false;
        if (key.equals("func_145895_l()" + INVENTORY) || key.equals("func_145884_b(" + HOPPER + ")" + INVENTORY))
        {
            // Both push (this) and pull (IHopper, including minecarts) keep the source in local 0.
            MethodInsnNode lookup = requireCall(method, HOPPER_CLASS, "func_145893_b", "(" + WORLD + "DDD)" + INVENTORY);
            method.instructions.insertBefore(lookup, new VarInsnNode(ALOAD, 0));
            method.instructions.set(lookup, new MethodInsnNode(INVOKESTATIC, HOPPERS, "lookup",
                    "(" + WORLD + "DDD" + HOPPER + ")" + INVENTORY, false));
            return true;
        }
        if (key.equals("func_145898_a(" + INVENTORY + ITEM + ")Z"))
        {
            // Also used by the minecart's second, wider pickup scan.
            InsnList prefix = new InsnList();
            prefix.add(new VarInsnNode(ALOAD, 0));
            prefix.add(new VarInsnNode(ALOAD, 1));
            prefix.add(new MethodInsnNode(INVOKESTATIC, HOPPERS, "pickup", "(" + INVENTORY + ITEM + ")Z", false));
            insertGuard(method, prefix, IRETURN);
            return true;
        }
        return false;
    }

    private static MethodInsnNode requireCall(MethodNode method, String owner, String name, String desc)
    {
        MethodInsnNode found = null;
        for (AbstractInsnNode instruction : method.instructions.toArray())
        {
            if (!(instruction instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) instruction;
            if (!call.owner.equals(owner) || !call.name.equals(name) || !call.desc.equals(desc)) continue;
            if (found != null) throw new IllegalStateException("GP3D found multiple " + name + " calls in " + method.name);
            found = call;
        }
        if (found == null) throw new IllegalStateException("GP3D missing " + name + " in " + method.name);
        return found;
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
        insertGuard(method, prefix, result);
    }

    private static void insertGuard(MethodNode method, InsnList prefix, int result)
    {
        insertGuard(method, prefix, result, result == RETURN ? null : new InsnNode(result == ARETURN ? ACONST_NULL : ICONST_0));
    }

    private static void insertGuard(MethodNode method, InsnList prefix, int result, AbstractInsnNode fallback)
    {
        LabelNode proceed = new LabelNode();
        prefix.add(new JumpInsnNode(IFNE, proceed));
        if (fallback != null) prefix.add(fallback);
        prefix.add(new InsnNode(result));
        prefix.add(proceed);
        prefix.add(new FrameNode(F_SAME, 0, null, 0, null));
        method.instructions.insert(prefix);
    }
}
