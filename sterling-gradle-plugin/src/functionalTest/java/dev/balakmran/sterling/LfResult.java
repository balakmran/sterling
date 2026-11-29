package dev.balakmran.sterling;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import org.gradle.testkit.runner.BuildResult;

/**
 * Wraps a build result so its output has {@code \n} line endings and tests read the same on
 * Windows.
 */
final class LfResult {
  private LfResult() {}

  /**
   * Wraps a result, rewriting only {@code getOutput()}. A proxy, because {@code BuildResult} gains
   * methods between Gradle versions.
   */
  static BuildResult of(BuildResult delegate) {
    return (BuildResult)
        Proxy.newProxyInstance(
            BuildResult.class.getClassLoader(),
            new Class<?>[] {BuildResult.class},
            (proxy, method, args) -> {
              try {
                Object value = method.invoke(delegate, args);
                return method.getName().equals("getOutput")
                    ? ((String) value).replace("\r\n", "\n")
                    : value;
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
  }
}
