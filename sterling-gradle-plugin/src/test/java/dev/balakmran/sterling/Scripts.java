package dev.balakmran.sterling;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;

/**
 * The agent plugin's Java scripts, compiled as Java 17 for tests that call their methods.
 *
 * <p>A script has no package, so a test in one reaches it through reflection. Each script is
 * compiled once per test run, on its own class loader.
 */
final class Scripts {
  private static final Path SKILLS =
      Path.of(System.getProperty("sterling.agentPlugins"), "sterling", "skills");
  private static final Map<Path, ClassLoader> LOADERS = new ConcurrentHashMap<>();

  private Scripts() {}

  /**
   * A class of one of a skill's scripts.
   *
   * @param skill the skill's directory name, such as {@code fix-cves}
   * @param script the script's file name, such as {@code Scan.java}
   * @param name the class's binary name, such as {@code Scan$Versions}
   * @return the class
   */
  static Class<?> load(String skill, String script, String name) {
    Path source = SKILLS.resolve(skill).resolve("scripts").resolve(script);
    try {
      return Class.forName(name, true, LOADERS.computeIfAbsent(source, Scripts::compile));
    } catch (ClassNotFoundException e) {
      throw new AssertionError(source + " has no class " + name, e);
    }
  }

  private static ClassLoader compile(Path source) {
    try {
      Path classes = Files.createTempDirectory("sterling-script");
      JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
      int code =
          javac.run(
              null,
              null,
              null,
              "--release",
              "17",
              "-proc:none",
              "-d",
              classes.toString(),
              source.toString());
      if (code != 0) {
        throw new AssertionError("Couldn't compile " + source);
      }
      // The platform loader, as the source launcher and the scan's init script give them.
      return new URLClassLoader(
          new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Calls a method of a script's class, which may be package-private.
   *
   * @param type the class
   * @param name the method's name; the one with as many parameters as there are arguments
   * @param target the instance, or null for a static method
   * @param args the arguments
   * @return what the method returns, which must not be null
   */
  static Object call(Class<?> type, String name, @Nullable Object target, Object... args) {
    Method method =
        Arrays.stream(type.getDeclaredMethods())
            .filter(m -> m.getName().equals(name) && !m.isBridge())
            .filter(m -> m.getParameterCount() == args.length)
            .reduce((a, b) -> {
              throw new AssertionError(type.getName() + " has two " + name + " methods");
            })
            .orElseThrow(() -> new AssertionError(type.getName() + " has no " + name + " method"));
    method.setAccessible(true);
    try {
      Object result = method.invoke(target, args);
      if (result == null) {
        throw new AssertionError(type.getName() + "." + name + " returned null");
      }
      return result;
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof RuntimeException runtime) {
        throw runtime;
      }
      throw new AssertionError(e.getCause());
    } catch (IllegalAccessException e) {
      throw new LinkageError(e.getMessage(), e);
    }
  }
}
