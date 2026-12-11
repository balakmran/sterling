package dev.balakmran.sterling.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NullMarkedPackagesTest {
  @TempDir Path dir;

  private Path java(String relative, String content) throws IOException {
    Path file = dir.resolve(relative);
    Files.createDirectories(file.getParent());
    return Files.writeString(file, content);
  }

  private NullMarkedPackages count(String... sourceDirectories) {
    return NullMarkedPackages.of(
        java.util.Arrays.stream(sourceDirectories)
            .map(name -> dir.resolve(name).toFile())
            .toList());
  }

  @Test
  void countsPackagesAndThoseMarkedNullMarkedByEitherName() throws IOException {
    java("src/a/Root.java", "class Root {}\n");
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    java(
        "src/a/one/package-info.java",
        "@NullMarked\npackage one;\n\nimport org.jspecify.annotations.NullMarked;\n");
    java("src/a/two/B.java", "package two;\nclass B {}\n");
    java("src/a/two/package-info.java", "@org.jspecify.annotations.NullMarked\npackage two;\n");
    java("src/a/three/C.java", "package three;\nclass C {}\n");
    java("src/a/four/D.java", "package four;\nclass D {}\n");
    java("src/a/four/package-info.java", "package four;\n");
    java("src/a/empty/readme.txt", "no java here\n");

    assertThat(count("src/a"))
        .isEqualTo(new NullMarkedPackages(5, 2, 0, List.of("", "four", "three")));
  }

  @Test
  void aPackageInfoThatIsntUtf8IsStillRead() throws IOException {
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    // A Latin-1 licence header: \u00a9 and \u00fc are single bytes no UTF-8 decoder accepts.
    Files.write(
        dir.resolve("src/a/one/package-info.java"),
        "/* \u00a9 M\u00fcller GmbH */\n@NullMarked\npackage one;\n"
            .getBytes(StandardCharsets.ISO_8859_1));

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(1, 1, 0, List.of()));
  }

  @Test
  void aModuleInfoThatIsntUtf8IsStillRead() throws IOException {
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    Files.write(
        dir.resolve("src/a/module-info.java"),
        "/* \u00a9 M\u00fcller GmbH */\n@NullMarked\nmodule app {}\n"
            .getBytes(StandardCharsets.ISO_8859_1));

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(1, 1, 0, List.of()));
  }

  @Test
  void aUtf8PackageInfoWithABomAndNonAsciiTextReadsAsBefore() throws IOException {
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    Files.write(
        dir.resolve("src/a/one/package-info.java"),
        "\ufeff/* \u00a9 M\u00fcller, \u6771\u4eac */\n@NullMarked\npackage one;\n"
            .getBytes(StandardCharsets.UTF_8));

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(1, 1, 0, List.of()));
  }

  @Test
  void aNullMarkedInACommentOrAfterThePackageDeclarationDoesntCount() throws IOException {
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    java("src/a/one/package-info.java", "// @NullMarked\n/* @NullMarked */\npackage one;\n");
    java("src/a/two/B.java", "package two;\nclass B {}\n");
    java("src/a/two/package-info.java", "package two;\n// @NullMarked\n");

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(2, 0, 0, List.of("one", "two")));
  }

  @Test
  void aPackageSplitAcrossSourceDirectoriesCountsOnceAndIsMarkedByEitherPackageInfo()
      throws IOException {
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    java("src/b/one/B.java", "package one;\nclass B {}\n");
    java("src/b/one/package-info.java", "@NullMarked\npackage one;\n");

    assertThat(count("src/a", "src/b")).isEqualTo(new NullMarkedPackages(1, 1, 0, List.of()));
  }

  @Test
  void moduleInfoIsNotAPackage() throws IOException {
    java("src/a/module-info.java", "module app {\n  requires static org.jspecify;\n}\n");
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    java("src/a/one/package-info.java", "@NullMarked\npackage one;\n");

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(1, 1, 0, List.of()));
  }

  @Test
  void aNullMarkedModuleMarksEveryPackage() throws IOException {
    java(
        "src/a/module-info.java",
        "import org.jspecify.annotations.NullMarked;\n\n"
            + "@NullMarked\nopen module app {\n  requires static org.jspecify;\n}\n");
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    java("src/a/two/B.java", "package two;\nclass B {}\n");

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(2, 2, 0, List.of()));
  }

  @Test
  void aNullMarkedInsideTheModuleDeclarationDoesntCount() throws IOException {
    java("src/a/module-info.java", "module app {\n  // @NullMarked\n}\n");
    java("src/a/one/A.java", "package one;\nclass A {}\n");

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(1, 0, 0, List.of("one")));
  }

  @Test
  void aMissingSourceDirectoryCountsForNothing() {
    assertThat(NullMarkedPackages.of(List.of(new File(dir.toFile(), "nope"))))
        .isEqualTo(new NullMarkedPackages(0, 0, 0, List.of()));
  }

  @Test
  void aNullUnmarkedPackageInfoCountsAsNullUnmarkedByEitherName() throws IOException {
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    java("src/a/one/package-info.java", "@NullUnmarked\npackage one;\n");
    java("src/a/two/B.java", "package two;\nclass B {}\n");
    java("src/a/two/package-info.java", "@org.jspecify.annotations.NullUnmarked\npackage two;\n");
    java("src/a/three/C.java", "package three;\nclass C {}\n");
    java("src/a/four/D.java", "package four;\nclass D {}\n");
    java("src/a/four/package-info.java", "@NullMarked\npackage four;\n");

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(4, 1, 2, List.of("three")));
  }

  @Test
  void aNullUnmarkedInACommentDoesntCount() throws IOException {
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    java("src/a/one/package-info.java", "// @NullUnmarked\npackage one;\n");

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(1, 0, 0, List.of("one")));
  }

  @Test
  void aNullUnmarkedPackageInANullMarkedModuleIsNotNullMarked() throws IOException {
    java("src/a/module-info.java", "@NullMarked\nmodule app {}\n");
    java("src/a/one/A.java", "package one;\nclass A {}\n");
    java("src/a/two/B.java", "package two;\nclass B {}\n");
    java("src/a/two/package-info.java", "@NullUnmarked\npackage two;\n");
    java("src/a/three/C.java", "package three;\nclass C {}\n");

    assertThat(count("src/a")).isEqualTo(new NullMarkedPackages(3, 2, 1, List.of()));
  }

  @Test
  void packagesAreDottedNamesAndTheDefaultPackageIsEmpty() throws IOException {
    java("src/a/Root.java", "class Root {}\n");
    java("src/a/com/example/orders/Order.java", "package com.example.orders;\nclass Order {}\n");

    assertThat(count("src/a").unmarked()).containsExactly("", "com.example.orders");
  }

  @Test
  void unmarkedPackagesAreSortedAndSpanSourceDirectories() throws IOException {
    java("src/a/zeta/Z.java", "package zeta;\nclass Z {}\n");
    java("src/b/alpha/A.java", "package alpha;\nclass A {}\n");
    java("src/b/alpha/sub/S.java", "package alpha.sub;\nclass S {}\n");
    java("src/b/mid/M.java", "package mid;\nclass M {}\n");
    java("src/b/mid/package-info.java", "@NullMarked\npackage mid;\n");

    assertThat(count("src/a", "src/b").unmarked()).containsExactly("alpha", "alpha.sub", "zeta");
  }
}
