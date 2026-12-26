package com.griefprevention.thermos;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Link once with the original caller's access rights. Thermos cannot remap static interface calls. */
public final class InterfaceCalls
{
    private InterfaceCalls() {}

    public static CallSite link(MethodHandles.Lookup caller, String name, MethodType type, Class<?> owner)
            throws ReflectiveOperationException
    {
        return new ConstantCallSite(caller.findStatic(owner, name, type));
    }
}
