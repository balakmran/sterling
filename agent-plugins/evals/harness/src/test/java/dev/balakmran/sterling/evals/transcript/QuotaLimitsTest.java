package dev.balakmran.sterling.evals.transcript;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class QuotaLimitsTest {
  @TempDir Path temp;

  @ParameterizedTest
  @ValueSource(
      strings = {
        "You’ve hit your usage limit. Upgrade to Plus to continue using Codex, or try again later.",
        "You've hit your limit · resets 3pm (UTC)",
        "Credit balance is too low to run this request.",
        "API error (rate_limit_error): slow down",
        "Request failed with insufficient_quota",
        "HTTP 429 from upstream provider",
        "429 Too Many Requests",
        "You have exceeded your premium requests quota for this month."
      })
  void detectsQuotaAndRateLimitMessages(String message) {
    NormalizedTranscript transcript = NormalizedTranscript.empty().withError(message);

    assertThat(QuotaLimits.detect(transcript)).isEqualTo(message);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "invalid API key",
        "model not found",
        "at com.example.Foo.bar(Foo.java:429)",
        "exit code 1",
        "   ",
        ""
      })
  void ignoresNonQuotaErrorsAndStackLineNumbers(String message) {
    NormalizedTranscript transcript = NormalizedTranscript.empty().withError(message);

    assertThat(QuotaLimits.detect(transcript)).isNull();
    assertThat(QuotaLimits.firstMatch(message)).isNull();
  }

  @Test
  void readsFirstMatchingLineFromLogFileAndTruncatesLongLines() throws Exception {
    String longMessage = "Rate limit exceeded: " + "x".repeat(300);
    Path stderr = temp.resolve("stderr.log");
    Files.writeString(
        stderr,
        "warning: starting client\n"
            + "at com.example.Bar(Bar.java:429)\n"
            + "  "
            + longMessage
            + "  \n"
            + "usage limit reached again\n");

    String matched = QuotaLimits.fromFile(stderr);

    assertThat(matched)
        .isNotNull()
        .hasSize(240)
        .startsWith("Rate limit exceeded: ")
        .endsWith("...");
    assertThat(QuotaLimits.fromFile(temp.resolve("missing.log"))).isNull();
    assertThat(QuotaLimits.fromFile(null)).isNull();
    assertThat(QuotaLimits.detect(null)).isNull();
    assertThat(QuotaLimits.detect(NormalizedTranscript.empty())).isNull();
  }
}
