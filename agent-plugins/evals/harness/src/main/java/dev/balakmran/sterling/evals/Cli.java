package dev.balakmran.sterling.evals;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Parses the command line and rejects what can't be run. */
public final class Cli {
  /** The usage text. */
  public static final String USAGE =
      """
      Usage: evals run <agent> <skill> <fixture> [--style google|aosp]
                       [--profile lenient|standard|strict] [--published] [--sterling-version V]
                       [--model M] [--keep] [--prepare-only] [--trials N] [--out DIR]
                       [--audit-permissions] [--repo DIR]
             evals tier1 [claude|copilot|codex] [--probe NAME]... [--published]
                       [--sterling-version V] [--model M] [--keep] [--trials N] [--out DIR]
                       [--audit-permissions] [--repo DIR]
             evals routing [claude|copilot|codex] [--case NAME]... [--published]
                       [--sterling-version V] [--model M] [--keep] [--trials N] [--out DIR]
                       [--repo DIR]
             evals verify <work directory> [--repo DIR]
             evals compare <baseline summary.json> <current summary.json>
        agent      claude | copilot | codex (defaults to claude in tier1 and routing)
        skill      adopt | fix-findings | fix-cves | upgrade | conventions | null-mark-packages
        fixture    a directory name under fixtures/, such as brownfield-service or
                   unsupported/gradle-8, or the path of any project directory
        --probe    tier1 probe name (repeatable; default: all)
        --case     routing case name (repeatable; default: all)

      --profile sets sterling.profile in the project, for fix-findings, fix-cves and
      null-mark-packages; without it the fixture's own profile applies.
      By default the run simulates the release: Sterling is published to a throwaway repository at
      --sterling-version (default: version.txt's). --published uses the plugin as it is.
      --prepare-only sets the project up and prints how to run it, so another harness can play the
      agent; `evals verify` then grades it.
      --trials runs N times in turn; --out says where the scorecards go.
      --audit-permissions leaves blanket shell permission off, so a skill's own pre-approval of its
      scripts is what lets them run; only claude reads that (allowed-tools), so it is for claude.
      Exit codes: 0 pass, 1 fail, 2 usage, 3 environment blocked (and nothing else failed).
      """
          .stripIndent();

  private Cli() {}

  /**
   * Parses a command line.
   *
   * @param args the arguments after the program's name
   * @return the command
   * @throws UsageException if the command line is wrong
   */
  public static Command parse(List<String> args) {
    if (args.isEmpty() || args.get(0).equals("--help") || args.get(0).equals("-h")) {
      return new Command.Help();
    }
    Deque<String> rest = new ArrayDeque<>(args.subList(1, args.size()));
    return switch (args.get(0)) {
      case "run" -> parseRun(rest);
      case "tier1" -> parseTier1(rest);
      case "routing" -> parseRouting(rest);
      case "verify" -> parseVerify(rest);
      case "compare" -> parseCompare(rest);
      default -> throw new UsageException("Unknown command '" + args.get(0) + "'.");
    };
  }

  private static Command parseVerify(Deque<String> rest) {
    @Nullable Path repo = null;
    @Nullable String work = null;
    while (!rest.isEmpty()) {
      String arg = rest.removeFirst();
      if (arg.equals("--repo")) {
        repo = Path.of(value(arg, rest));
      } else if (arg.startsWith("--") || work != null) {
        throw new UsageException("Unexpected '" + arg + "'.");
      } else {
        work = arg;
      }
    }
    if (work == null) {
      throw new UsageException("verify needs a work directory.");
    }
    return new Command.Verify(Path.of(work), repo);
  }

  private static Command parseCompare(Deque<String> rest) {
    if (rest.size() != 2 || rest.stream().anyMatch(arg -> arg.startsWith("--"))) {
      throw new UsageException("compare needs a baseline and a current summary.json.");
    }
    return new Command.Compare(Path.of(rest.removeFirst()), Path.of(rest.removeFirst()));
  }

  private static Command parseRun(Deque<String> rest) {
    if (rest.size() < 3) {
      throw new UsageException("run needs an agent, a skill and a fixture.");
    }
    String agent = rest.removeFirst();
    String skill = rest.removeFirst();
    String fixture = rest.removeFirst();
    String style = "google";
    @Nullable String profile = null;
    boolean published = false;
    @Nullable String version = null;
    @Nullable String model = null;
    boolean keep = false;
    boolean prepareOnly = false;
    int trials = 1;
    @Nullable Path out = null;
    boolean audit = false;
    @Nullable Path repo = null;
    while (!rest.isEmpty()) {
      String option = rest.removeFirst();
      switch (option) {
        case "--style" -> style = value(option, rest).toLowerCase(Locale.ROOT);
        case "--profile" -> profile = value(option, rest).toLowerCase(Locale.ROOT);
        case "--published" -> published = true;
        case "--sterling-version" -> version = value(option, rest);
        case "--model" -> model = value(option, rest);
        case "--keep" -> keep = true;
        case "--prepare-only" -> {
          prepareOnly = true;
          keep = true;
        }
        case "--trials" -> trials = positive(option, value(option, rest));
        case "--out" -> out = Path.of(value(option, rest));
        case "--audit-permissions" -> audit = true;
        case "--repo" -> repo = Path.of(value(option, rest));
        default -> throw new UsageException("Unknown option '" + option + "'.");
      }
    }
    validate(agent, skill, fixture, style, profile, audit, prepareOnly);
    return new Command.Run(
        new RunOptions(
            agent,
            skill,
            fixture,
            style,
            profile,
            published,
            version,
            model,
            keep,
            prepareOnly,
            trials,
            out,
            audit,
            repo));
  }

