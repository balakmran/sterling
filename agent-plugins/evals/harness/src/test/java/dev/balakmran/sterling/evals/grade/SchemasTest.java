package dev.balakmran.sterling.evals.grade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balakmran.sterling.evals.TestRepos;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SchemasTest {
  private final Schemas schemas = Schemas.of(TestRepos.real());

  @Test
  void everyPublishedSchemaLoadsAndRejectsAnEmptyObject() throws IOException {
    List<String> names;
    try (Stream<Path> files = Files.list(TestRepos.real().schemas())) {
      names =
          files
              .map(file -> file.getFileName().toString())
              .filter(name -> name.endsWith(".schema.json"))
              .sorted()
              .toList();
    }

    assertThat(names)
        .containsExactly(
            Schemas.COVERAGE,
            Schemas.CVES,
            "detect.v1.schema.json",
            Schemas.FINDINGS,
            Schemas.OUTCOMES,
            Schemas.STL_INFO);
    for (String name : names) {
      assertThat(schemas.errors(name, "{}")).as(name).isNotEmpty();
    }
  }

  @Test
  void aDocumentThatMeetsTheSchemaHasNoErrors() {
    assertThat(
            schemas.errors(
                Schemas.OUTCOMES,
                "{\"exitCode\":1,\"tasks\":[{\"path\":\":a\",\"outcome\":\"FAILED\"}]}"))
        .isEmpty();
    assertThat(schemas.errors(Schemas.COVERAGE, "{\"instruction\":55,\"branch\":0,\"branches\":0}"))
        .isEmpty();
  }

  @Test
  void aViolationIsNamedWithItsPlace() {
    List<String> errors =
        schemas.errors(
            Schemas.OUTCOMES,
            "{\"exitCode\":1,\"tasks\":[{\"path\":\"a\",\"outcome\":\"BROKEN\"}]}");

    assertThat(errors).hasSize(2);
    assertThat(String.join("\n", errors)).contains("path").contains("outcome");
  }

  @Test
  void aSchemaThatRefersToAnotherByItsPublishedAddressResolvesWithoutTheNetwork() {
    assertThat(schemas.errors(Schemas.CVES, "{\"schemaVersion\":1}"))
        .anyMatch(error -> error.contains("database"));
  }

  @Test
  void textThatIsNotJsonIsAViolationNotACrash() {
    assertThat(schemas.errors(Schemas.OUTCOMES, "{\"exitCode\":1,\"tasks\":[")).hasSize(1);
    assertThat(schemas.errors(Schemas.OUTCOMES, "not json")).hasSize(1);
    assertThat(schemas.errors(Schemas.OUTCOMES, "")).hasSize(1);
  }

  @Test
  void aSchemaThatDoesNotExistIsAnError() {
    assertThatThrownBy(() -> schemas.errors("nope.v1.schema.json", "{}"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
