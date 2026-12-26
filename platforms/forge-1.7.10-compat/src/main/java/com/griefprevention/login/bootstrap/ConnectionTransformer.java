package com.griefprevention.login.bootstrap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Publish activated TCP managers on the server thread, outside the hybrid pending-set transfer. */
final class ConnectionTransformer implements Opcodes
{
    private static final String SYSTEM = "net/minecraft/network/NetworkSystem";
    private static final String QUEUE = "java/util/concurrent/LinkedBlockingQueue";
    private static final String FIELD = "gp3d$activated";
    private volatile String expectedInitializer;

    byte[] transform(boolean initializer, byte[] bytes)
    {
        String hash = LoginTransformer.fingerprint(bytes);
        if (initializer)
        {
            // Never suppress a host's add unless its tick consumer has already been installed.
            if (hash.equals(expectedInitializer))
            {
                byte[] result = stageConnections(bytes);
                System.out.println("[GP3D] FML activation compatibility active for " + hash);
                return result;
            }
        }
        else
        {
            String expected = matchingInitializer(hash);
            if (expected != null)
            {
                byte[] result = installQueue(bytes);
                expectedInitializer = expected;
                return result;
            }
        }
        System.err.println("[GP3D] Unrecognized network class pair at " + hash + ", activation compatibility inactive");
        return bytes;
    }

    private static String matchingInitializer(String system)
    {
        switch (system)
        {
            case "b789c19719914dee9b93c8b0fe82c3af8864d27063db9fa7e0d7844fb4e475b8": // Forge 1614
                return "3da17a5d305bdf610f2ecf37c7a8870f8d7840db72fdba19dbeb92834983eedb";
            case "1883ec2f26f12e6067fbd657aefbdc07a3e3bd18ee211deeb1d622deaddd9bb1": // Crucible 5.4
                return "c7eddd991297a8fada04b1ebd86ebf6a74f732ff41213ef005d1db3e6d1a5925";
            case "0f2ea681a3a3c65686c43156f900babde63460d683acf970d569afbcd99353b7": // Thermos 57 and 58
                return "2393e4b96897c4b92129c6985120c354ced2a8132b2550a534430c7dd01c6f02";
            default:
                return null;
        }
    }

    private static byte[] installQueue(byte[] bytes)
    {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        node.fields.add(new FieldNode(ACC_FINAL | ACC_SYNTHETIC, FIELD, "L" + QUEUE + ";", null, null));
        int constructors = 0, ticks = 0;
        for (Object entry : node.methods)
        {
            MethodNode method = (MethodNode) entry;
            InsnList code = new InsnList();
            if ("<init>".equals(method.name) && "(Lnet/minecraft/server/MinecraftServer;)V".equals(method.desc))
            {
                code.add(new VarInsnNode(ALOAD, 0));
                code.add(new TypeInsnNode(NEW, QUEUE));
                code.add(new InsnNode(DUP));
                code.add(new MethodInsnNode(INVOKESPECIAL, QUEUE, "<init>", "()V", false));
                code.add(new FieldInsnNode(PUTFIELD, SYSTEM, FIELD, "L" + QUEUE + ";"));
                for (AbstractInsnNode insn : method.instructions.toArray())
                    if (insn.getOpcode() == RETURN)
                    {
                        method.instructions.insertBefore(insn, code);
                        constructors++;
                    }
            }
            if ("func_151269_c".equals(method.name) && "()V".equals(method.desc))
            {
                // drainTo takes one snapshot. Concurrent arrivals stay queued for the next tick.
                code.add(new VarInsnNode(ALOAD, 0));
                code.add(new FieldInsnNode(GETFIELD, SYSTEM, FIELD, "L" + QUEUE + ";"));
                code.add(new VarInsnNode(ALOAD, 0));
                code.add(new FieldInsnNode(GETFIELD, SYSTEM, "field_151272_f", "Ljava/util/List;"));
                code.add(new MethodInsnNode(INVOKEVIRTUAL, QUEUE, "drainTo", "(Ljava/util/Collection;)I", false));
                code.add(new InsnNode(POP));
                method.instructions.insert(code);
                ticks++;
            }
        }
        if (constructors != 1 || ticks != 1) throw new IllegalStateException("Unexpected NetworkSystem layout");
        return write(node);
    }

    private static byte[] stageConnections(byte[] bytes)
    {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        int lists = 0, sets = 0;
        for (Object entry : node.methods)
        {
            MethodNode method = (MethodNode) entry;
            if (!"initChannel".equals(method.name) || !"(Lio/netty/channel/Channel;)V".equals(method.desc)) continue;
            for (AbstractInsnNode insn : method.instructions.toArray())
            {
                if (insn.getOpcode() != INVOKEINTERFACE) continue;
                MethodInsnNode call = (MethodInsnNode) insn;
                if (!"add".equals(call.name) || !"(Ljava/lang/Object;)Z".equals(call.desc)) continue;
                if ("java/util/List".equals(call.owner)) lists++;
                else if ("java/util/Set".equals(call.owner)) sets++;
                else continue;
                // The next pipeline operation installs packet_handler on this same event loop.
                // Keep the manager on the stack and discard the early publication destination.
                InsnList code = new InsnList();
                code.add(new InsnNode(SWAP));
                code.add(new InsnNode(POP));
                code.add(new VarInsnNode(ALOAD, 1));
                code.add(new VarInsnNode(ALOAD, 0));
                code.add(new FieldInsnNode(GETFIELD, SYSTEM + "$1", "this$0", "L" + SYSTEM + ";"));
                code.add(new FieldInsnNode(GETFIELD, SYSTEM, FIELD, "L" + QUEUE + ";"));
                code.add(new MethodInsnNode(INVOKESTATIC, "com/griefprevention/login/Activation", "stage",
                        "(Lnet/minecraft/network/NetworkManager;Lio/netty/channel/Channel;L" + QUEUE + ";)V", false));
                if (call.getNext().getOpcode() != POP) throw new IllegalStateException("Unexpected add result use");
                method.instructions.insertBefore(call, code);
                method.instructions.remove(call.getNext());
                method.instructions.remove(call);
            }
        }
        if (lists != 1 || sets > 1) throw new IllegalStateException("Unexpected TCP registration layout");
        return write(node);
    }

    private static byte[] write(ClassNode node)
    {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
