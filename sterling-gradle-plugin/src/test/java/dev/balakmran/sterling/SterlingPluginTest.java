package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.spotbugs.snom.SpotBugsExtension;
import com.github.spotbugs.snom.SpotBugsTask;
import dev.balakmran.sterling.internal.SterlingInfoTask;
import dev.balakmran.sterling.internal.Troubleshooting;
import java.io.File;
import java.util.List;
import java.util.Set;
import org.gradle.api.GradleException;
import org.gradle.api.JavaVersion;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

class SterlingPluginTest {
  @Test
  void daemonJvmCheckAccepts21AndLater() {
    List.of(JavaVersion.VERSION_21, JavaVersion.VERSION_25)
        .forEach(version ->
            assertThatCode(() -> SterlingPlugin.checkDaemonJvm(version))
                .doesNotThrowAnyException());
  }

  @Test
  void daemonJvmCheckRejects17WithTheFix() {
    assertThatThrownBy(() -> SterlingPlugin.checkDaemonJvm(JavaVersion.VERSION_17))
        .isInstanceOf(GradleException.class)
        .hasMessage(
            Troubleshooting.DAEMON_JVM.after(
                "Sterling requires Gradle to run on JDK 21+ (found 17). "
                    + "Run ./gradlew updateDaemonJvm --jvm-version=21, or point JAVA_HOME at JDK 21+."));
  }

  @Test
  void relativePathUsesForwardSlashesAndClimbsOutOfTheProject() {
    File projectDir = new File("/work/service");

    assertThat(SterlingPlugin.relativePath(projectDir, new File("/work/service/config/a.xml")))
        .isEqualTo("config/a.xml");
    assertThat(SterlingPlugin.relativePath(projectDir, new File("/work/shared/a.xml")))
        .isEqualTo("../shared/a.xml");
  }

  @Test
  void spotbugsRunsWithSterlingsJvmArgsUnlessTheProjectSetsItsOwn() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply("java");
    project.getPluginManager().apply(SterlingPlugin.class);
    var spotbugsMain = project.getTasks().named(Spotbugs.TASK, SpotBugsTask.class).get();

    assertThat(spotbugsMain.getJvmArgs().get())
        .containsExactly("-Djava.awt.headless=true", "-XX:CICompilerCount=3");

    project.getExtensions().getByType(SpotBugsExtension.class).getJvmArgs().set(List.of("-Xss4m"));

    assertThat(spotbugsMain.getJvmArgs().get()).containsExactly("-Xss4m");
  }

  @Test
  void stlInfoLeavesOutPackagesInGeneratedSourceDirectories() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply("java");
    project.getPluginManager().apply(SterlingPlugin.class);
    project
        .getExtensions()
        .getByType(SourceSetContainer.class)
        .getByName("main")
        .getJava()
        .srcDirs(
            "build/generated",
            "build/generated/sources/openapi",
            "build/generated-src",
            "build/other");

    var counted =
        project
            .getTasks()
            .named(SterlingPlugin.INFO, SterlingInfoTask.class)
            .get()
            .getMainSourceDirectories()
            .getFiles();

    File dir = project.getProjectDir();
    assertThat(counted)
        .containsExactlyInAnyOrder(new File(dir, "src/main/java"), new File(dir, "build/other"));
  }

  // CLAUDE.md rule 9: the sterling group lists only the tasks a user runs.
  @Test
  void theTasksAUserRunsAreInTheSterlingGroupAndHelpersInNone() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply("java");
    project.getPluginManager().apply(SterlingPlugin.class);
    Set<String> run =
        Set.of(
            "stlFmt",
            "stlFix",
            "stlFmtCheck",
            "stlLint",
            "stlBugs",
            "stlBugsBaseline",
            "stlCov",
            "stlCheck",
            "stlInfo");
    List<Task> tasks =
        project.getTasks().getNames().stream()
            .filter(name -> name.startsWith("stl") || name.equals(Spotbugs.TASK))
            .map(name -> project.getTasks().named(name).get())
            .toList();

    assertThat(tasks).extracting(Task::getName).containsAll(run).contains(Spotbugs.TASK);
    for (Task task : tasks) {
      assertThat(task.getDescription())
          .describedAs(task.getName())
          .isNotBlank()
          .doesNotContain("\n");
      // A tool's task that Sterling registers keeps the tool's own group.
      String group =
          task.getName().equals(Spotbugs.TASK)
              ? "verification"
              : run.contains(task.getName()) ? SterlingPlugin.GROUP : null;
      assertThat(task.getGroup()).describedAs(task.getName()).isEqualTo(group);
    }
  }
}
