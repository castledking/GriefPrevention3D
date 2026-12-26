package com.griefprevention.login.bootstrap;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Gate the server-only TCP activation and FML completion changes independently. */
public final class LoginTransformer implements IClassTransformer
{
    private final ConnectionTransformer connections = new ConnectionTransformer();
    private static final String NETWORK = "cpw/mods/fml/common/network/";
    private static final String DISPATCHER = NETWORK + "handshake/NetworkDispatcher";
    private static final String FORGE_1614 = "f98ad5bc49a62cd78e20084e689ffc9677c21f67989eb1df000469783fc28015";
    private static final String VANILLA = "com/griefprevention/login/VanillaLogin";
    private static final String PAYLOAD = "(Lnet/minecraft/network/play/client/C17PacketCustomPayload;"
            + "Lio/netty/channel/ChannelHandlerContext;)Z";
    private static final String FORWARD = "(L" + NETWORK + "internal/FMLMessage$CompleteHandshake;L"
            + DISPATCHER + ";Lcpw/mods/fml/relauncher/Side;)Ljava/util/List;";

    @Override public byte[] transform(String name, String mapped, byte[] bytes)
    {
        if (bytes == null) return null;
        if ("net.minecraft.network.NetworkSystem".equals(mapped)) return connections.transform(false, bytes);
        if ("net.minecraft.network.NetworkSystem$1".equals(mapped)) return connections.transform(true, bytes);
        if (!"cpw.mods.fml.common.network.handshake.NetworkDispatcher".equals(mapped)) return bytes;
        String hash = fingerprint(bytes);
        // Post-deobfuscation bytecode, before this transformer. Leave untested modifications alone.
        switch (hash)
        {
            case FORGE_1614:
            case "3505a6a1c837d688f4b88698093216bb897be6df6d28770911f038e13e876a57": // Crucible 5.4
            case "26c8a54ca220097e9385b23e0788f22f12555f6bf10c30e05720db1b3796e0a6": // Thermos 57 and 58
                break;
            default:
                System.err.println("[GP3D] Unknown FML dispatcher " + hash + ", login compatibility inactive");
                return bytes;
        }

        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        int changed = 0;
        for (Object entry : node.methods)
        {
            MethodNode method = (MethodNode) entry;
            if (!"handleServerSideCustomPacket".equals(method.name) || !PAYLOAD.equals(method.desc)) continue;
            for (AbstractInsnNode insn : method.instructions.toArray())
            {
                if (insn.getOpcode() != Opcodes.INVOKESTATIC) continue;
                MethodInsnNode call = (MethodInsnNode) insn;
                if ((NETWORK + "internal/FMLNetworkHandler").equals(call.owner)
                        && "forwardHandshake".equals(call.name) && FORWARD.equals(call.desc))
                {
                    call.owner = "com/griefprevention/login/DeferredCompletion";
                    changed++;
                }
            }
        }
        if (changed != 1) throw new IllegalStateException("Unexpected FML completion call count " + changed);
        if (FORGE_1614.equals(hash) && vanillaOptIn())
            installVanillaLogin(node);
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        System.out.println("[GP3D] FML login compatibility active for " + hash);
        return writer.toByteArray();
    }

    private static boolean vanillaOptIn()
    {
        // This coremod can initialize before the protection mod moves the previous marker.
        // Read both locations without creating files or loading any GP3D classes here.
        Path config = Paths.get("config");
        Path plugins = Paths.get("plugins");
        Path data = plugins.resolve("GriefPreventionData");
        for (Path folder : new Path[]{config, plugins, data})
            if (!Files.notExists(folder, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) return false;

        String name = "gp3d-allow-vanilla-1.7.10";
        Path previous = config.resolve(name);
        Path current = data.resolve(name);
        // Exactly one ordinary marker. A dangling link, directory or duplicate is not an opt-in.
        if (Files.notExists(current, LinkOption.NOFOLLOW_LINKS)
                && Files.isRegularFile(previous, LinkOption.NOFOLLOW_LINKS)) return true;
        return Files.notExists(previous, LinkOption.NOFOLLOW_LINKS)
                && Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS);
    }

    // Only on native 1614, after the normal login checks and before a client can reply to ServerHello.
    private static void installVanillaLogin(ClassNode node)
    {
        int installed = 0;
        for (Object entry : node.methods)
        {
            MethodNode method = (MethodNode) entry;
            if (!"serverInitiateHandshake".equals(method.name) || !"()I".equals(method.desc)) continue;
            for (AbstractInsnNode insn : method.instructions.toArray())
            {
                if (!(insn instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode) insn;
                if (!"io/netty/channel/ChannelPipeline".equals(call.owner) || !"addFirst".equals(call.name)
                        || call.getNext().getOpcode() != Opcodes.POP) continue;
                // Reuse the pipeline returned by installation of fml:vanilla_detector.
                AbstractInsnNode pop = call.getNext();
                method.instructions.insertBefore(pop, new VarInsnNode(Opcodes.ALOAD, 0));
                method.instructions.set(pop, new MethodInsnNode(Opcodes.INVOKESTATIC, VANILLA, "watch",
                        "(Lio/netty/channel/ChannelPipeline;L" + DISPATCHER + ";)V", false));
                installed++;
            }
        }
        if (installed != 1) throw new IllegalStateException("Unexpected Forge handshake method count " + installed);

        // Keep the private ConnectionType enum inside the dispatcher. Use the same player setup
        // and event delivery as a successful FML login, with Forge's actual VANILLA type.
        String type = "L" + DISPATCHER + "$ConnectionType;";
        node.interfaces.add(VANILLA + "$Finish");
        MethodNode finish = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, "gp3d$finishVanilla",
                "()V", null, null);
        finish.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        finish.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, DISPATCHER + "$ConnectionType", "VANILLA", type));
        finish.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, DISPATCHER,
                "completeServerSideConnection", "(" + type + ")V", false));
        finish.instructions.add(new InsnNode(Opcodes.RETURN));
        finish.maxLocals = 1;
        finish.maxStack = 2;
        node.methods.add(finish);
        System.out.println("[GP3D] Experimental Forge 1614 vanilla login enabled");
    }

    static String fingerprint(byte[] bytes)
    {
        try
        {
            StringBuilder hex = new StringBuilder();
            for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) hex.append(String.format("%02x", value));
            return hex.toString();
        }
        catch (NoSuchAlgorithmException impossible)
        {
            throw new AssertionError(impossible);
        }
    }
}
