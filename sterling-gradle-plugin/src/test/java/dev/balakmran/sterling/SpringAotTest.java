package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.List;
import org.gradle.api.Project;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

class SpringAotTest {
  private static final String GENERATED = ".*[/\\\\]generate[^/\\\\]*[/\\\\].*";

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
  void formattedSourcesLeaveOutTheAotSourceSetsWhenSkipped() {
    var sourceSets = projectWithAotSourceSets().getExtensions().getByType(SourceSetContainer.class);

    assertThat(SpringAot.javaSourceDirectories(sourceSets, true, GENERATED))
        .containsExactlyInAnyOrder(
            srcDir(sourceSets, "main"),
            srcDir(sourceSets, "test"),
            srcDir(sourceSets, "integration"));
  }

  @Test
  void formattedSourcesAreEverySourceSetsDirectoriesWhenAotIsNotSkipped() {
    var sourceSets = projectWithAotSourceSets().getExtensions().getByType(SourceSetContainer.class);

    assertThat(SpringAot.javaSourceDirectories(sourceSets, false, GENERATED))
        .contains(srcDir(sourceSets, "aot"), srcDir(sourceSets, "aotTest"))
        .hasSize(5);
  }

  @Test
  void formattedSourcesLeaveOutGeneratedDirectories() {
    Project project = projectWithAotSourceSets();
    var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
    File generated =
        project.getLayout().getBuildDirectory().dir("generate-proto").get().getAsFile();
    sourceSets.getByName("main").getJava().srcDir(generated);

    assertThat(SpringAot.javaSourceDirectories(sourceSets, true, GENERATED))
        .doesNotContain(generated)
        .contains(srcDir(sourceSets, "main"));
  }

  private static File srcDir(SourceSetContainer sourceSets, String name) {
    return sourceSets.getByName(name).getJava().getSrcDirs().iterator().next();
  }

  @Test
  void theAotPluginIsNotAppliedByDefault() {
    assertThat(SpringAot.applied(projectWithAotSourceSets().getPluginManager())).isFalse();
  }
}
