package dev.balakmran.sterling.evals.workspace;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.evals.TestRepos;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourceJarsTest {
  private static final String JAR = "com/example/lib/1.0.0/lib-1.0.0.jar";

  @TempDir Path temp;

  @Test
  void buildsTheSameJarFromSourcesEachTimeAndLeavesTheRepositoryAlone() throws Exception {
    TestRepos.write(
        temp.resolve(JAR + ".src/com/example/Lib.java"),
        "package com.example;\n\npublic final class Lib {}\n");

    Map<String, byte[]> jars = SourceJars.build(temp);

    assertThat(jars).containsOnlyKeys(JAR);
    assertThat(entries(requireNonNull(jars.get(JAR)))).containsExactly("com/example/Lib.class");
    assertThat(SourceJars.build(temp).get(JAR)).isEqualTo(jars.get(JAR));
    assertThat(temp.resolve(JAR)).doesNotExist();
  }

  @Test
  void servesABuiltJarOnGetAndHead() throws Exception {
    TestRepos.write(
        temp.resolve(JAR + ".src/com/example/Lib.java"),
        "package com.example;\n\npublic final class Lib {}\n");
    byte[] jar = requireNonNull(SourceJars.build(temp).get(JAR));

    try (MockMavenServer server = MockMavenServer.start(temp, MockMavenServer.Config.EMPTY);
        HttpClient client = HttpClient.newHttpClient()) {
      URI uri = server.uri().resolve(JAR);
      HttpResponse<byte[]> get =
          client.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofByteArray());
      assertThat(get.statusCode()).isEqualTo(200);
      assertThat(get.body()).isEqualTo(jar);
      assertThat(get.headers().firstValue("Content-Type")).contains("application/java-archive");

      HttpResponse<byte[]> head =
          client.send(
              HttpRequest.newBuilder(uri).HEAD().build(), HttpResponse.BodyHandlers.ofByteArray());
      assertThat(head.statusCode()).isEqualTo(200);
      assertThat(head.headers().firstValue("Content-Length")).contains("" + jar.length);
    }
  }

  @Test
  void aSourceThatDoesNotCompileIsNamed() throws Exception {
    TestRepos.write(temp.resolve(JAR + ".src/Broken.java"), "class Broken {");

    assertThatThrownBy(() -> SourceJars.build(temp))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("lib-1.0.0.jar.src")
        .hasMessageContaining("Broken.java");
  }

  @Test
  void aSourceDirectoryWithoutJavaFilesIsAnError() throws Exception {
    Files.createDirectories(temp.resolve(JAR + ".src"));

    assertThatThrownBy(() -> SourceJars.build(temp))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("has no .java files");
  }

  @Test
  void aMissingRepositoryHasNoJars() throws Exception {
    assertThat(SourceJars.build(temp.resolve("missing"))).isEmpty();
  }

  /** OpenSSF Scorecard fails its Binary-Artifacts check on committed jars. */
  @Test
  void everyFixtureArtifactIsBuiltFromSource() throws Exception {
    Path fixtures = TestRepos.real().fixtures();
    List<Path> files;
    try (Stream<Path> walk = Files.walk(fixtures)) {
      files = walk.filter(Files::isRegularFile).toList();
    }
    String repositoryDirectory = "/.eval/" + MockMavenServer.REPO_DIR + "/";
    List<String> poms = new ArrayList<>();
    for (Path file : files) {
      String path = fixtures.relativize(file).toString().replace('\\', '/');
      if (path.contains(repositoryDirectory)) {
        assertThat(path).doesNotEndWith(".jar");
        if (path.endsWith(".pom")) {
          poms.add(path);
        }
      }
    }
    assertThat(poms).isNotEmpty();
    for (String pom : poms) {
      int split = pom.indexOf(repositoryDirectory) + repositoryDirectory.length();
      String jar = pom.substring(split).replaceFirst("\\.pom$", ".jar");
      assertThat(SourceJars.build(fixtures.resolve(pom.substring(0, split)))).containsKey(jar);
    }
  }

  private static List<String> entries(byte[] jar) throws IOException {
    List<String> names = new ArrayList<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
      for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
        names.add(entry.getName());
      }
    }
    return names;
  }
}
