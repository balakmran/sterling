package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GeneratedPathsTest {
  @TempDir Path dir;

  @Test
  void defaultMatchBuildGeneratedWithEitherSeparator() {
    assertThat("/home/ci/app/build/generated/sources/openapi/Api.java")
        .matches(GeneratedPaths.DEFAULT);
    assertThat("C:\\work\\app\\build\\generated\\aotSources\\App__BeanDefinitions.java")
        .matches(GeneratedPaths.DEFAULT);
    assertThat("/home/ci/app/module/build/generated/ap/Mapper_Impl.java")
        .matches(GeneratedPaths.DEFAULT);
  }

  @Test
  void defaultMatchEveryBuildGenerateDirectory() {
    for (String directory :
        List.of("generate-resources", "generated-src", "generated-main-avro-java")) {
      assertThat("/home/ci/app/build/" + directory + "/main/app/Api.java")
          .matches(GeneratedPaths.DEFAULT);
      assertThat("C:\\work\\app\\build\\" + directory + "\\main\\app\\Api.java")
          .matches(GeneratedPaths.DEFAULT);
    }
  }

  @Test
  void defaultLeaveOrdinarySourcesAlone() {
    assertThat("/home/ci/app/src/main/java/app/App.java").doesNotMatch(GeneratedPaths.DEFAULT);
    assertThat("/home/ci/app/src/main/java/app/generated/Config.java")
        .doesNotMatch(GeneratedPaths.DEFAULT);
    assertThat("/home/ci/rebuild/generated/App.java").doesNotMatch(GeneratedPaths.DEFAULT);
    assertThat("/home/ci/app/src/main/java/generate/App.java").doesNotMatch(GeneratedPaths.DEFAULT);
    assertThat("/home/ci/app/build/sources/generated/App.java")
        .doesNotMatch(GeneratedPaths.DEFAULT);
  }

  private static String under(Path directory, String path) {
    return directory.resolve(path).toString();
  }

  @Test
  void aBuildDirectoryNamedBuildKeepsTheDefault() {
    assertThat(GeneratedPaths.pattern(dir, dir.resolve("build"))).isEqualTo(GeneratedPaths.DEFAULT);
    assertThat(GeneratedPaths.pattern(dir, dir.resolve("out/core/build")))
        .isEqualTo(GeneratedPaths.DEFAULT);
  }

  @Test
  void aMovedBuildDirectoryIsMatchedAsWellAsTheDefault() {
    for (String moved : List.of("out", "core/target", "build/core")) {
      Path build = dir.resolve(moved);
      String pattern = GeneratedPaths.pattern(dir, build);

      assertThat(under(build, "generated/openapi/gen/Api.java")).matches(pattern);
      assertThat(under(build, "generate-resources/gen/Api.java")).matches(pattern);
      assertThat(under(dir, "other/build/generated/gen/Api.java")).matches(pattern);
      assertThat(under(build, "classes/generated/Api.java")).doesNotMatch(pattern);
      assertThat(under(dir, "src/main/java/app/generated/App.java")).doesNotMatch(pattern);
    }
  }

  @Test
  void aBuildDirectoryInTheRootProjectGivesTheSamePatternInEveryCheckout() {
    assertThat(GeneratedPaths.pattern(dir.resolve("a"), dir.resolve("a/build/core")))
        .isEqualTo(GeneratedPaths.pattern(dir.resolve("b"), dir.resolve("b/build/core")));
  }

  @Test
  void aBuildDirectoryOutsideTheRootProjectGivesTheSamePatternInEveryCheckout() {
    String pattern = GeneratedPaths.pattern(dir.resolve("a/project"), dir.resolve("a/out/core"));

    assertThat(under(dir, "a/out/core/generated/gen/Api.java")).matches(pattern);
    assertThat(under(dir, "a/out/other/generated/gen/Api.java")).doesNotMatch(pattern);
    assertThat(pattern)
        .isEqualTo(GeneratedPaths.pattern(dir.resolve("b/project"), dir.resolve("b/out/core")));
  }

  // Error Prone matches the path of a source's URI, which starts with a slash before the drive.
  @Test
  void aBuildDirectoryOutsideTheRootProjectIsMatchedInWindowsPaths() {
    String pattern = GeneratedPaths.pattern(dir.resolve("project"), dir.resolve("out/core"));

    assertThat("/C:/work/out/core/generated/gen/Api.java").matches(pattern);
    assertThat("C:\\work\\out\\core\\generated\\gen\\Api.java").matches(pattern);
  }

  @Test
  void aBuildDirectoryThatHoldsTheRootProjectIsMatchedByItsWholePath() {
    for (Path build : List.of(dir, dir.resolve("project"))) {
      String pattern = GeneratedPaths.pattern(dir.resolve("project"), build);

      assertThat(under(build, "generated/gen/Api.java")).matches(pattern);
      assertThat(under(dir, "project/src/main/java/app/generated/App.java")).doesNotMatch(pattern);
    }
  }

  @Test
  void aNameIsMatchedLiterallyAndPutsNoWhiteSpaceInThePattern() {
    Path build = dir.resolve("build-1.0 (new)");
    String pattern = GeneratedPaths.pattern(dir, build);

    assertThat(pattern).doesNotContainAnyWhitespaces();
    assertThat(under(build, "generated/gen/Api.java")).matches(pattern);
    assertThat(under(dir, "build-1x0 (new)/generated/gen/Api.java")).doesNotMatch(pattern);
  }
}
