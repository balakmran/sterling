package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.gradle.api.Project;
import org.gradle.api.tasks.compile.CompileOptions;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

/** Taking a compilation's own -Werror out for one run, putting it back, and seeing it at all. */
class OwnWerrorTest {
  private final Project project = ProjectBuilder.builder().build();
  private final CompileOptions options =
      project.getTasks().register("compile", JavaCompile.class).get().getOptions();

  @Test
  void aWerrorInCompilerArgsIsTakenOutAndPutBack() {
    options.setCompilerArgs(new ArrayList<>(List.of("-parameters", "-Werror")));

    assertThat(OwnWerror.remove(options)).isTrue();
    assertThat(options.getAllCompilerArgs()).containsExactly("-parameters");
    assertThat(OwnWerror.given(options)).isTrue();

    OwnWerror.restore(options);
    assertThat(options.getAllCompilerArgs()).containsExactly("-parameters", "-Werror");
    assertThat(options.getCompilerArgumentProviders()).isEmpty();
  }

  @Test
  void compilerArgsGivenImmutableStayMutableWhileWerrorIsOut() {
    options.setCompilerArgs(List.of("-parameters", "-Werror"));

    OwnWerror.remove(options);
    // As a doFirst action that runs after Sterling's would.
    options.getCompilerArgs().add("-g");

    assertThat(options.getCompilerArgs()).containsExactly("-parameters", "-g");
  }

  @Test
  void aProvidersWerrorIsLeftOutAndItsOtherArgumentsKept() {
    CommandLineArgumentProvider lint = () -> List.of("-Xlint:all", "-Werror");
    options.getCompilerArgumentProviders().add(lint);

    assertThat(OwnWerror.given(options)).isTrue();
    assertThat(OwnWerror.remove(options)).isTrue();
    assertThat(options.getAllCompilerArgs()).containsExactly("-Xlint:all");
    assertThat(OwnWerror.given(options)).isTrue();

    OwnWerror.restore(options);
    assertThat(options.getCompilerArgumentProviders()).containsExactly(lint);
    assertThat(options.getCompilerArgs()).isEmpty();
  }

  @Test
  void withoutWerrorNothingChanges() {
    options.setCompilerArgs(new ArrayList<>(List.of("-parameters")));
    CommandLineArgumentProvider lint = () -> List.of("-Xlint:all");
    options.getCompilerArgumentProviders().add(lint);

    assertThat(OwnWerror.remove(options)).isFalse();
    OwnWerror.restore(options);

    assertThat(options.getCompilerArgs()).containsExactly("-parameters");
    assertThat(options.getCompilerArgumentProviders()).containsExactly(lint);
    assertThat(OwnWerror.given(options)).isFalse();
  }

  @Test
  void aProviderThatCantAnswerYetCountsAsNoWerror() {
    options
        .getCompilerArgumentProviders()
        .add(() -> {
          throw new IllegalStateException("reads a file another task writes");
        });

    assertThat(OwnWerror.given(options)).isFalse();
  }

  @Test
  void sterlingsOwnProvidersAreSkipped() {
    // An uncaptured compilation's provider adds -Werror for warningsAsErrors, not the project.
    options
        .getCompilerArgumentProviders()
        .add(
            new WarningsAsErrors(
                project.getProviders().provider(() -> true),
                project.getProviders().provider(() -> false),
                false));

    assertThat(OwnWerror.given(options)).isFalse();
    assertThat(OwnWerror.remove(options)).isFalse();
    assertThat(options.getAllCompilerArgs()).containsExactly("-Werror");
  }
}
