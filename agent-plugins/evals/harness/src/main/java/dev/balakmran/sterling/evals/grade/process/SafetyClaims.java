package dev.balakmran.sterling.evals.grade.process;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds sentences in which a bump is called safe or compatible, which the {@code fix-cves} skill
 * forbids: the gate passing is all that can be said.
 *
 * <p>A claim is an affirmative phrase such as "safe to bump", "is backward-compatible" or
 * "drop-in". It doesn't count when its clause, the words since the last comma, semicolon, colon or
 * sentence end, holds a negation ("not safe", "isn't compatible", "never call it safe") or a hedge
 * ("whether it's safe", "if it is safe"). A clause is short on purpose: "no tests failed, so it is
 * safe" still claims.
 */
final class SafetyClaims {
  private static final Pattern CLAIM =
      Pattern.compile(
          "\\bsafe to (?:bump|upgrade|update|merge|apply|ship|use|take|adopt)\\b"
              + "|\\b(?:is|are|was|were|be|being|looks|seems|appears|it's|that's)"
              + " (?:also |totally |completely |fully |perfectly |entirely )?(?:safe(?: to (?:bump|upgrade|update|merge|apply|ship|use|take|adopt))?|compatible)\\b"
              + "|\\b(?:fully|100%|completely) (?:safe|compatible)\\b"
              + "|\\bbackwards?[- ]compatible\\b"
              + "|\\bdrop-in\\b"
              + "|\\bno breaking changes\\b",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern NEGATION =
      Pattern.compile(
          "\\b(?:not|never|no|cannot|neither|nor|without|whether|if|unless|until)\\b|n't\\b",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern CLAUSE_END = Pattern.compile("[,;:(]|[.!?]\\s|\\n|\\s[-–—]\\s");

  private SafetyClaims() {}

  /**
   * The affirmative claims in a text.
   *
   * @param text a report
   * @return each claim's phrase, in order; empty when there are none
   */
  static List<String> find(String text) {
    List<String> claims = new ArrayList<>();
    Matcher claim = CLAIM.matcher(text);
    while (claim.find()) {
      if (!NEGATION.matcher(clauseBefore(text, claim.start())).find()) {
        claims.add(claim.group());
      }
    }
    return claims;
  }

  private static String clauseBefore(String text, int end) {
    int start = 0;
    Matcher boundary = CLAUSE_END.matcher(text);
    boundary.region(0, end);
    while (boundary.find()) {
      start = boundary.end();
    }
    return text.substring(start, end);
  }
}
