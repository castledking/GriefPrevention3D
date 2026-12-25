package com.griefprevention.fabric.legacy.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Classes that were interfaces before this package's release, which changes how they are called. */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface WasInterface
{
    String[] value();
}
