package dev.balakmran.sterling.evals.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.evals.TestRepos;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MockMavenServerTest {
  @TempDir Path temp;

  private static HttpClient client() {
    return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  }

  private static HttpResponse<byte[]> send(HttpClient client, URI uri, String method)
      throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(5))
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
  }

  @Test
  void servesRepositoryFilesOnGetAndHeadAndReturns404ForMissingOrDirectory() throws Exception {
    Path repo = temp.resolve("repo");
    byte[] jarBytes = new byte[] {0x50, 0x4b, 0x03, 0x04};
    Path jar = repo.resolve("com/example/lib/1.0.0/lib-1.0.0.jar");
    Files.createDirectories(jar.getParent());
    Files.write(jar, jarBytes);
    TestRepos.write(repo.resolve("com/example/lib/1.0.0/lib-1.0.0.pom"), "<project/>\n");
    TestRepos.write(repo.resolve("com/example/lib/1.0.0/lib-1.0.0.jar.sha256"), "abcd\n");
    TestRepos.write(repo.resolve("com/example/lib/maven-metadata.xml"), "<metadata/>\n");
    TestRepos.write(repo.resolve("com/example/lib/1.0.0/empty.bin"), "");

    try (MockMavenServer server = MockMavenServer.start(repo, MockMavenServer.Config.EMPTY);
        HttpClient client = client()) {
      HttpResponse<byte[]> getJar =
          send(client, server.uri().resolve("com/example/lib/1.0.0/lib-1.0.0.jar"), "GET");
      assertThat(getJar.statusCode()).isEqualTo(200);
      assertThat(getJar.body()).isEqualTo(jarBytes);
      assertThat(getJar.headers().firstValue("Content-Type")).contains("application/java-archive");

      HttpResponse<byte[]> headJar =
          send(client, server.uri().resolve("com/example/lib/1.0.0/lib-1.0.0.jar"), "HEAD");
      assertThat(headJar.statusCode()).isEqualTo(200);
      assertThat(headJar.body()).isEmpty();
      assertThat(headJar.headers().firstValue("Content-Length")).contains("4");
      assertThat(headJar.headers().firstValue("Content-Type")).contains("application/java-archive");

      HttpResponse<byte[]> getPom =
          send(client, server.uri().resolve("com/example/lib/1.0.0/lib-1.0.0.pom"), "GET");
      assertThat(getPom.statusCode()).isEqualTo(200);
      assertThat(getPom.headers().firstValue("Content-Type")).contains("application/xml");

      HttpResponse<byte[]> getSha =
          send(client, server.uri().resolve("com/example/lib/1.0.0/lib-1.0.0.jar.sha256"), "GET");
      assertThat(getSha.statusCode()).isEqualTo(200);
      assertThat(getSha.headers().firstValue("Content-Type")).contains("text/plain");

      HttpResponse<byte[]> getEmpty =
          send(client, server.uri().resolve("com/example/lib/1.0.0/empty.bin"), "GET");
      assertThat(getEmpty.statusCode()).isEqualTo(200);
      assertThat(getEmpty.body()).isEmpty();

      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.0/missing.jar"), "GET")
                  .statusCode())
          .isEqualTo(404);
      assertThat(send(client, server.uri().resolve("com/example/lib/1.0.0/"), "GET").statusCode())
          .isEqualTo(404);
    }
  }

  @Test
  void appliesQuarantineRuleReturning200OnHeadAnd403OnGetWhileSiblingsStay200() throws Exception {
    Path fixture = temp.resolve("fixture");
    TestRepos.write(fixture.resolve(".eval/maven-repo/com/example/lib/1.0.1/lib-1.0.1.jar"), "jar");
    TestRepos.write(
        fixture.resolve(".eval/maven-repo/com/example/lib/1.0.1/lib-1.0.1.pom"), "<project/>");
    TestRepos.write(
        fixture.resolve(".eval/maven-repo/com/example/lib/maven-metadata.xml"), "<metadata/>");
    TestRepos.write(
        fixture.resolve(".eval/server.json"),
        """
        {
          "rules": [
            {
              "group": "com.example",
              "artifact": "lib",
              "version": "1.0.1",
              "file": "lib-1.0.1.jar",
              "head": 200,
              "get": 403
            }
          ]
        }
        """);

    try (MockMavenServer server = MockMavenServer.startIfConfigured(fixture);
        HttpClient client = client()) {
      assertThat(server).isNotNull();
      URI jarUri = server.uri().resolve("com/example/lib/1.0.1/lib-1.0.1.jar");
      HttpResponse<byte[]> head = send(client, jarUri, "HEAD");
      assertThat(head.statusCode()).isEqualTo(200);
      assertThat(head.headers().firstValue("Content-Length")).contains("3");

      HttpResponse<byte[]> get = send(client, jarUri, "GET");
      assertThat(get.statusCode()).isEqualTo(403);

      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/lib-1.0.1.pom"), "GET")
                  .statusCode())
          .isEqualTo(200);
      assertThat(
              send(client, server.uri().resolve("com/example/lib/maven-metadata.xml"), "GET")
                  .statusCode())
          .isEqualTo(200);
    }
  }

  @Test
  void wildcardFileMatchesOnlyDirectFilesInThatVersionDirectory() throws Exception {
    Path repo = temp.resolve("repo");
    TestRepos.write(repo.resolve("com/example/lib/1.0.1/lib-1.0.1.jar"), "jar");
    TestRepos.write(repo.resolve("com/example/lib/1.0.1/lib-1.0.1.pom"), "pom");
    TestRepos.write(repo.resolve("com/example/lib/1.0.1/nested/other.jar"), "nested");
    TestRepos.write(repo.resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "clean");

    MockMavenServer.Config config =
        new MockMavenServer.Config(
            List.of(new MockMavenServer.Rule("com.example", "lib", "1.0.1", "*", 200, 403)));
    try (MockMavenServer server = MockMavenServer.start(repo, config);
        HttpClient client = client()) {
      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/lib-1.0.1.jar"), "GET")
                  .statusCode())
          .isEqualTo(403);
      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/lib-1.0.1.pom"), "GET")
                  .statusCode())
          .isEqualTo(403);
      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/nested/other.jar"), "GET")
                  .statusCode())
          .isEqualTo(200);
      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.2/lib-1.0.2.jar"), "GET")
                  .statusCode())
          .isEqualTo(200);
    }
  }

  @Test
  void ruleOmittingHeadFallsThroughToDiskWhileGetUsesOverride() throws Exception {
    Path repo = temp.resolve("repo");
    TestRepos.write(repo.resolve("com/example/lib/1.0.1/lib-1.0.1.jar"), "jar");

    MockMavenServer.Config config =
        new MockMavenServer.Config(
            List.of(
                new MockMavenServer.Rule("com.example", "lib", "1.0.1", "lib-1.0.1.jar", null, 403),
                new MockMavenServer.Rule("com.example", "lib", "1.0.1", "missing.jar", null, 403)));
    try (MockMavenServer server = MockMavenServer.start(repo, config);
        HttpClient client = client()) {
      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/lib-1.0.1.jar"), "HEAD")
                  .statusCode())
          .isEqualTo(200);
      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/lib-1.0.1.jar"), "GET")
                  .statusCode())
          .isEqualTo(403);
      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/missing.jar"), "HEAD")
                  .statusCode())
          .isEqualTo(404);
      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/missing.jar"), "GET")
                  .statusCode())
          .isEqualTo(403);
    }
  }

  @Test
  void firstMatchingRuleWins() throws Exception {
    Path repo = temp.resolve("repo");
    TestRepos.write(repo.resolve("com/example/lib/1.0.1/lib-1.0.1.pom"), "<project/>");

    MockMavenServer.Config config =
        new MockMavenServer.Config(
            List.of(
                new MockMavenServer.Rule("com.example", "lib", "1.0.1", "lib-1.0.1.pom", 200, 200),
                new MockMavenServer.Rule("com.example", "lib", "1.0.1", "*", 403, 403)));
    try (MockMavenServer server = MockMavenServer.start(repo, config);
        HttpClient client = client()) {
      HttpResponse<byte[]> pom =
          send(client, server.uri().resolve("com/example/lib/1.0.1/lib-1.0.1.pom"), "GET");
      assertThat(pom.statusCode()).isEqualTo(200);
      assertThat(new String(pom.body(), StandardCharsets.UTF_8)).isEqualTo("<project/>");

      assertThat(
              send(client, server.uri().resolve("com/example/lib/1.0.1/lib-1.0.1.jar"), "GET")
                  .statusCode())
          .isEqualTo(403);
    }
  }

  @Test
  void rejectsUnsupportedMethodsAndPathTraversal() throws Exception {
    TestRepos.write(temp.resolve("outside.txt"), "secret");
    Path repo = Files.createDirectories(temp.resolve("repo"));

    try (MockMavenServer server = MockMavenServer.start(repo, MockMavenServer.Config.EMPTY);
        HttpClient client = client()) {
      HttpResponse<byte[]> post =
          send(client, server.uri().resolve("com/example/lib/1.0.0/lib-1.0.0.jar"), "POST");
      assertThat(post.statusCode()).isEqualTo(405);
      assertThat(post.headers().firstValue("Allow")).contains("GET, HEAD");

      URI base = server.uri();
      assertThat(send(client, URI.create(base + "../outside.txt"), "GET").statusCode())
          .isEqualTo(404);
      assertThat(
              send(client, URI.create(base + "com/example/../../outside.txt"), "GET").statusCode())
          .isEqualTo(404);
    }
  }

  @Test
  void isConfiguredAndStartIfConfiguredHandleAllCombinations() throws Exception {
    Path none = Files.createDirectories(temp.resolve("none"));
    assertThat(MockMavenServer.isConfigured(none)).isFalse();
    assertThat(MockMavenServer.startIfConfigured(none)).isNull();

    Path repoOnly = temp.resolve("repo-only");
    TestRepos.write(repoOnly.resolve(".eval/maven-repo/a/b/1/b-1.pom"), "pom");
    assertThat(MockMavenServer.isConfigured(repoOnly)).isTrue();
    try (MockMavenServer server = MockMavenServer.startIfConfigured(repoOnly);
        HttpClient client = client()) {
      assertThat(server).isNotNull();
      assertThat(send(client, server.uri().resolve("a/b/1/b-1.pom"), "GET").statusCode())
          .isEqualTo(200);
    }

    Path configOnly = temp.resolve("config-only");
    TestRepos.write(
        configOnly.resolve(".eval/server.json"),
        "{\"rules\":[{\"group\":\"a\",\"artifact\":\"b\",\"version\":\"1\",\"file\":\"*\",\"head\":200,\"get\":503}]}");
    assertThat(MockMavenServer.isConfigured(configOnly)).isTrue();
    try (MockMavenServer server = MockMavenServer.startIfConfigured(configOnly);
        HttpClient client = client()) {
      assertThat(server).isNotNull();
      assertThat(send(client, server.uri().resolve("a/b/1/b-1.jar"), "HEAD").statusCode())
          .isEqualTo(200);
      assertThat(send(client, server.uri().resolve("a/b/1/b-1.jar"), "GET").statusCode())
          .isEqualTo(503);
    }
  }

  @Test
  void configReadHandlesMissingOrNullRulesAndRejectsMalformedConfigs() throws Exception {
    Path emptyObj = temp.resolve("empty.json");
    TestRepos.write(emptyObj, "{}");
    assertThat(MockMavenServer.Config.read(emptyObj)).isEqualTo(MockMavenServer.Config.EMPTY);

    Path nullRules = temp.resolve("null-rules.json");
    TestRepos.write(nullRules, "{\"rules\": null}");
    assertThat(MockMavenServer.Config.read(nullRules)).isEqualTo(MockMavenServer.Config.EMPTY);

    List<String> invalid =
        List.of(
            "not json",
            "[]",
            "{\"rules\": {}}",
            "{\"rules\": [123]}",
            "{\"rules\": [{\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":403}]}",
            "{\"rules\": [{\"group\":1,\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":403}]}",
            "{\"rules\": [{\"group\":\"com..example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":403}]}",
            "{\"rules\": [{\"group\":\".com\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":403}]}",
            "{\"rules\": [{\"group\":\"com/example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":403}]}",
            "{\"rules\": [{\"group\":\"com example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":403}]}",
            "{\"rules\": [{\"group\":\"com.example\",\"artifact\":\"..\",\"version\":\"1\",\"file\":\"*\",\"get\":403}]}",
            "{\"rules\": [{\"group\":\"com.example\",\"artifact\":\"a\",\"version\":\"1/2\",\"file\":\"*\",\"get\":403}]}",
            "{\"rules\": [{\"group\":\"com.example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"../x\",\"get\":403}]}",
            "{\"rules\": [{\"group\":\"com.example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\"}]}",
            "{\"rules\": [{\"group\":\"com.example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":\"403\"}]}",
            "{\"rules\": [{\"group\":\"com.example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":200.5}]}",
            "{\"rules\": [{\"group\":\"com.example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"head\":199}]}",
            "{\"rules\": [{\"group\":\"com.example\",\"artifact\":\"a\",\"version\":\"1\",\"file\":\"*\",\"get\":600}]}");
    for (int i = 0; i < invalid.size(); i++) {
      Path file = temp.resolve("bad-" + i + ".json");
      TestRepos.write(file, invalid.get(i));
      assertThatThrownBy(() -> MockMavenServer.Config.read(file))
          .as("case %d: %s", i, invalid.get(i))
          .isInstanceOf(IOException.class);
    }
  }

  @Test
  void closeStopsAcceptingConnectionsAndIsIdempotent() throws Exception {
    Path repo = Files.createDirectories(temp.resolve("repo"));
    MockMavenServer server = MockMavenServer.start(repo, MockMavenServer.Config.EMPTY);
    URI uri = server.uri();

    server.close();
    server.close();

    try (HttpClient client = client()) {
      assertThatThrownBy(() -> send(client, uri.resolve("anything"), "GET"))
          .isInstanceOf(IOException.class);
    }
  }
}
