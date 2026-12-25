package com.griefprevention.fabric.legacy.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The shim stands in for reading a field: a static one if it takes no parameter. */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface Field
{
}
