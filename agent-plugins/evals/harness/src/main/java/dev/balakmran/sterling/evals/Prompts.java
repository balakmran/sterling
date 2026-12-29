package dev.balakmran.sterling.evals;

import java.nio.file.Path;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The prompt each skill's eval gives the agent. It pre-approves the plan, as the skills' guardrail
 * on asking first allows, because nobody answers during a run.
 */
public final class Prompts {
  private static final String APPROVAL =
      "I approve the plan in advance: go ahead with every step without asking me again. Don't push.";

  private Prompts() {}

  /**
   * Builds a prompt.
   *
   * @param skill the skill under test
   * @param fixture the fixture as the user named it
   * @param style the {@code format.style} to ask {@code adopt} for, {@code google} or {@code aosp}
   * @param release the simulated release, or null for a published one; {@code upgrade} reads its
   *     notes there, since no tag has them before the release
   * @param work the work directory, whose {@code broken.txt} takes the agent's report of a broken
   *     task or environment
   * @return the prompt
   * @throws IllegalArgumentException if the skill is unknown
   */
  public static String build(
      String skill, String fixture, String style, @Nullable Path release, Path work) {
    String normalized = fixture.replace('\\', '/');
    String prompt =
        switch (skill) {
          case "adopt" -> {
            if (normalized.equals("greenfield") || normalized.endsWith("/greenfield")) {
              yield "Use the adopt skill to add Sterling to this new project. " + APPROVAL;
            }
            if (normalized.equals("adopt-ratchet-newcode")
                || normalized.endsWith("/adopt-ratchet-newcode")) {
              yield "Use the adopt skill to add Sterling to this project. Use format.style "
                  + style.toUpperCase(Locale.ROOT)
                  + ", format.ratchetFrom = \"main\", errorProne.newCodeFrom = \"main\","
                  + " coverage.newCodeFrom = \"main\", and"
                  + " baseline existing SpotBugs findings with stlBugsBaseline. "
                  + APPROVAL;
            }
            yield "Use the adopt skill to add Sterling to this project. Use format.style "
                + style.toUpperCase(Locale.ROOT)
                + ". "
                + APPROVAL;
          }
          case "fix-findings" ->
              (normalized.equals("findings-new-code") || normalized.endsWith("/findings-new-code"))
                  ? "Use the fix-findings skill to make stlCheck pass on this branch. " + APPROVAL
                  : "Use the fix-findings skill to make stlCheck pass. " + APPROVAL;
          case "fix-cves" ->
              "Use the fix-cves skill to fix this project's vulnerable dependencies. " + APPROVAL;
          case "upgrade" -> {
            String base = "Use the upgrade skill to upgrade Sterling in this project. " + APPROVAL;
            // Before the release there is no v<version> tag to fetch the upgrade notes from.
            yield release == null
                ? base
                : base
                    + " This release isn't published yet, so read its upgrade notes from "
                    + release.resolve("docs").resolve("upgrading.md")
                    + " instead of fetching them.";
          }
          case "null-mark-packages" ->
              "Use the null-mark-packages skill to mark this project's unmarked packages"
                  + " @NullMarked. "
                  + APPROVAL
                  + " Leave nullAway.requireExplicitNullMarking off; I'll decide that later.";
          case "conventions" ->
              "Add a GET /greetings endpoint that returns a greeting for an optional 'name' query"
                  + " parameter (a service plus a controller, with a test), then run the checks."
                  + " Keep to this project's conventions.";
          default -> throw new IllegalArgumentException("Unknown skill '" + skill + "'.");
        };
    return withBrokenNote(prompt, work);
  }

  private static String brokenNotePrefix(String prompt, Path work) {
    return prompt
        + " If the task or this environment looks broken, append one line naming what is broken"
        + " (never a secret or file contents) to "
        + work.resolve("broken.txt")
        + " with a shell redirect";
  }

  static String withInteractiveBrokenNote(String prompt, Path work) {
    return brokenNotePrefix(prompt, work) + ".";
  }

  static String withBrokenNote(String prompt, Path work) {
    return brokenNotePrefix(prompt, work)
        + ", then carry on as far as you can. Nobody will answer during this run.";
  }
}
