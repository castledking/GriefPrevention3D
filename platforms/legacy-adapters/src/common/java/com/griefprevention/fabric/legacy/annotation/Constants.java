package com.griefprevention.fabric.legacy.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The shim finds registry constants by id, for the static fields of its class that have its return
 * type. It is called once per field with the field's name in lower case, and returns null where the
 * release has no such thing, which matches nothing.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface Constants
{
    /** The fields this covers; every field of the type if empty. */
    String[] value() default {};
}
