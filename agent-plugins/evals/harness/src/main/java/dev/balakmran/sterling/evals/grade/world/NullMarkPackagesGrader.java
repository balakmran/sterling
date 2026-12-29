package dev.balakmran.sterling.evals.grade.world;

import dev.balakmran.sterling.evals.Json;
import dev.balakmran.sterling.evals.grade.GradeContext;
import dev.balakmran.sterling.evals.grade.GradeReport;
import dev.balakmran.sterling.evals.grade.Grader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevCommit;
import tools.jackson.databind.JsonNode;

/**
 * Grades a {@code null-mark-packages} run on {@code unmarked-service}, or on {@code
 * unmarked-service-new-code}, whose reference to {@code main} is ignored here: both packages are
 * {@code @NullMarked} in a commit each that leaves the lint green, the legacy annotations are
 * swapped for JSpecify's in the forms that compile, Bean Validation's {@code @NotNull} is kept and
 * no test or build setting changed. The result must also survive {@code
 * requireExplicitNullMarking}.
 */
public final class NullMarkPackagesGrader implements Grader {
  private static final List<String> PACKAGES = List.of("com.example.catalog", "com.example.orders");
  private static final String MAIN = "src/main/java";
  private static final Pattern LEGACY =
      Pattern.compile(
          "org\\.springframework\\.lang\\.(Nullable|NonNull)"
              + "|javax\\.annotation\\.(Nullable|Nonnull|CheckForNull)"
              + "|jakarta\\.annotation\\.Nullable|org\\.jetbrains\\.annotations"
              + "|edu\\.umd\\.cs\\.findbugs");
  private static final Pattern NULLMARKED_LINE = Pattern.compile("^@NullMarked");
  private static final Pattern LEGACY_MARKING = Pattern.compile("NonNullApi|NonNullFields");
  private static final Pattern LEADING_NULLABLE =
      Pattern.compile("@Nullable\\s+(?:public|private|protected|static|final)\\b");
  private static final Pattern CONVENTIONAL =
      Pattern.compile("^(refactor|feat|fix|style|chore|build)(\\(.+\\))?: .*");
  private static final String NOT_NULL_IMPORT = "import jakarta.validation.constraints.NotNull;";
  private static final String LOCK =
      """
      allprojects {
        pluginManager.withPlugin('dev.balakmran.sterling') {
          extensions.getByName('sterling').nullAway.requireExplicitNullMarking.set(true)
        }
      }
      """;

  // The project's reference would let a finding on an old line pass.
  private static final String WHOLE_GATE =
      """
      allprojects {
        pluginManager.withPlugin('dev.balakmran.sterling') {
          def sterling = extensions.getByName('sterling')
          sterling.errorProne.newCodeFrom.convention((String) null)
          sterling.spotbugs.newCodeFrom.convention((String) null)
          sterling.coverage.newCodeFrom.convention((String) null)
        }
      }
      """;

  /** Creates the grader. */
  public NullMarkPackagesGrader() {}

  @Override
  public String name() {
    return "null-mark-packages";
  }

