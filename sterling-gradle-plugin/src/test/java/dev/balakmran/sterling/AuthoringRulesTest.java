package dev.balakmran.sterling;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.members;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMember;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.io.File;
import java.lang.annotation.Annotation;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.Transformer;
import org.gradle.api.execution.TaskExecutionGraph;
import org.gradle.api.initialization.Settings;
import org.gradle.api.invocation.Gradle;
import org.gradle.api.logging.StandardOutputListener;
import org.gradle.api.model.ReplacedBy;
import org.gradle.api.services.ServiceReference;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.CompileClasspath;
import org.gradle.api.tasks.Console;
import org.gradle.api.tasks.Destroys;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.LocalState;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputDirectories;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.OutputFiles;
import org.gradle.api.tasks.TaskCollection;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.process.CommandLineArgumentProvider;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

/**
 * The plugin authoring rules in CLAUDE.md that the bytecode can show, checked on the plugin's
 * classes and the Error Prone loader's.
 *
 * <p>A lambda that captures {@code Project} for execution time compiles to no class of its own, so
 * the functional tests' configuration cache runs are what catch that.
 */
class AuthoringRulesTest {
  private static final JavaClasses PLUGIN =
      new ClassFileImporter()
          .importPaths(
              Stream.concat(
                      Stream.of(classesOf(SterlingPlugin.class)),
                      Stream.of(
                              Objects.requireNonNull(
                                      System.getProperty("sterling.errorProneLoaderClasses"))
                                  .split(File.pathSeparator))
                          .map(Path::of))
                  .toList());

  // What runs when the task does, which the configuration cache stores: no Project may be in it.
  private static final List<Class<?>> RUN_AT_EXECUTION =
      List.of(
          Task.class,
          Action.class,
          Spec.class,
          Transformer.class,
          Callable.class,
          CommandLineArgumentProvider.class,
          StandardOutputListener.class);
  private static final List<Class<?>> CONFIGURATION_ONLY =
      List.of(
          Project.class,
          Gradle.class,
          Settings.class,
          SterlingExtension.class,
          SterlingPlugin.class);

  private static final Set<Class<? extends Annotation>> PROPERTY_ANNOTATIONS =
      Set.of(
          Input.class,
          InputFile.class,
          InputFiles.class,
          InputDirectory.class,
          Classpath.class,
          CompileClasspath.class,
          OutputFile.class,
          OutputFiles.class,
          OutputDirectory.class,
          OutputDirectories.class,
          Destroys.class,
          LocalState.class,
          Internal.class,
          Console.class,
          Nested.class,
          ReplacedBy.class,
          ServiceReference.class,
          Inject.class);

