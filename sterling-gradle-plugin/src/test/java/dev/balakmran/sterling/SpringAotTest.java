package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.gradle.api.Project;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

class SpringAotTest {
  private static Project projectWithAotSourceSets() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply("java");
    SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
    sourceSets.create("aot");
    sourceSets.create("aotTest");
    sourceSets.create("integration");
    return project;
  }

  private static List<String> names(Project project, boolean skipAot) {
    var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
    return SpringAot.compilations(sourceSets, project.getTasks(), skipAot).stream()
        .map(TaskProvider<JavaCompile>::getName)
        .toList();
  }

  @Test
  void theAotSourceSetsAreLeftOutByNameWhenSkipped() {
    assertThat(names(projectWithAotSourceSets(), true))
        .containsExactlyInAnyOrder("compileJava", "compileTestJava", "compileIntegrationJava");
  }

  @Test
  void everySourceSetIsCompiledWhenAotIsNotSkipped() {
    assertThat(names(projectWithAotSourceSets(), false))
        .containsExactlyInAnyOrder(
            "compileJava",
            "compileTestJava",
            "compileAotJava",
            "compileAotTestJava",
            "compileIntegrationJava");
  }

  @Test
  void formattedSourcesLeaveOutTheAotSourceSets() {
    var sourceSets = projectWithAotSourceSets().getExtensions().getByType(SourceSetContainer.class);

    assertThat(SpringAot.allJava(sourceSets))
        .containsExactlyInAnyOrder(
            sourceSets.getByName("main").getAllJava(),
            sourceSets.getByName("test").getAllJava(),
            sourceSets.getByName("integration").getAllJava());
  }

  @Test
  void theAotPluginIsNotAppliedByDefault() {
    assertThat(SpringAot.applied(projectWithAotSourceSets().getPluginManager())).isFalse();
  }
}
