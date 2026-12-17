package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

/** A task runs while its tool's flag is on, and the flag is read when the task is asked. */
class FlagsTest {
  @Test
  void anOnlyIfConditionHoldsWhileTheFlagIsOn() {
    Project project = ProjectBuilder.builder().build();
    Task task = project.getTasks().register("tool").get();
    boolean[] flag = {true};

    var condition = Flags.onlyIf(project.provider(() -> flag[0]));

    assertThat(condition.isSatisfiedBy(task)).isTrue();
    flag[0] = false;
    assertThat(condition.isSatisfiedBy(task)).isFalse();
  }
}