  private static Path classesOf(Class<?> type) {
    try {
      return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void theClassesAreImported() {
    assertImported(SterlingPlugin.class.getName());
    assertImported("dev.balakmran.sterling.internal.CompileFindings");
    assertImported("dev.balakmran.sterling.javac.SharedErrorProne");
  }

  private static void assertImported(String name) {
    if (!PLUGIN.contain(name)) {
      throw new AssertionError(name + " wasn't imported");
    }
  }

  @Test
  void nothingWaitsForAProjectToBeEvaluated() {
    noClasses()
        .should()
        .callMethodWhere(calls(Project.class, "afterEvaluate", "beforeEvaluate"))
        .because("a consumer's sterling { } block is read lazily, never after evaluation")
        .check(PLUGIN);
  }

  @Test
  void noProjectReachesIntoAnother() {
    noClasses()
        .should()
        .callMethodWhere(
            calls(
                Project.class,
                "subprojects",
                "allprojects",
                "getSubprojects",
                "getAllprojects",
                "getRootProject",
                "getParent",
                "project",
                "findProject"))
        .orShould()
        .callMethodWhere(calls(TaskExecutionGraph.class, "getAllTasks"))
        .because(
            "Isolated Projects forbids reading another project's model: use"
                + " project.getIsolated() and ask the graph about this project's own tasks")
        .check(PLUGIN);
  }

  @Test
  void tasksAreRegisteredAndLookedUpLazily() {
    noClasses()
        .should()
        .callMethodWhere(
            calls(
                TaskContainer.class, "create", "maybeCreate", "replace", "getByPath", "findByPath"))
        .orShould()
        .callMethodWhere(calls(TaskCollection.class, "getByName", "findByName", "getAt"))
        .orShould()
        .callMethodWhere(calls(Project.class, "task"))
        .because(
            "tasks.register and tasks.named create and configure a task only when it is needed")
        .check(PLUGIN);
  }

  @Test
  void nothingThatRunsWithATaskHoldsTheProject() {
    fields()
        .that()
        .areDeclaredInClassesThat(assignableToAny(RUN_AT_EXECUTION))
        .should()
        .notHaveRawType(assignableToAny(CONFIGURATION_ONLY))
        .because("the configuration cache can't store a Project, Gradle, Settings or the extension")
        .check(PLUGIN);
  }

  @Test
  void aTaskAsksForItsProjectOnlyWhileBeingConfigured() {
    classes()
        .that()
        .areAssignableTo(Task.class)
        .should(
            new ArchCondition<JavaClass>("call getProject() only from a constructor") {
              @Override
              public void check(JavaClass task, ConditionEvents events) {
                // Lambdas compile to methods of the class, so they're checked too.
                for (JavaMethod method : task.getMethods()) {
                  for (JavaMethodCall call : method.getMethodCallsFromSelf()) {
                    if (calls(Task.class, "getProject").test(call)) {
                      events.add(SimpleConditionEvent.violated(method, call.getDescription()));
                    }
                  }
                }
              }
            })
        .because("a task's project isn't available when the configuration cache is reused")
        .check(PLUGIN);
  }

  @Test
  void everyPackageIsNullMarked() {
    classes()
        .should(
            new ArchCondition<JavaClass>("be in a @NullMarked package") {
              @Override
              public void check(JavaClass type, ConditionEvents events) {
                boolean marked =
                    type.getPackage()
                        .tryGetPackageInfo()
                        .map(info -> info.isAnnotatedWith(NullMarked.class))
                        .orElse(false);
                if (!marked) {
                  events.add(
                      SimpleConditionEvent.violated(
                          type, type.getPackageName() + " has no @NullMarked package-info.java"));
                }
              }
            })
        .check(PLUGIN);
  }

  @Test
  void everyTaskPropertyIsAnnotated() {
    methods()
        .that()
        .areDeclaredInClassesThat()
        .areAssignableTo(Task.class)
        .and()
        .arePublic()
        .and()
        .doNotHaveModifier(JavaModifier.STATIC)
        .and(DescribedPredicate.describe("are getters", AuthoringRulesTest::isGetter))
        .should(
            new ArchCondition<JavaMethod>("have a Gradle property annotation") {
              @Override
              public void check(JavaMethod method, ConditionEvents events) {
                if (PROPERTY_ANNOTATIONS.stream().noneMatch(method::isAnnotatedWith)) {
                  events.add(
                      SimpleConditionEvent.violated(method, method.getFullName() + " has none"));
                }
              }
            })
        .because("Gradle needs every task property declared, as validatePlugins checks too")
        .check(PLUGIN);
  }

  @Test
  void thePublicApiNamesNoInternalType() {
    String internal = "dev.balakmran.sterling.internal";
    members()
        .that()
        .arePublic()
        .and()
        .areDeclaredInClassesThat()
        .arePublic()
        .and()
        .areDeclaredInClassesThat()
        .resideInAPackage("dev.balakmran.sterling")
        .should(
            new ArchCondition<JavaMember>("name no type in " + internal) {
              @Override
              public void check(JavaMember member, ConditionEvents events) {
                // Type arguments too: Provider<SomeTask> names SomeTask.
                Set<JavaClass> types =
                    member instanceof JavaCodeUnit unit
                        ? unit.getAllInvolvedRawTypes()
                        : member instanceof JavaField field
                            ? field.getAllInvolvedRawTypes()
                            : Set.of();
                for (JavaClass type : types) {
                  if (type.getPackageName().startsWith(internal)) {
                    events.add(
                        SimpleConditionEvent.violated(
                            member, member.getFullName() + " names " + type.getName()));
                  }
                }
              }
            })
        .because("consumers' builds see only the dev.balakmran.sterling package")
        .check(PLUGIN);
  }

  private static boolean isGetter(JavaMethod method) {
    String name = method.getName();
    return method.getParameters().isEmpty()
        && !method.getModifiers().contains(JavaModifier.SYNTHETIC)
        && !method.getRawReturnType().getName().equals("void")
        && ((name.startsWith("get") && name.length() > 3)
            || (name.startsWith("is") && name.length() > 2));
  }

  private static DescribedPredicate<JavaMethodCall> calls(Class<?> owner, String... names) {
    Set<String> methods = Set.of(names);
    return DescribedPredicate.describe(
        owner.getSimpleName() + "." + String.join(" or ", names),
        call -> methods.contains(call.getName()) && call.getTargetOwner().isAssignableTo(owner));
  }

  private static DescribedPredicate<JavaClass> assignableToAny(List<Class<?>> types) {
    return DescribedPredicate.describe(
        "assignable to " + types.stream().map(Class::getSimpleName).toList(),
        type -> types.stream().anyMatch(type::isAssignableTo));
  }
}