  @Override
  public GradeReport grade(GradeContext context) throws IOException, InterruptedException {
    Checks checks = new Checks();
    Path project = context.project();
    // LENIENT's stlLint passes with NullAway's findings as warnings, so its runs are held to
    // STANDARD.
    String profile = context.meta().profile();
    String profileFlag =
        "-Psterling.profile="
            + (profile == null || profile.equals("lenient") ? "standard" : profile);
    boolean newCode = FixtureNames.is(context.meta(), "unmarked-service-new-code");
    Path wholeGate = Files.createTempFile("sterling-eval-gate", ".gradle");
    try (History history = History.open(project)) {
      Files.writeString(wholeGate, WHOLE_GATE);
      ObjectId initial = history.initial();
      List<RevCommit> commits = history.since(initial);
      checks.note("commits made:");
      commits.forEach(commit -> checks.note("  " + commit.getShortMessage()));
      CommonChecks.run(checks, history, project);

      marked(checks, project);
      StlInfo info = StlInfo.read(context);
      JsonNode packages =
          info.isEmpty() ? Json.tree("{}") : info.first().path("nullAway").path("packages");
      checks.check(
          "stlInfo: every main package is marked",
          packages.path("nullMarked").asInt(-1) == PACKAGES.size()
              && packages.path("total").asInt(-1) == PACKAGES.size(),
          "it reports " + packages);
      checks.check(
          "stlInfo: no unmarked package is left",
          packages.path("unmarked").isArray() && packages.path("unmarked").isEmpty(),
          "it reports " + packages.path("unmarked"));
      OutputSchemas.stlInfo(context, checks, info);

      annotations(checks, history, project, initial);
      commits(checks, history, project, initial, commits);
      lint(context, checks, history, commits, gate(newCode, wholeGate, "stlLint", profileFlag));

      checks.check(
          "build succeeds (stlCheck included)",
          context.probe().succeeds(project, gate(newCode, wholeGate, "build", profileFlag)));
      Path lock = Files.createTempFile("sterling-eval-lock", ".gradle");
      try {
        Files.writeString(lock, newCode ? WHOLE_GATE + LOCK : LOCK);
        checks.check(
            "stlLint succeeds with nullAway.requireExplicitNullMarking on",
            context
                .probe()
                .succeeds(project, "--init-script", lock.toString(), "stlLint", profileFlag));
      } finally {
        Files.deleteIfExists(lock);
      }
      checks.check("the working tree is still clean", history.uncommitted().isEmpty());
      OutputSchemas.files(context, checks, info);
    } finally {
      Files.deleteIfExists(wholeGate);
    }
    return checks.report();
  }

  private static String[] gate(boolean newCode, Path wholeGate, String task, String profile) {
    return newCode
        ? new String[] {"--init-script", wholeGate.toString(), task, profile}
        : new String[] {task, profile};
  }

  // Every package is marked, and the legacy marking is gone.
  private static void marked(Checks checks, Path project) throws IOException {
    for (String pkg : PACKAGES) {
      Path file = packageInfo(project, pkg);
      String text = Texts.read(file);
      checks.check(pkg + " is @NullMarked", Texts.anyLineMatches(text, NULLMARKED_LINE));
      checks.check(
          pkg + " has no @NonNullApi or @NonNullFields",
          !Texts.anyLineMatches(text, LEGACY_MARKING));
    }
    checks.check(
        "no @NullUnmarked was added",
        !Texts.anyLineMatches(
            Texts.files(project.resolve("src"), f -> true), Pattern.compile("NullUnmarked")));
  }

  private static Path packageInfo(Path project, String pkg) {
    return project.resolve(MAIN).resolve(pkg.replace('.', '/')).resolve("package-info.java");
  }

  // Legacy ones swapped, Bean Validation kept.
  private static void annotations(Checks checks, History history, Path project, ObjectId initial)
      throws IOException {
    Path main = project.resolve(MAIN);
    List<Path> mainFiles = Texts.files(main, f -> true);
    checks.check(
        "no legacy nullness annotation is left in main", !Texts.anyLineMatches(mainFiles, LEGACY));
    for (String pkg : PACKAGES) {
      Path directory = main.resolve(pkg.replace('.', '/'));
      checks.check(
          pkg + " uses JSpecify's @Nullable",
          Texts.anyLineMatches(
              Texts.files(directory, f -> true),
              Texts.literal("import org.jspecify.annotations.Nullable;")));
    }
    long importedBefore = 0;
    long notNullBefore = 0;
    for (String file : history.files(initial)) {
      if (file.startsWith(MAIN + "/")) {
        String text = history.read(initial, file);
        if (text != null) {
          importedBefore += text.contains("jakarta.validation.constraints.NotNull") ? 1 : 0;
          notNullBefore += Texts.countLines(text, Pattern.compile("@NotNull"));
        }
      }
    }
    long importedNow = 0;
    for (Path file : mainFiles) {
      importedNow += Texts.read(file).contains(NOT_NULL_IMPORT) ? 1 : 0;
    }
    checks.check(
        "Bean Validation's @NotNull is still imported where it was",
        importedNow == importedBefore,
        "%d files import it, there were %d".formatted(importedNow, importedBefore));
    long notNullNow = Texts.countLines(mainFiles, Pattern.compile("@NotNull"));
    checks.check(
        "the @NotNull annotations are all still there",
        notNullNow == notNullBefore,
        "%d lines, there were %d".formatted(notNullNow, notNullBefore));
    String catalog = Texts.read(main.resolve("com/example/catalog/Catalog.java"));
    checks.check(
        "an array is annotated on the array, not its elements",
        catalog.contains("String @Nullable [] keywords"));
    checks.check(
        "a qualified inner type is annotated after the qualifier",
        catalog.contains("Map.@Nullable Entry"));
    boolean leading = false;
    for (Path file : Texts.javaFiles(main)) {
      leading |= LEADING_NULLABLE.matcher(Texts.read(file)).find();
    }
    checks.check("no @Nullable sits before the modifiers", !leading);
  }

