/**
 * The javac plugin that keeps Error Prone loaded between compilations.
 *
 * <p>Packed as a jar of its own inside Sterling's, since it runs in Gradle's compiler process and
 * not in the build. It uses nothing but the JDK.
 */
@NullMarked
package dev.balakmran.sterling.javac;

import org.jspecify.annotations.NullMarked;
