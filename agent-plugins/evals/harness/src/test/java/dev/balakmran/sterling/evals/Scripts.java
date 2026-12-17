package dev.balakmran.sterling.evals;

import dev.balakmran.sterling.evals.workspace.Trees;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * The agent plugin's Java scripts, compiled as Java 17 for tests that load their classes. A script
 * has no package, so a test reaches its types through reflection. Each is compiled once per run.
 */
public final class Scripts {
  private static final Map<Path, ClassLoader> LOADERS = new ConcurrentHashMap<>();

  private Scripts() {}

  /**
   * A class of one of a skill's scripts.
   *
   * @param skill the skill's directory name, such as {@code fix-cves}
   * @param script the script's file name, such as {@code Scan.java}
   * @param name the class's binary name, such as {@code Scan$Database}
   * @return the class
   */
  public static Class<?> load(String skill, String script, String name) {
    Path source =
        TestRepos.real()
            .plugin()
            .resolve("skills")
            .resolve(skill)
            .resolve("scripts")
            .resolve(script);
    try {
      return Class.forName(name, true, LOADERS.computeIfAbsent(source, Scripts::compile));
    } catch (ClassNotFoundException e) {
      throw new AssertionError(source + " has no class " + name, e);
    }
  }

  private static ClassLoader compile(Path source) {
    try {
      Path classes = Files.createTempDirectory("sterling-script");
      // The loader outlives every test, so the classes go when the JVM does.
      Runtime.getRuntime().addShutdownHook(new Thread(() -> delete(classes)));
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
      // The platform loader, as the source launcher gives a script.
      return new URLClassLoader(
          new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void delete(Path directory) {
    try {
      Trees.delete(directory);
    } catch (IOException e) {
      // Left for the operating system's temp cleanup.
    }
  }
}
