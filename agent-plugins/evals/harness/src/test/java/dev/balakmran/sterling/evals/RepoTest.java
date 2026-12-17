package dev.balakmran.sterling.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepoTest {
  @TempDir Path temp;

  @Test
  void findsTheCheckoutFromADirectoryBelowIt() throws Exception {
    Repo fake = TestRepos.fake(temp.resolve("sterling"), "0.12.0");
    Path below = Files.createDirectories(fake.root().resolve("docs/deep"));

    assertThat(Repo.locate(null, below)).isEqualTo(fake);
  }

  @Test
  void anExplicitDirectoryMustBeACheckout() throws Exception {
    Repo fake = TestRepos.fake(temp.resolve("sterling"), "0.12.0");

    assertThat(Repo.locate(fake.root(), temp)).isEqualTo(fake);
    assertThatThrownBy(() -> Repo.locate(temp, temp))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("is not a Sterling checkout");
  }

  @Test
  void failsClearlyOutsideACheckout() {
    assertThatThrownBy(() -> Repo.locate(null, temp))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pass --repo");
  }

  @Test
  void readsTheVersionAndResolvesFixturesByNameOrPath() throws Exception {
    Repo fake = TestRepos.fake(temp.resolve("sterling"), "0.12.0");
    Path named = Files.createDirectories(fake.fixtures().resolve("unsupported/gradle-8"));
    Path elsewhere = Files.createDirectories(temp.resolve("mine"));

    assertThat(fake.version()).isEqualTo("0.12.0");
    assertThat(fake.fixture("unsupported/gradle-8")).contains(named);
    assertThat(fake.fixture(elsewhere.toString())).contains(elsewhere);
    assertThat(fake.fixture("nothing")).isEmpty();
    assertThat(fake.fixture("../../.."))
        .as("a name can't climb out of fixtures/")
        .isNotEqualTo(java.util.Optional.of(fake.root()));
  }

  @Test
  void theRealCheckoutHasTheSchemasAndFixturesTheGradersNeed() {
    Repo real = TestRepos.real();

    assertThat(real.schemas().resolve("stl-info.v1.schema.json")).exists();
    assertThat(real.fixtures().resolve("brownfield-service")).isDirectory();
    assertThat(real.plugin().resolve("skills/fix-cves/scripts/Scan.java")).exists();
  }
}
