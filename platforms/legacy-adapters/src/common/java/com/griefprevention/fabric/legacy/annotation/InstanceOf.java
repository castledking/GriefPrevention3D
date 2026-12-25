package com.griefprevention.fabric.legacy.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The shim answers {@code instanceof} for a class in {@link Absent}. */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface InstanceOf
{
}
