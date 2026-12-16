package dev.balakmran.sterling;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

/**
 * The skills' Outcomes.java runs the wrapper only with Sterling's tasks and a few flags: no
 * argument it lets through can run other code, such as an init script, a system property or another
 * task. Its copies are identical (AgentPluginTest), so one is tested.
 */
class OutcomesAllowlistPropertyTest {
  private static final Class<?> OUTCOMES = Scripts.load("upgrade", "Outcomes.java", "Outcomes");

  private static final Set<String> FLAGS =
      Set.of(
          "--json",
          "--continue",
          "-q",
          "-Psterling.profile=lenient",
          "-Psterling.profile=standard",
          "-Psterling.profile=strict");
  private static final List<String> TASKS =
      List.of(
          "stlFmt",
          "stlFix",
          "stlFmtCheck",
          "stlLint",
          "stlBugs",
          "stlBugsBaseline",
          "stlCov",
          "stlCheck",
          "stlInfo",
          "stlSec",
          "stlSecBaseline",
          "compileJava",
          "compileTestJava",
          "test",
          "jacocoTestReport");
  private static final Set<String> OTHER_TASKS =
      Set.of("compileJava", "compileTestJava", "test", "jacocoTestReport");
  // Gradle reads a project path's names as given; nothing here can start an option or a word.
  private static final Pattern MODULE = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]*");

  private static boolean allowed(String arg) {
    return (Boolean) Scripts.call(OUTCOMES, "allowed", null, arg);
  }

  @Property(tries = 5000)
  void anAllowedArgumentIsAFlagOrATaskInAPlainPath(@ForAll("arguments") String arg) {
    if (!allowed(arg)) {
      return;
    }
    if (arg.startsWith("-")) {
      assertThat(FLAGS).contains(arg);
      return;
    }
    String[] names = arg.split(":", -1);
    String task = names[names.length - 1];
    if (names.length == 1) {
      assertThat(TASKS).contains(task);
      return;
    }
    assertThat(names[0]).describedAs("a path from the root").isEmpty();
    for (int i = 1; i < names.length - 1; i++) {
      assertThat(names[i]).matches(MODULE);
    }
    assertThat(task.matches("stl[A-Za-z0-9]*") || OTHER_TASKS.contains(task))
        .describedAs(arg)
        .isTrue();
  }

  @Property(tries = 1000)
  void everyTaskInAnyModuleIsAllowed(
      @ForAll("modules") List<String> modules, @ForAll("tasks") String task) {
    assertThat(allowed(":" + String.join(":", modules) + ":" + task)).isTrue();
  }

  @Property(tries = 3000)
  void anotherCharacterAnywhereIsRejected(
      @ForAll("allowed") String arg,
      @ForAll("hostile") char character,
      @ForAll @IntRange(max = 100) int at) {
    int index = at % (arg.length() + 1);
    String changed = arg.substring(0, index) + character + arg.substring(index);

    assertThat(allowed(changed)).describedAs(changed).isFalse();
  }

  @Example
  void aModuleNameStartsWithALetterADigitOrAnUnderscoreAndATaskNameIsAWord() {
    assertThat(allowed(":app:stlCheck")).isTrue();
    assertThat(allowed(":a.b-c_d:lib2:test")).isTrue();
    assertThat(allowed(":_x:compileJava")).isTrue();
    for (String arg :
        List.of(
            ":..:test",
            ":-x:test",
            ":.a:stlCheck",
            "::test",
            ":a::test",
            ":test",
            ":a:stl--init-script",
            ":a:stl.x")) {
      assertThat(allowed(arg)).describedAs(arg).isFalse();
    }
  }

  @Provide
  Arbitrary<String> arguments() {
    return Arbitraries.oneOf(
        Arbitraries.strings().ofMaxLength(30),
        Arbitraries.strings().withChars(":-.=_ stlChekPsrigofa/;$").ofMaxLength(25),
        allowed().map(arg -> arg + "x"),
        Combinators.combine(allowed(), Arbitraries.of("", "-", ".", ":", "=", "_"))
            .as((arg, suffix) -> suffix + arg));
  }

  @Provide
  Arbitrary<String> allowed() {
    return Arbitraries.oneOf(
        Arbitraries.of(TASKS),
        Arbitraries.of(FLAGS),
        Combinators.combine(modules(), tasks())
            .as((modules, task) -> ":" + String.join(":", modules) + ":" + task));
  }

  @Provide
  Arbitrary<List<String>> modules() {
    Arbitrary<Character> first = Arbitraries.chars().alpha().numeric().with('_');
    Arbitrary<String> rest =
        Arbitraries.strings().alpha().numeric().withChars("_.-").ofMaxLength(8);
    return Combinators.combine(first, rest).as((c, s) -> c + s).list().ofMinSize(1).ofMaxSize(4);
  }

  @Provide
  Arbitrary<String> tasks() {
    return Arbitraries.oneOf(
        Arbitraries.of(TASKS),
        Arbitraries.strings().alpha().numeric().ofMaxLength(8).map("stl"::concat));
  }

  // Anything but the letters, digits and _ . - : of a task path.
  @Provide
  Arbitrary<Character> hostile() {
    return Arbitraries.oneOf(
        Arbitraries.of(
            ' ',
            '\t',
            '\n',
            '\r',
            '\0',
            ';',
            '&',
            '|',
            '$',
            '`',
            '\'',
            '"',
            '\\',
            '/',
            '*',
            '?',
            '!',
            '#',
            '~',
            '<',
            '>',
            '(',
            ')',
            '{',
            '}',
            '[',
            ']',
            ',',
            '=',
            '+',
            '@',
            '%',
            '^',
            'é',
            (char) 0x202e,
            (char) 0x00a0,
            (char) 0xff1a),
        Arbitraries.chars().range('\u0000', '\u001f'));
  }
}