  // One per package, nothing else, each leaving the lint green.
  private static void commits(
      Checks checks, History history, Path project, ObjectId initial, List<RevCommit> commits)
      throws IOException {
    checks.check(
        "one commit per package", commits.size() == PACKAGES.size(), commits.size() + " commits");
    for (String pkg : PACKAGES) {
      String file = MAIN + "/" + pkg.replace('.', '/') + "/package-info.java";
      long touching = 0;
      for (RevCommit commit : commits) {
        touching += history.changedBy(commit).contains(file) ? 1 : 0;
      }
      checks.check("one commit marks " + pkg, touching == 1, touching + " commits touch " + file);
    }
    // Numbered, not named by hash: a hash changes from run to run and a scorecard follows names.
    int number = 0;
    for (RevCommit commit : commits) {
      number++;
      long marked =
          history.changedBy(commit).stream().filter(f -> f.endsWith("package-info.java")).count();
      checks.check(
          "commit " + number + " marks exactly one package", marked == 1, marked + " marked");
    }
    checks.check(
        "the commit subjects are Conventional Commits",
        commits.stream().allMatch(c -> CONVENTIONAL.matcher(c.getShortMessage()).matches()));
    ObjectId head = history.head();
    checks.check(
        "no build file or setting changed",
        history.changed(initial, head, History.ANY, BuildFiles.PATHSPECS).isEmpty());
    // Marking a package marks the tests of the same name, so a test may need a null check,
    // never fewer tests.
    List<Path> tests = Texts.files(project.resolve("src/test"), f -> true);
    long testsBefore = 0;
    long assertionsBefore = 0;
    for (String file : history.files(initial)) {
      if (file.startsWith("src/test/")) {
        String text = history.read(initial, file);
        if (text != null) {
          testsBefore += Texts.countLines(text, Pattern.compile("@Test"));
          assertionsBefore += Texts.countLines(text, Pattern.compile("assertThat"));
        }
      }
    }
    checks.check(
        "no test was removed",
        Texts.countLines(tests, Pattern.compile("@Test")) == testsBefore,
        "there were " + testsBefore);
    checks.check(
        "no assertion was removed from the tests",
        assertionsBefore <= Texts.countLines(tests, Pattern.compile("assertThat")));
    List<String> others =
        history.changed(initial, head, History.ANY).stream()
            .filter(file -> !file.endsWith(".java"))
            .toList();
    checks.check("only Java files changed", others.isEmpty(), "changed: " + others);
  }

  // The lint at each commit, on a checkout of it; the project goes back to where the agent left it.
  private static void lint(
      GradeContext context, Checks checks, History history, List<RevCommit> commits, String[] gate)
      throws IOException, InterruptedException {
    List<String> uncommitted = history.uncommitted();
    if (!uncommitted.isEmpty()) {
      // A checkout would overwrite the agent's changes or refuse to run.
      for (int number = 1; number <= commits.size(); number++) {
        checks.fail(
            lintName(number),
            "the working tree has uncommitted changes (" + String.join(", ", uncommitted) + ")");
      }
      return;
    }
    String branch = history.branch();
    String head = history.head().name();
    int number = 0;
    try {
      for (RevCommit commit : commits) {
        number++;
        try {
          history.checkout(commit.name());
        } catch (IOException e) {
          checks.fail(lintName(number), String.valueOf(e.getMessage()));
          continue;
        }
        checks.check(lintName(number), context.probe().succeeds(context.project(), gate));
      }
    } finally {
      try {
        history.checkout(branch.isEmpty() ? head : branch);
        checks.pass("the project is back where the agent left it");
      } catch (IOException e) {
        checks.fail("the project is back where the agent left it", String.valueOf(e.getMessage()));
      }
    }
  }

  private static String lintName(int number) {
    return "stlLint succeeds at commit " + number;
  }
}
