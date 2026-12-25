package com.griefprevention.neoforge.bootstrap;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WrapMethodFallbackTest
{
    /** A class as Mixin leaves it: the handlers are methods of the target, and nothing calls them. */
    public static class Target
    {
        public String log = "";

        public long add(int a, long b, double c)
        {
            return a + b + (long) c;
        }

        @WrapMethod(method = "add")
        private long wrapAdd(int a, long b, double c, Operation<Long> original)
        {
            return a < 0 ? -1 : original.call(a * 2, b, c) * 10;
        }

        public void note(String text)
        {
            this.log += text;
        }

        @WrapMethod(method = "note(Ljava/lang/String;)V")
        private void wrapNote(String text, Operation<Void> original)
        {
            original.call("<");
            original.call(text);
            original.call(">");
        }

        public static boolean allowed(String name)
        {
            if (name == null)
            {
                throw new IllegalArgumentException("nobody");
            }
            return true;
        }

        @WrapMethod(method = "allowed")
        private static boolean wrapAllowed(String name, Operation<Boolean> original)
        {
            return original.call(name) && !name.equals("griefer");
        }
    }

    public static class NothingToWrap
    {
        @WrapMethod(method = "gone")
        private void wrapGone(Operation<Void> original)
        {
            original.call();
        }
    }

    public static class OptionalWrap
    {
        @WrapMethod(method = "gone", require = 0)
        private void wrapGone(Operation<Void> original)
        {
            original.call();
        }
    }

    @Test
    void theHandlerDecidesAndTheOperationRunsTheMethodItWraps() throws Exception
    {
        Class<?> type = load(wrapped(Target.class));
        Object target = type.getConstructor().newInstance();

        assertEquals(90L, type.getMethod("add", int.class, long.class, double.class).invoke(target, 2, 3L, 2.5));
        assertEquals(-1L, type.getMethod("add", int.class, long.class, double.class).invoke(target, -2, 3L, 2.5));
        type.getMethod("note", String.class).invoke(target, "hi");
        assertEquals("<hi>", type.getField("log").get(target));
    }

    @Test
    void staticMethodsAreWrappedAndTheirExceptionsPassThrough() throws Exception
    {
        Class<?> type = load(wrapped(Target.class));

        assertEquals(true, type.getMethod("allowed", String.class).invoke(null, "owner"));
        assertEquals(false, type.getMethod("allowed", String.class).invoke(null, "griefer"));
        InvocationTargetException failure = assertThrows(InvocationTargetException.class,
                () -> type.getMethod("allowed", String.class).invoke(null, (Object) null));
        assertSame(IllegalArgumentException.class, failure.getCause().getClass());
    }

    @Test
    void aHandlerThatFindsNothingFailsUnlessItIsOptional() throws Exception
    {
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> wrapped(NothingToWrap.class));
        assertTrue(failure.getMessage().contains("wrapGone"), failure.getMessage());
        wrapped(OptionalWrap.class);
    }

    private static ClassNode wrapped(Class<?> type) throws IOException
    {
        ClassNode target = read(type);
        WrapMethodFallback.apply(target, read(type));
        return target;
    }

    private static ClassNode read(Class<?> type) throws IOException
    {
        ClassNode node = new ClassNode();
        try (InputStream input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class"))
        {
            new ClassReader(input).accept(node, 0);
        }
        return node;
    }

    private static Class<?> load(ClassNode node)
    {
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        byte[] bytes = writer.toByteArray();
        return new ClassLoader(WrapMethodFallbackTest.class.getClassLoader())
        {
            private Class<?> define()
            {
                return defineClass(node.name.replace('/', '.'), bytes, 0, bytes.length);
            }
        }.define();
    }
}
