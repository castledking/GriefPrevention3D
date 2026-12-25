package com.griefprevention.fabric.legacy.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * This class replaces a 1.21.11 class wherever the shared code names it, on releases without that class.
 * It must declare whatever members the shared code uses, under their 1.21.11 names.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface TakesPlaceOf
{
    /** The 1.21.11 binary name. */
    String value();
}
