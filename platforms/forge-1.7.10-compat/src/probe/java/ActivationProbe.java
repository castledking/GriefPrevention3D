import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** Test JVM only. Force a late channelActive, optionally inside the hybrid's pending-set transfer. */
public final class ActivationProbe implements ClassFileTransformer, Opcodes
{
    private static final String MANAGER = "net/minecraft/network/NetworkManager";
    private static final String SYSTEM = "net/minecraft/network/NetworkSystem";
    private static final String ACTIVATION = "com/griefprevention/login/Activation";
    private static final Queue<ActivationProbe> waiting = new ConcurrentLinkedQueue<>();
    private static final ThreadLocal<ActivationProbe> current = new ThreadLocal<>();
    private static String mode;

    private final CountDownLatch activate = new CountDownLatch(1);
    private final CountDownLatch published = new CountDownLatch(1);

    public static void premain(String option, Instrumentation instrumentation)
    {
        if (!"delay".equals(option) && !"before".equals(option) && !"after".equals(option))
            throw new IllegalArgumentException("Expected delay, before or after");
        mode = option;
        instrumentation.addTransformer(new ActivationProbe());
    }

    public static void delay() throws InterruptedException
    {
        Thread.sleep(150);
        System.out.println("[GP3D test] activation delay");
    }

    public static void begin() throws InterruptedException
    {
        ActivationProbe connection = new ActivationProbe();
        current.set(connection);
        waiting.add(connection);
        if (!connection.activate.await(5, TimeUnit.SECONDS)) throw new AssertionError("No hybrid transfer");
    }

    public static void finish()
    {
        current.get().published.countDown();
        current.remove();
    }

    // The tick waits only for the Netty callback to finish. It never edits either collection.
    public static void before() throws InterruptedException { transfer("before"); }
    public static void after() throws InterruptedException { transfer("after"); }

    private static void transfer(String timing) throws InterruptedException
    {
        ActivationProbe connection = waiting.poll();
        if (connection == null) return;
        connection.activate.countDown();
        if (!connection.published.await(5, TimeUnit.SECONDS)) throw new AssertionError("No activation");
        System.out.println("[GP3D test] activation " + timing);
    }

    private static MethodInsnNode hook(String method)
    {
        return new MethodInsnNode(INVOKESTATIC, "ActivationProbe", method, "()V", false);
    }

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes)
    {
        if (!MANAGER.equals(name) && ("delay".equals(mode) || (!SYSTEM.equals(name) && !ACTIVATION.equals(name))))
            return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (Object entry : node.methods)
        {
            MethodNode method = (MethodNode) entry;
            if ("channelActive".equals(method.name))
            {
                if (MANAGER.equals(name)) method.instructions.insert(hook("delay".equals(mode) ? "delay" : "begin"));
                else if (ACTIVATION.equals(name))
                    for (AbstractInsnNode insn : method.instructions.toArray())
                        if (insn.getOpcode() == RETURN) method.instructions.insertBefore(insn, hook("finish"));
            }
            if (SYSTEM.equals(name) && "func_151269_c".equals(method.name))
                for (AbstractInsnNode insn : method.instructions.toArray())
                {
                    if (insn.getOpcode() != INVOKEINTERFACE) continue;
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if (!"java/util/List".equals(call.owner) || !"addAll".equals(call.name)) continue;
                    if ("before".equals(mode)) method.instructions.insertBefore(insn, hook("before"));
                    else method.instructions.insert(insn, hook("after"));
                }
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }
}
