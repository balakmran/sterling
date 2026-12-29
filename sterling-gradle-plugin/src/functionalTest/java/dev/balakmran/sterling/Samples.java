package dev.balakmran.sterling;

/** Build scripts and sources that several functional tests share. */
final class Samples {
  /** The start of a build script with Java and Sterling, for a test to add its settings to. */
  static final String BUILD =
      """
      plugins {
          java
          id("dev.balakmran.sterling")
      }

      repositories { mavenCentral() }

      """;

  /** {@link #BUILD} with JUnit for the tests. */
  static final String JUNIT_BUILD =
      BUILD
          + """
          testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }

          """;

  /** Dereferences a value that is always null, on line 6: SpotBugs reports NP_ALWAYS_NULL. */
  static final String BAD =
      """
      package app;

      public class Bad {
        public int length() {
          String text = null;
          return text.length();
        }
      }
      """;

  /** Has a method deprecated for removal: a call to it is javac's own [removal] warning. */
  static final String OLD =
      """
      package app;

      public class Old {
        @Deprecated(forRemoval = true)
        public static void gone() {}
      }
      """;

  /** Has a {@code toString()} without {@code @Override}: MissingOverride, a warning-level check. */
  static final String MISSING_OVERRIDE =
      """
      package app;

      public class App {
        public String toString() {
          return "app";
        }
      }
      """;

  /** A {@code package-info.java} that marks {@code app} for NullAway. */
  static final String NULL_MARKED =
      """
      @NullMarked
      package app;

      import org.jspecify.annotations.NullMarked;
      """;

  /** A class with a branch, for coverage. */
  static final String CALC =
      """
      package app;

      public class Calc {
        public int abs(int x) {
          if (x < 0) {
            return -x;
          }
          return x;
        }
      }
      """;

  /** Covers all of {@link #CALC}. */
  static final String CALC_TEST =
      """
      package app;

      import static org.junit.jupiter.api.Assertions.assertEquals;

      import org.junit.jupiter.api.Test;

      class CalcTest {
        @Test
        void abs() {
          assertEquals(1, new Calc().abs(-1));
          assertEquals(1, new Calc().abs(1));
        }
      }
      """;

  /** Covers half of the instructions and branches of {@link #CALC}. */
  static final String HALF_COVERED_TEST =
      """
      package app;

      import static org.junit.jupiter.api.Assertions.assertEquals;

      import org.junit.jupiter.api.Test;

      class CalcTest {
        @Test
        void abs() {
          assertEquals(5, new Calc().abs(5));
        }
      }
      """;

  /** Formatted, and clean by every tool's standard. */
  static final String TWICE =
      """
      package app;

      public class Calc {
        public int twice(int x) {
          return 2 * x;
        }
      }
      """;

  /** Covers all of {@link #TWICE}. */
  static final String TWICE_TEST =
      """
      package app;

      import static org.junit.jupiter.api.Assertions.assertEquals;

      import org.junit.jupiter.api.Test;

      class CalcTest {
        @Test
        void twice() {
          assertEquals(4, new Calc().twice(2));
        }
      }
      """;

  private Samples() {}
}
