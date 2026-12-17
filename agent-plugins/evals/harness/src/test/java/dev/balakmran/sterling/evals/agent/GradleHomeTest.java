package dev.balakmran.sterling.evals.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class GradleHomeTest {
  @Test
  void theVariableWinsWhenItIsSet() {
    assertThat(GradleHome.find("/gradle", "/home/u")).isEqualTo(Path.of("/gradle"));
  }

  @Test
  void otherwiseItIsDotGradleInTheUsersHome() {
    assertThat(GradleHome.find(null, "/home/u")).isEqualTo(Path.of("/home/u", ".gradle"));
    assertThat(GradleHome.find("  ", "/home/u")).isEqualTo(Path.of("/home/u", ".gradle"));
  }

  @Test
  void findingItFromTheEnvironmentNeverFails() {
    assertThat(GradleHome.find()).isNotNull();
  }
}
