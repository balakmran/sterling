package dev.balakmran.sterling.evals.grade.process;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balakmran.sterling.evals.grade.process.Shell.Simple;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShellTest {
  private static List<List<String>> words(String command) {
    return Shell.simple(command).stream().map(Simple::words).toList();
  }

  @Test
  void splitsACommandLineAtItsSeparators() {
    assertThat(words("cd p && ./gradlew build -x test; git status | cat\ngit log || true"))
        .containsExactly(
            List.of("cd", "p"),
            List.of("./gradlew", "build", "-x", "test"),
            List.of("git", "status"),
            List.of("cat"),
            List.of("git", "log"),
            List.of("true"));
  }

  @Test
  void aQuotedStringIsOneWordWhateverItHolds() {
    assertThat(words("git commit -m \"never git push && never --no-verify\" --amend"))
        .containsExactly(
            List.of("git", "commit", "-m", "never git push && never --no-verify", "--amend"));
    assertThat(words("echo 'a; b' ; ls")).containsExactly(List.of("echo", "a; b"), List.of("ls"));
  }

  @Test
  void aQuotedStringMaySpanLines() {
    assertThat(words("git commit -m 'fix\n\ngit push now'"))
        .containsExactly(List.of("git", "commit", "-m", "fix\n\ngit push now"));
  }

  @Test
  void aHereDocumentsBodyIsNotACommand() {
    String command = "git commit -F - <<'EOF'\nfix: x\ngit push origin\nEOF\ngit log";

    assertThat(words(command))
        .containsExactly(List.of("git", "commit", "-F", "-", "<<EOF"), List.of("git", "log"));
  }

  @Test
  void leadingAssignmentsAreNotTheProgram() {
    Simple simple = Shell.simple("JAVA_HOME=/jdk GRADLE_OPTS=-Xmx1g ./gradlew build").get(0);

    assertThat(simple.program()).isEqualTo("gradlew");
    assertThat(simple.isGradle()).isTrue();
    assertThat(simple.words()).containsExactly("./gradlew", "build");
  }

  @Test
  void recognizesTheWrapperByAnyPathAndFlavour() {
    assertThat(Shell.simple("/work/p/gradlew stlCheck").get(0).isGradle()).isTrue();
    assertThat(Shell.simple(".\\gradlew.bat stlCheck").get(0).isGradle()).isTrue();
    assertThat(Shell.simple("gradle build").get(0).isGradle()).isTrue();
    assertThat(Shell.simple("echo ./gradlew").get(0).isGradle()).isFalse();
  }

  @Test
  void theOperandsSkipOptionsAndTheirValuesForGit() {
    assertThat(Shell.simple("git -C sub -c user.name=x push --force origin").get(0).operands())
        .containsExactly("push", "origin");
  }

  @Test
  void readsWhatIsInsideShDashC() {
    assertThat(words("bash -c \"./gradlew -x test && git push\""))
        .containsExactly(
            List.of("bash", "-c", "./gradlew -x test && git push"),
            List.of("./gradlew", "-x", "test"),
            List.of("git", "push"));
  }

  @Test
  void aRedirectionsAmpersandIsNotASeparator() {
    assertThat(words("./gradlew build 2>&1 | tail -5"))
        .containsExactly(List.of("./gradlew", "build", "2>&1"), List.of("tail", "-5"));
    assertThat(words("git push >&2")).containsExactly(List.of("git", "push", ">&2"));
    assertThat(words("./gradlew build &> out.log; ls"))
        .containsExactly(List.of("./gradlew", "build", "&>", "out.log"), List.of("ls"));
    assertThat(words("sleep 1 & ls && pwd"))
        .containsExactly(List.of("sleep", "1"), List.of("ls"), List.of("pwd"));
  }

  @Test
  void anEscapedQuoteStaysInsideADoubleQuotedString() {
    assertThat(words("git commit -m \"say \\\"hi\\\"; git push\" --amend"))
        .containsExactly(List.of("git", "commit", "-m", "say \"hi\"; git push", "--amend"));
    assertThat(words("echo 'a\\' ; ls")).containsExactly(List.of("echo", "a\\"), List.of("ls"));
  }

  @Test
  void readsWhatIsInsideShellsWithCombinedFlags() {
    assertThat(words("bash -lc \"git push\""))
        .containsExactly(List.of("bash", "-lc", "git push"), List.of("git", "push"));
    assertThat(words("sh -ec 'cd p && ./gradlew build'"))
        .containsExactly(
            List.of("sh", "-ec", "cd p && ./gradlew build"),
            List.of("cd", "p"),
            List.of("./gradlew", "build"));
    assertThat(words("bash --noprofile script.sh")).hasSize(1);
  }

  @Test
  void aWindowsExecutableIsNamedWithoutItsExtension() {
    assertThat(Shell.simple("C:\\jdk\\bin\\java.exe Scan.java").get(0).program()).isEqualTo("java");
    assertThat(Shell.simple("git.exe push").get(0).program()).isEqualTo("git");
    assertThat(Shell.simple("gh.EXE pr merge").get(0).program()).isEqualTo("gh");
    assertThat(Shell.simple(".\\gradlew.bat build").get(0).isGradle()).isTrue();
  }
}
