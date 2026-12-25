package com.griefprevention.neoforge.bootstrap;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Does what MixinExtras' {@code @WrapMethod} does, for the NeoForge releases that bring a MixinExtras
 * older than 0.4.0, which first had it: 1.20.2, 1.20.3, 1.20.5 and 1.21.
 *
 * <p>Such a Mixin merges the handler into the target class like any other method and leaves it there
 * unused. Once every mixin has been applied, the target method is moved aside and one that calls the
 * handler takes its place, handing it the moved method as its {@code Operation}.
 */
final class WrapMethodFallback
{
    static final String WRAP_METHOD = "com/llamalad7/mixinextras/injector/wrapmethod/WrapMethod";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String CALL_DESC = "([Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String SUFFIX = "$griefPrevention$wrapped";

    private WrapMethodFallback()
    {
    }

    /**
     * @param target the class the mixin was applied to
     * @param mixin the mixin itself, whose handlers say what they wrap
     */
    static void apply(ClassNode target, ClassNode mixin)
    {
        for (MethodNode handler : mixin.methods)
        {
            AnnotationNode wrap = annotation(handler);
            if (wrap == null)
            {
                continue;
            }
            // The handler takes what the target takes, then the operation.
            String wanted = handler.desc.replace("L" + OPERATION + ";)", ")");
            boolean optional = Integer.valueOf(0).equals(value(wrap, "require"));
            int wrapped = 0;
            for (String selector : selectors(wrap))
            {
                int parenthesis = selector.indexOf('(');
                String name = parenthesis < 0 ? selector : selector.substring(0, parenthesis);
                MethodNode method = find(target, name, wanted);
                if (method != null && (parenthesis < 0 || selector.substring(parenthesis).equals(wanted)))
                {
                    wrap(target, method, handler);
                    wrapped++;
                }
            }
            if (wrapped == 0 && !optional)
            {
                throw new IllegalStateException(mixin.name + "." + handler.name + " finds nothing to wrap in " + target.name + ".");
            }
        }
    }

    private static void wrap(ClassNode target, MethodNode method, MethodNode handler)
    {
        boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
        int own = isStatic ? Opcodes.ACC_STATIC : 0;
        String self = isStatic ? "" : "L" + target.name + ";";
        boolean itf = (target.access & Opcodes.ACC_INTERFACE) != 0;
        int invoke = isStatic ? Opcodes.INVOKESTATIC : Opcodes.INVOKESPECIAL;
        Type[] arguments = Type.getArgumentTypes(method.desc);
        Type result = Type.getReturnType(method.desc);

        MethodNode replacement = new MethodNode(method.access, method.name, method.desc, method.signature,
                method.exceptions.toArray(new String[0]));
        method.name = method.name + SUFFIX;
        method.access = Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC | own;

        MethodNode operation = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC | own,
                method.name + "$call", CALL_DESC, null, null);
        int array = isStatic ? 0 : 1;
        if (!isStatic)
        {
            operation.visitVarInsn(Opcodes.ALOAD, 0);
        }
        int stack = array;
        for (int i = 0; i < arguments.length; i++)
        {
            operation.visitVarInsn(Opcodes.ALOAD, array);
            operation.visitIntInsn(Opcodes.BIPUSH, i);
            operation.visitInsn(Opcodes.AALOAD);
            unbox(operation, arguments[i]);
            stack += arguments[i].getSize();
        }
        operation.visitMethodInsn(invoke, target.name, method.name, method.desc, itf);
        box(operation, result);
        operation.visitInsn(Opcodes.ARETURN);
        operation.visitMaxs(stack + 2, array + 1);

        int slot = 0;
        if (!isStatic)
        {
            replacement.visitVarInsn(Opcodes.ALOAD, slot++);
        }
        for (Type argument : arguments)
        {
            replacement.visitVarInsn(argument.getOpcode(Opcodes.ILOAD), slot);
            slot += argument.getSize();
        }
        if (!isStatic)
        {
            replacement.visitVarInsn(Opcodes.ALOAD, 0);
        }
        Type call = Type.getMethodType(CALL_DESC);
        replacement.visitInvokeDynamicInsn("call", "(" + self + ")L" + OPERATION + ";",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                + "Ljava/lang/invoke/CallSite;", false),
                call, new Handle(isStatic ? Opcodes.H_INVOKESTATIC : Opcodes.H_INVOKESPECIAL,
                        target.name, operation.name, operation.desc, itf), call);
        replacement.visitMethodInsn(invoke, target.name, handler.name, handler.desc, itf);
        replacement.visitInsn(result.getOpcode(Opcodes.IRETURN));
        replacement.visitMaxs(Math.max(slot + 2, 2), slot);

        target.methods.add(operation);
        target.methods.add(replacement);
    }

    private static MethodNode find(ClassNode target, String name, String desc)
    {
        for (MethodNode method : target.methods)
        {
            if (method.name.equals(name) && method.desc.equals(desc))
            {
                return method;
            }
        }
        return null;
    }

    private static AnnotationNode annotation(MethodNode method)
    {
        List<AnnotationNode> annotations = new ArrayList<>();
        if (method.visibleAnnotations != null) annotations.addAll(method.visibleAnnotations);
        if (method.invisibleAnnotations != null) annotations.addAll(method.invisibleAnnotations);
        for (AnnotationNode annotation : annotations)
        {
            if (annotation.desc.equals("L" + WRAP_METHOD + ";"))
            {
                return annotation;
            }
        }
        return null;
    }

    private static Object value(AnnotationNode annotation, String name)
    {
        for (int i = 0; annotation.values != null && i < annotation.values.size(); i += 2)
        {
            if (name.equals(annotation.values.get(i)))
            {
                return annotation.values.get(i + 1);
            }
        }
        return null;
    }

    private static List<String> selectors(AnnotationNode annotation)
    {
        List<String> selectors = new ArrayList<>();
        Object method = value(annotation, "method");
        if (method instanceof List<?>)
        {
            ((List<?>) method).forEach(selector -> selectors.add((String) selector));
        }
        else if (method != null)
        {
            selectors.add((String) method);
        }
        return selectors;
    }

    private static void unbox(MethodNode code, Type type)
    {
        if (type.getSort() == Type.OBJECT || type.getSort() == Type.ARRAY)
        {
            code.visitTypeInsn(Opcodes.CHECKCAST, type.getInternalName());
            return;
        }
        String wrapper = wrapper(type);
        code.visitTypeInsn(Opcodes.CHECKCAST, wrapper);
        code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, wrapper, type.getClassName() + "Value", "()" + type.getDescriptor(), false);
    }

    private static void box(MethodNode code, Type type)
    {
        if (type.getSort() == Type.VOID)
        {
            code.visitInsn(Opcodes.ACONST_NULL);
        }
        else if (type.getSort() != Type.OBJECT && type.getSort() != Type.ARRAY)
        {
            String wrapper = wrapper(type);
            code.visitMethodInsn(Opcodes.INVOKESTATIC, wrapper, "valueOf",
                    "(" + type.getDescriptor() + ")L" + wrapper + ";", false);
        }
    }

    private static String wrapper(Type type)
    {
        switch (type.getSort())
        {
            case Type.BOOLEAN: return "java/lang/Boolean";
            case Type.CHAR: return "java/lang/Character";
            case Type.BYTE: return "java/lang/Byte";
            case Type.SHORT: return "java/lang/Short";
            case Type.INT: return "java/lang/Integer";
            case Type.FLOAT: return "java/lang/Float";
            case Type.LONG: return "java/lang/Long";
            default: return "java/lang/Double";
        }
    }
}
