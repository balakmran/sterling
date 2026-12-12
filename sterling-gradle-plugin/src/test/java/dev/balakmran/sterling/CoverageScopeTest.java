package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoverageScopeTest {
  @TempDir Path dir;

  private File classes(String... names) throws IOException {
    Path classes = dir.resolve("classes");
    for (String name : names) {
      Path file = classes.resolve(name);
      Files.createDirectories(file.getParent());
      Files.writeString(file, "");
    }
    return classes.toFile();
  }

  private File jar(String path, String... entries) throws IOException {
    Path jar = dir.resolve(path);
    Files.createDirectories(jar.getParent());
    try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
      for (String entry : entries) {
        zip.putNextEntry(new ZipEntry(entry));
        zip.closeEntry();
      }
    }
    return jar.toFile();
  }

  private List<String> patterns(File... classpath) throws IOException {
    return CoverageScope.patterns(List.of(classpath), dir.resolve("home/caches"));
  }

  @Test
  void aPackageCoversItsSubpackages() throws IOException {
    File classes =
        classes("shop/App.class", "shop/api/Orders.class", "shopping/Cart.class", "docs/a.txt");

    assertThat(patterns(classes)).containsExactly("shop.*", "shopping.*");
  }

  @Test
  void otherModulesJarsCountAndDownloadedOnesDont() throws IOException {
    File module = jar("core/build/libs/core.jar", "core/Money.class", "core/money.properties");
    File cached = jar("home/caches/modules-2/files-2.1/org.lib/lib/1/a/lib.jar", "org/lib/A.class");
    File transformed = jar("home/caches/9.9.4/transforms/a/lib.jar", "org/other/B.class");
    File shared = jar("ro/modules-2/files-2.1/org.lib/lib/1/a/lib.jar", "org/shared/C.class");

    assertThat(patterns(module, cached, transformed, shared)).containsExactly("core.*");
  }

  @Test
  void aMultiReleaseJarsClassesKeepTheirPackage() throws IOException {
    File jar = jar("core.jar", "module-info.class", "META-INF/versions/21/core/Money.class");

    assertThat(patterns(jar)).containsExactly("core.*");
  }

  @Test
  void aClassWithoutAPackageInstrumentsEverything() throws IOException {
    assertThat(patterns(classes("Main.class", "shop/App.class"))).isEmpty();
  }

  @Test
  void aModuleDescriptorIsNotAClassWithoutAPackage() throws IOException {
    assertThat(patterns(classes("module-info.class", "shop/App.class"))).containsExactly("shop.*");
  }

  @Test
  void aMissingEntryIsSkipped() throws IOException {
    assertThat(patterns(dir.resolve("missing").toFile(), classes("shop/App.class")))
        .containsExactly("shop.*");
  }

  @Test
  void aBrokenJarIsAnError() throws IOException {
    Path jar = Files.writeString(dir.resolve("broken.jar"), "not a zip");

    assertThatThrownBy(() -> patterns(jar.toFile())).isInstanceOf(IOException.class);
  }

  @Test
  void manyPackagesShareTheirParentsPattern() throws IOException {
    String[] names =
        Stream.concat(
                IntStream.rangeClosed(0, CoverageScope.MAX_PATTERNS)
                    .mapToObj(i -> "com/shop/part" + i + "/Type.class"),
                Stream.of("tools/Tool.class"))
            .toArray(String[]::new);

    assertThat(patterns(classes(names))).containsExactly("com.shop.*", "tools.*");
  }

  @Test
  void tooManyTopLevelPackagesInstrumentEverything() throws IOException {
    String[] names =
        IntStream.rangeClosed(0, CoverageScope.MAX_PATTERNS)
            .mapToObj(i -> "part" + i + "/Type.class")
            .toArray(String[]::new);

    assertThat(patterns(classes(names))).isEmpty();
  }
}
