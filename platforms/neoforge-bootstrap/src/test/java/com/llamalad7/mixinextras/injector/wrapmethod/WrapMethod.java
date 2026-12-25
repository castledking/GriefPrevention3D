package com.llamalad7.mixinextras.injector.wrapmethod;

/** Stands in for MixinExtras' annotation of this name. */
public @interface WrapMethod
{
    String[] method();

    int require() default -1;
}
