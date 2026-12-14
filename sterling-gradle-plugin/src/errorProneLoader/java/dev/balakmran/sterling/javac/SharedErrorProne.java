package dev.balakmran.sterling.javac;

import com.sun.source.util.JavacTask;
import com.sun.source.util.Plugin;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs Error Prone from classes that stay loaded between compilations.
 *
 * <p>Gradle keeps its compiler process alive, but gives every compilation a new class loader for
 * the annotation processor path. Error Prone and NullAway are then loaded, and compiled to machine
 * code, from nothing each time. This plugin comes before Error Prone on that path and answers to
 * the same name, so javac starts it instead. It loads Error Prone from a class loader kept for the
 * life of the process, and makes javac use that loader to find checks such as NullAway.
 *
 * <p>The loader is shared only when every jar on the path is one Gradle downloaded, since those
 * never change in place, and only in a compiler process of its own. The loaders are kept in the
 * system properties, where a value that isn't a string makes {@link java.util.Properties#store}
 * fail, so they stay out of the Gradle daemon's. In any other case, or when javac's internals don't
 * allow it, Error Prone runs exactly as it does without this plugin.
 */
public final class SharedErrorProne implements Plugin {
  private static final String ERROR_PRONE = "com.google.errorprone.ErrorProneJavacPlugin";

  private static final String ENVIRONMENT =
      "com.sun.tools.javac.processing.JavacProcessingEnvironment";

  /** Set to {@code true} on the command line Sterling gives a compiler process, and only there. */
  private static final String SHARE = "dev.balakmran.sterling.errorprone.share";

  /** The system property that holds the loaders: this class itself is loaded once a compilation. */
  private static final String LOADERS = "dev.balakmran.sterling.errorprone.loaders";

  /** Gradle's store of downloaded files, whose paths contain each file's checksum. */
  private static final String DOWNLOADED = "/modules-2/files-2.1/";

  /** Enough for the few processor paths a build has, without keeping old ones for good. */
  private static final int MAX_LOADERS = 4;

  /** Public for {@link java.util.ServiceLoader}. */
  public SharedErrorProne() {}

  @Override
  public String getName() {
    return "ErrorProne";
  }

  @Override
  public void init(JavacTask task, String... args) {
    errorProne(task).init(task, args);
  }

  private static Plugin errorProne(JavacTask task) {
    ClassLoader own = SharedErrorProne.class.getClassLoader();
    try {
      if (Boolean.getBoolean(SHARE) && own instanceof URLClassLoader path) {
        List<URL> jars = withoutThisJar(path.getURLs());
        if (!jars.isEmpty() && jars.stream().allMatch(SharedErrorProne::isDownloaded)) {
          // First, so that nothing is kept in a process whose javac doesn't allow it.
          Field processorLoader = processorLoader();
          ClassLoader shared = shared(jars, path.getParent());
          Plugin errorProne = load(shared);
          findChecksIn(task, processorLoader, shared);
          return errorProne;
        }
      }
    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      // Not an error: the compilation below only takes longer.
    }
    try {
      return load(own);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Error Prone isn't on the annotation processor path.", e);
    }
  }

  private static List<URL> withoutThisJar(URL[] path) {
    String self =
        SharedErrorProne.class.getProtectionDomain().getCodeSource().getLocation().toString();
    return Arrays.stream(path).filter(url -> !url.toString().equals(self)).toList();
  }

  private static boolean isDownloaded(URL jar) {
    return jar.getProtocol().equals("file") && jar.getPath().contains(DOWNLOADED);
  }

  /**
   * The loader for a processor path, created the first time the path is used.
   *
   * <p>The map holds only the JDK's own types, so that it doesn't keep this class's loader alive.
   * The path used longest ago is dropped without closing its loader, which a compilation in another
   * thread may still be using; the garbage collector closes its files.
   */
  @SuppressWarnings("unchecked") // Only this class writes the property.
  private static ClassLoader shared(List<URL> jars, ClassLoader parent) {
    List<String> key = jars.stream().map(URL::toString).toList();
    Map<List<String>, ClassLoader> loaders =
        (Map<List<String>, ClassLoader>)
            System.getProperties()
                .computeIfAbsent(LOADERS, property -> new LinkedHashMap<>(8, 0.75f, true));
    synchronized (loaders) {
      ClassLoader loader = loaders.get(key);
      if (loader == null) {
        loader = new URLClassLoader(jars.toArray(URL[]::new), parent);
        loaders.put(key, loader);
        if (loaders.size() > MAX_LOADERS) {
          loaders.remove(loaders.keySet().iterator().next());
        }
      }
      return loader;
    }
  }

  private static Plugin load(ClassLoader loader) throws ReflectiveOperationException {
    return Class.forName(ERROR_PRONE, true, loader)
        .asSubclass(Plugin.class)
        .getConstructor()
        .newInstance();
  }

  /** The field that holds javac's processor class loader, when this process opens it. */
  private static Field processorLoader() throws ReflectiveOperationException {
    Field field = Class.forName(ENVIRONMENT).getDeclaredField("processorClassLoader");
    field.setAccessible(true);
    return field;
  }

  /**
   * Makes javac hand out {@code loader} as its processor class loader, which Error Prone asks for
   * when it looks for checks. NullAway must come from the same loader as Error Prone.
   *
   * <p>By reflection, since these are javac's internals. Gradle loads annotation processors with a
   * loader of its own, so they aren't affected.
   */
  private static void findChecksIn(JavacTask task, Field processorLoader, ClassLoader loader)
      throws ReflectiveOperationException {
    Object context =
        Class.forName("com.sun.tools.javac.api.BasicJavacTask")
            .getMethod("getContext")
            .invoke(task);
    Object environment =
        Class.forName(ENVIRONMENT)
            .getMethod("instance", Class.forName("com.sun.tools.javac.util.Context"))
            .invoke(null, context);
    processorLoader.set(environment, loader);
  }
}