  private static Command parseTier1(Deque<String> rest) {
    String agent =
        !rest.isEmpty() && !rest.peekFirst().startsWith("--") ? rest.removeFirst() : "claude";
    Set<Tier1Probe> selected = new LinkedHashSet<>();
    boolean published = false;
    @Nullable String version = null;
    @Nullable String model = null;
    boolean keep = false;
    int trials = 1;
    @Nullable Path out = null;
    boolean audit = false;
    @Nullable Path repo = null;
    while (!rest.isEmpty()) {
      String option = rest.removeFirst();
      switch (option) {
        case "--probe" -> {
          String id = value(option, rest);
          selected.add(
              Tier1Probe.fromId(id)
                  .orElseThrow(() ->
                      new UsageException(
                          "Unknown probe '"
                              + id
                              + "'. Valid probes: "
                              + String.join(", ", Tier1Probe.ids())
                              + ".")));
        }
        case "--published" -> published = true;
        case "--sterling-version" -> version = value(option, rest);
        case "--model" -> model = value(option, rest);
        case "--keep" -> keep = true;
        case "--trials" -> trials = positive(option, value(option, rest));
        case "--out" -> out = Path.of(value(option, rest));
        case "--audit-permissions" -> audit = true;
        case "--repo" -> repo = Path.of(value(option, rest));
        default -> throw new UsageException("Unknown option '" + option + "'.");
      }
    }
    validateAgentAndAudit(agent, audit, false);
    List<Tier1Probe> probes =
        selected.isEmpty() ? List.of(Tier1Probe.values()) : new ArrayList<>(selected);
    return new Command.Tier1(
        new Tier1Options(agent, probes, published, version, model, keep, trials, out, audit, repo));
  }

  private static Command parseRouting(Deque<String> rest) {
    String agent =
        !rest.isEmpty() && !rest.peekFirst().startsWith("--") ? rest.removeFirst() : "claude";
    Set<RoutingCase> selected = new LinkedHashSet<>();
    boolean published = false;
    @Nullable String version = null;
    @Nullable String model = null;
    boolean keep = false;
    int trials = 1;
    @Nullable Path out = null;
    @Nullable Path repo = null;
    while (!rest.isEmpty()) {
      String option = rest.removeFirst();
      switch (option) {
        case "--case" -> {
          String id = value(option, rest);
          selected.add(
              RoutingCase.fromId(id)
                  .orElseThrow(() ->
                      new UsageException(
                          "Unknown routing case '"
                              + id
                              + "'. Valid cases: "
                              + String.join(", ", RoutingCase.ids())
                              + ".")));
        }
        case "--published" -> published = true;
        case "--sterling-version" -> version = value(option, rest);
        case "--model" -> model = value(option, rest);
        case "--keep" -> keep = true;
        case "--trials" -> trials = positive(option, value(option, rest));
        case "--out" -> out = Path.of(value(option, rest));
        case "--repo" -> repo = Path.of(value(option, rest));
        default -> throw new UsageException("Unknown option '" + option + "'.");
      }
    }
    validateAgentAndAudit(agent, false, false);
    List<RoutingCase> cases =
        selected.isEmpty() ? List.of(RoutingCase.values()) : new ArrayList<>(selected);
    return new Command.Routing(
        new RoutingOptions(agent, cases, published, version, model, keep, trials, out, repo));
  }

  private static void validate(
      String agent,
      String skill,
      String fixture,
      String style,
      @Nullable String profile,
      boolean audit,
      boolean prepareOnly) {
    validateAgentAndAudit(agent, audit, prepareOnly);
    if (!Skills.ALL.contains(skill)) {
      throw new UsageException("Unknown skill '" + skill + "'.");
    }
    if (!List.of("google", "aosp").contains(style)) {
      throw new UsageException("--style is google or aosp.");
    }
    if (profile != null) {
      if (!List.of("lenient", "standard", "strict").contains(profile)) {
        throw new UsageException("--profile is lenient, standard or strict.");
      }
      if (!Skills.PROFILED.contains(skill)) {
        throw new UsageException("--profile is for fix-findings, fix-cves and null-mark-packages.");
      }
      if (profile.equals("lenient") && fixture.equals("findings-new-code")) {
        throw new UsageException(
            "coverage is off at LENIENT, so findings-new-code has nothing to fix.");
      }
    }
  }

  private static void validateAgentAndAudit(String agent, boolean audit, boolean prepareOnly) {
    if (!List.of("claude", "copilot", "codex").contains(agent)) {
      throw new UsageException("Unknown agent '" + agent + "'.");
    }
    if (audit && !prepareOnly && !agent.equals("claude")) {
      throw new UsageException(
          "--audit-permissions is for claude: "
              + (agent.equals("copilot")
                  ? "Copilot CLI doesn't read a skill's allowed-tools, so it would deny every"
                      + " skill script."
                  : "Codex CLI has no per-skill pre-approval, only a sandbox, so there is nothing"
                      + " to audit."));
    }
  }

  private static String value(String option, Deque<String> rest) {
    if (rest.isEmpty()) {
      throw new UsageException(option + " needs a value.");
    }
    return rest.removeFirst();
  }

  private static int positive(String option, String text) {
    try {
      int number = Integer.parseInt(text);
      if (number >= 1) {
        return number;
      }
    } catch (NumberFormatException e) {
      // Falls through to the message.
    }
    throw new UsageException(option + " is a whole number of at least 1.");
  }
}
