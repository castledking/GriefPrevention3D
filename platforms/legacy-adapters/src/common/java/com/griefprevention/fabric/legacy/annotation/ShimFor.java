package com.griefprevention.fabric.legacy.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The static methods of this class stand in for members of one 1.21.11 class on releases that lack them.
 *
 * <p>The package says which releases: a class in {@code legacy.before1_17} serves every release before
 * 1.17. A method has the name of the member it stands in for and its parameters, after the object the
 * member is called on. Members of a superclass or interface are shimmed for the type declaring them.
 * {@link Static}, {@link Field}, {@link Constructor}, {@link Constants} and {@link InstanceOf} mark the
 * methods that stand in for something other than an instance method. Private methods are helpers.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface ShimFor
{
    /** The 1.21.11 binary name, or the name of one of the mod's own classes. */
    String value();
}
