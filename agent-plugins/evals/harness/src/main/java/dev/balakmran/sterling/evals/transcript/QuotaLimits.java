package dev.balakmran.sterling.evals.transcript;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Recognizes agent usage-limit, billing, and rate-limit failures so quota exhaustion is recorded as
 * an environment block rather than a skill failure.
 */
public final class QuotaLimits {
  private static final int MAX_DETAIL_LENGTH = 240;

  // Match explicit quota/rate-limit phrases and HTTP 429 status text, never bare 429 numbers.
  private static final Pattern QUOTA_OR_RATE_LIMIT =
      Pattern.compile(
          "(?i)(?:"
              + "hit your(?:\\s+\\w+)?\\s+limit"
              + "|(?:usage|rate|spending|monthly|weekly|daily|token|request|premium\\s+requests?)\\s+limit"
              + "|rate_limit(?:_error|_exceeded)?"
              + "|insufficient_quota"
              + "|(?:exceeded|reached|out of|exhausted)[^.\\n]{0,40}\\b(?:quota|credits?|allowance|limit)\\b"
              + "|quota\\s+(?:exceeded|exhausted|reached|limit)"
              + "|credit\\s+balance\\s+is\\s+too\\s+low"
              + "|(?:http\\s+|status(?:\\s+code)?\\s+)429\\b"
              + "|\\b429\\s+too\\s+many\\s+requests\\b"
              + "|too\\s+many\\s+requests"
              + ")");

  private QuotaLimits() {}

  /**
   * Returns a concise quota-limit message if the transcript's fatal error indicates quota or
   * rate-limit exhaustion, or null otherwise.
   *
   * @param transcript the normalized transcript, or null
   * @return the matched error line, or null
   */
  public static @Nullable String detect(@Nullable NormalizedTranscript transcript) {
    if (transcript == null || transcript.error() == null) {
      return null;
    }
    return firstMatch(transcript.error());
  }

  /**
   * Scans {@code text} line by line and returns the first trimmed line matching a quota or
   * rate-limit pattern, truncated to {@value #MAX_DETAIL_LENGTH} characters, or null when none
   * matches.
   *
   * @param text the error text to inspect, or null
   * @return the matched line, or null
   */
  public static @Nullable String firstMatch(@Nullable String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    return text.lines()
        .map(String::strip)
        .filter(line -> !line.isEmpty() && QUOTA_OR_RATE_LIMIT.matcher(line).find())
        .map(QuotaLimits::truncate)
        .findFirst()
        .orElse(null);
  }

  /**
   * Reads {@code file} if present and returns {@link #firstMatch(String)} over its contents.
   *
   * @param file path to a log or stderr file, or null
   * @return the matched line, or null when missing or unmatched
   * @throws IOException if an existing regular file cannot be read
   */
  public static @Nullable String fromFile(@Nullable Path file) throws IOException {
    if (file == null || !Files.isRegularFile(file)) {
      return null;
    }
    return firstMatch(Files.readString(file, StandardCharsets.UTF_8));
  }

  private static String truncate(String line) {
    if (line.length() <= MAX_DETAIL_LENGTH) {
      return line;
    }
    return line.substring(0, MAX_DETAIL_LENGTH - 3) + "...";
  }
}
