package dev.balakmran.sterling;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;

/**
 * Settings for test coverage with JaCoCo.
 *
 * <p>Coverage is measured on every {@code Test} task, or those named in {@link #getTestTasks()}.
 * After they run, {@code jacocoTestReport} writes HTML and XML reports, and {@code stlCov} fails
 * when coverage is below either threshold.
 *
 * <p>Classes compiled from generated sources (source directories under {@code build/generate*}, and
 * annotation processors' output) are always left out, with their nested classes. So is a Spring
 * Boot application's main class, the one the {@code org.springframework.boot} plugin's {@code
 * resolveMainClassName} task finds or {@code springBoot.mainClass} names. JaCoCo also ignores
 * classes and methods annotated with an annotation named {@code *Generated*} that is kept in the
 * class file, such as Lombok's {@code @Generated}.
 */
public abstract class CoverageSettings {
  /** Creates the settings. Gradle instantiates this class for the {@code sterling} extension. */
  public CoverageSettings() {}

  /**
   * Whether tests record coverage and {@code stlCov} verifies it.
   *
   * <p>Defaults to false for {@link Profile#LENIENT} and true otherwise. When false, no test task
   * gets the JaCoCo agent, so no coverage data or report is produced, and a JDK that JaCoCo doesn't
   * support yet can't break the tests. {@code stlCheck} still runs the tests.
   *
   * <p>Code that no test runs counts as uncovered. For a module tested from another one, name that
   * module in the {@code sterlingTestedBy} dependencies, so its tests count; turn this off only to
   * stop checking coverage.
   *
   * @return the enabled property
   */
  public abstract Property<Boolean> getEnabled();

  /**
   * The minimum share of bytecode instructions the tests must execute, in percent.
   *
   * <p>Defaults to 0, 80 and 95 for {@link Profile#LENIENT}, {@link Profile#STANDARD} and {@link
   * Profile#STRICT}. A value outside 0 to 100 fails the build with a message naming this setting.
   *
   * @return the instruction threshold
   */
  public abstract Property<Integer> getInstruction();

  /**
   * The minimum share of branches ({@code if}, {@code switch} and similar) the tests must take, in
   * percent.
   *
   * <p>Defaults to 0, 70 and 85 for {@link Profile#LENIENT}, {@link Profile#STANDARD} and {@link
   * Profile#STRICT}. A value outside 0 to 100 fails the build with a message naming this setting.
   *
   * @return the branch threshold
   */
  public abstract Property<Integer> getBranch();

  /**
   * Class files left out of coverage, as Ant-style patterns. Empty by default.
   *
   * <p>Patterns match paths under the classes directory, such as <code>com/example/Legacy*</code>
   * for a class Sterling doesn't already leave out. They apply to the report and the verification
   * alike.
   *
   * <p>End a pattern with {@code *}: nested and anonymous classes compile to their own class files,
   * such as {@code Legacy$1.class}, which {@code Legacy.class} alone doesn't match.
   *
   * @return the exclude patterns
   */
  public abstract ListProperty<String> getExcludes();

  /**
   * A git reference: with it set, {@link #getInstruction()} and {@link #getBranch()} apply to the
   * lines changed since the merge base of this reference and {@code HEAD}, not to the whole
   * project.
   *
   * <p>The reference is a branch, tag, remote-tracking branch or commit, such as {@code
   * origin/main}. A line is new when it's on the new side of a diff from the merge base to the
   * working tree: commits on this branch, uncommitted edits and files git doesn't track yet count;
   * files {@code .gitignore} names and what the base branch gained since the branch point don't. A
   * renamed file counts only the lines edited in it. Only lines with instructions or branches are
   * measured, so a change to comments, imports or tests passes.
   *
   * <p>{@code stlCov} then runs {@code stlCovNewCode} instead of {@code
   * jacocoTestCoverageVerification}, and fails with the uncovered lines named. A reference git
   * can't find, a shallow clone without history back to the merge base (in GitHub Actions, check
   * out with {@code fetch-depth: 0}) and a project outside a git work tree fail the build with a
   * message that says so.
   *
   * <p>Defaults to the {@code sterling.coverage.newCodeFrom} Gradle property, so CI can pass {@code
   * -Psterling.coverage.newCodeFrom=origin/main}, then to {@code sterling.newCodeFrom}, which also
   * sets it for Error Prone and SpotBugs. A value set here wins over both. Unset, the thresholds
   * apply to the whole project. An empty value fails the build with a message naming this setting.
   * {@code newCodeFrom = null} falls back to the properties; {@code newCodeFrom.convention(null)}
   * ignores them.
   *
   * <pre>{@code
   * sterling {
   *     coverage {
   *         newCodeFrom = "origin/main"
   *     }
   * }
   * }</pre>
   *
   * @return the reference property
   */
  public abstract Property<String> getNewCodeFrom();

  /**
   * The minimum instruction coverage of the whole project, in percent, while {@link
   * #getNewCodeFrom()} is set. Unset by default.
   *
   * <p>With {@code newCodeFrom} set, the thresholds apply to the changed lines only, so deleting
   * tests, which changes no line of {@code main}, still passes. The floor catches that: {@code
   * stlCovNewCode} also fails when the whole project's instruction coverage is below it. Set it a
   * little under the project's current coverage, so the coverage can't fall far.
   *
   * <p>Without {@code newCodeFrom} it does nothing, since {@link #getInstruction()} already applies
   * to the whole project. A value outside 0 to 100 fails the build either way, with a message
   * naming this setting.
   *
   * <pre>{@code
   * sterling {
   *     coverage {
   *         newCodeFrom = "origin/main"
   *         instructionFloor = 55
   *     }
   * }
   * }</pre>
   *
   * @return the floor property
   */
  public abstract Property<Integer> getInstructionFloor();

  /**
   * The names of the test tasks whose runs count towards coverage. Empty by default, meaning every
   * {@code Test} task in the project, including JVM test suites such as {@code integrationTest}.
   *
   * <p>The counted tasks get the JaCoCo agent, and {@code stlCov} runs them all and reads each
   * one's execution data. With coverage off, {@code stlCheck} runs the same tasks without the
   * agent. Other test tasks run without the agent. Naming a task that doesn't exist, or isn't a
   * {@code Test} task, fails the coverage tasks and {@code stlCheck} with the names of the {@code
   * Test} tasks that do.
   *
   * <pre>{@code
   * sterling {
   *     coverage {
   *         testTasks = setOf("test", "integrationTest")
   *     }
   * }
   * }</pre>
   *
   * @return the test task names
   */
  public abstract SetProperty<String> getTestTasks();
}
