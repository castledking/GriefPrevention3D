package com.llamalad7.mixinextras.injector.wrapoperation;

/** Stands in for MixinExtras' interface of this name. */
@FunctionalInterface
public interface Operation<R>
{
    R call(Object... args);
}
