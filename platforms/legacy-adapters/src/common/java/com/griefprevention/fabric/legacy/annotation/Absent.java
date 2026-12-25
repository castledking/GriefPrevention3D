package com.griefprevention.fabric.legacy.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Classes releases before this package's do not have. The shared code may still name them: values of the
 * type are held as another type ({@code "a.b.Missing as a.b.Existing"}, or Object), {@code instanceof} is
 * false, and members are only ever linked on releases that have the class. The mod's own classes can be
 * listed too, when they are built on something absent.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface Absent
{
    String[] value();
}
