package dev.balakmran.sterling;

import static dev.balakmran.sterling.Fixture.outcome;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Lombok: its code compiles cleanly under Error Prone and NullAway, and stays out of coverage
 * because Lombok marks it {@code @lombok.Generated}.
 */
class LombokTest {
  private static final String LOMBOK = "1.18.48";

  @TempDir Path dir;

  private Fixture lombokProject() {
    return new Fixture(dir)
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("dev.balakmran.sterling")
            }

            repositories { mavenCentral() }

            dependencies {
                compileOnly("org.projectlombok:lombok:%s")
                annotationProcessor("org.projectlombok:lombok:%s")
            }

            testing { suites { named<JvmTestSuite>("test") { useJUnitJupiter() } } }
            """
                .formatted(LOMBOK, LOMBOK))
        .file(
            "src/main/java/app/package-info.java",
            """
            @NullMarked
            package app;

            import org.jspecify.annotations.NullMarked;
            """)
        .file(
            "src/main/java/app/Order.java",
            """
            package app;

            import lombok.Builder;
            import lombok.Value;
            import org.jspecify.annotations.Nullable;

            @Value
            @Builder
            public class Order {
              String id;
              int quantity;
              @Builder.Default @Nullable String note = null;

              public String describe() {
                return id + " x" + quantity;
              }
            }
            """)
        .file(
            "src/main/java/app/Customer.java",
            """
            package app;

            import lombok.Data;
            import org.jspecify.annotations.Nullable;

            @Data
            public class Customer {
              private String name = "";
              private @Nullable String email;
            }
            """)
        .file(
            "src/test/java/app/OrderTest.java",
            """
            package app;

            import static org.junit.jupiter.api.Assertions.assertEquals;

            import org.junit.jupiter.api.Test;

            class OrderTest {
              @Test
              void describesTheOrder() {
                Order order = Order.builder().id("a").quantity(2).build();
                Customer customer = new Customer();
                customer.setName("b");

                assertEquals("a x2", order.describe());
                assertEquals("b", customer.getName());
              }
            }
            """);
  }

  @Test
  void lombokCodePassesTheGateAndStaysOutOfCoverage() {
    BuildResult result = lombokProject().build("stlCheck");

    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":spotbugsMain")).isEqualTo(TaskOutcome.SUCCESS);
    assertThat(outcome(result, ":jacocoTestCoverageVerification")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void withoutTheGeneratedAnnotationLombokCodeCountsAgainstCoverage() {
    BuildResult result =
        lombokProject()
            .file("lombok.config", "lombok.addLombokGeneratedAnnotation = false\n")
            .buildAndFail("stlCov");

    assertThat(outcome(result, ":jacocoTestCoverageVerification")).isEqualTo(TaskOutcome.FAILED);
  }

  // A builder class written by hand, for its Javadoc, which Lombok fills in; named in full, as
  // the nested Builder would shadow an import.
  private static final String HAND_WRITTEN_BUILDER =
      """
      package app;

      import java.util.List;
      import lombok.Singular;
      %s
      public class Shipment {
        private final String id;
        private final List<String> items;

        @lombok.Builder(builderClassName = "Builder")
        Shipment(String id, @Singular List<String> items) {
          this.id = id;
          this.items = items;
        }

        public String id() {
          return id;
        }

        public List<String> items() {
          return items;
        }

        /** Builds a shipment. */
        %spublic static class Builder {}
      }
      """;

  @Test
  void aHandWrittenBuilderClassFailsNullAwayUntilItIsNullUnmarked() {
    Fixture fixture =
        lombokProject()
            .file("src/main/java/app/Shipment.java", HAND_WRITTEN_BUILDER.formatted("", ""));

    BuildResult failed = fixture.buildAndFail("stlLint");

    assertThat(outcome(failed, ":compileJava")).isEqualTo(TaskOutcome.FAILED);
    assertThat(failed.getOutput()).contains("initializer method does not guarantee @NonNull field");

    fixture.file(
        "src/main/java/app/Shipment.java",
        HAND_WRITTEN_BUILDER.formatted(
            "import org.jspecify.annotations.NullUnmarked;\n", "@NullUnmarked\n  "));
    BuildResult passed = fixture.build("stlLint");

    assertThat(outcome(passed, ":compileJava")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void aNonNullParameterCompiles() {
    BuildResult result = nonNullParameter().build("stlLint");

    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.SUCCESS);
  }

  @Test
  void aProjectCanTurnTheCrashingCheckBackOn() {
    Fixture fixture = nonNullParameter();
    fixture.file(
        "build.gradle.kts",
        "import net.ltgt.gradle.errorprone.errorprone\n\n"
            + fixture.read("build.gradle.kts")
            + """

            tasks.withType<JavaCompile>().configureEach {
                options.errorprone.warn("StringConcatToTextBlock")
            }
            """);

    BuildResult result = fixture.buildAndFail("stlLint");

    assertThat(outcome(result, ":compileJava")).isEqualTo(TaskOutcome.FAILED);
    assertThat(result.getOutput()).contains("BugPattern: StringConcatToTextBlock");
  }

  /** A null check Lombok generates, which crashes Error Prone's StringConcatToTextBlock. */
  private Fixture nonNullParameter() {
    return lombokProject()
        .file(
            "src/main/java/app/Container.java",
            """
            package app;

            import lombok.NonNull;

            public class Container extends Thread {
              public Container(@NonNull String dockerImageName) {
                super(dockerImageName);
              }
            }
            """);
  }
}
