package com.griefprevention.login.bootstrap;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** Gate the server-only TCP activation and FML completion changes independently. */
public final class LoginTransformer implements IClassTransformer
{
    private final ConnectionTransformer connections = new ConnectionTransformer();
    private static final String NETWORK = "cpw/mods/fml/common/network/";
    private static final String DISPATCHER = NETWORK + "handshake/NetworkDispatcher";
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
            case "f98ad5bc49a62cd78e20084e689ffc9677c21f67989eb1df000469783fc28015": // Forge 1614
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
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        System.out.println("[GP3D] FML login compatibility active for " + hash);
        return writer.toByteArray();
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
