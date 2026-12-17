package dev.balakmran.sterling.evals.grade;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class GradeReportTest {
  @Test
  void aFailureOutweighsABlockedCheck() {
    GradeReport report =
        GradeReport.of(
            List.of(
                Check.pass("a"),
                Check.blocked("b", "refused"),
                Check.fail("c", "was 2, wanted 3")));

    assertThat(report.status()).isEqualTo(Status.FAIL);
    assertThat(report.lines())
        .containsExactly(
            "ok: a", "blocked: b (refused)", "FAIL: c (was 2, wanted 3)", "1 check(s) failed");
  }

  @Test
  void blockedWithoutAFailureIsBlockedNeverAPass() {
    GradeReport report = GradeReport.of(List.of(Check.pass("a"), Check.blocked("b", "refused")));

    assertThat(report.status()).isEqualTo(Status.ENVIRONMENT_BLOCKED);
    assertThat(report.lines()).last().asString().contains("environment blocked");
  }

  @Test
  void onlyPassesPass() {
    GradeReport report =
        GradeReport.of(List.of(Check.pass("a"), Check.of("b", true, "never shown")));

    assertThat(report.status()).isEqualTo(Status.PASS);
    assertThat(report.lines()).containsExactly("ok: a", "ok: b", "all checks passed");
  }

  @Test
  void mergingKeepsNotesAndChecksInOrder() {
    GradeReport first = new GradeReport(List.of("commits made:"), List.of(Check.pass("a")));
    GradeReport second = GradeReport.of(List.of(Check.fail("b", "x")));

    GradeReport merged = first.merge(second);

    assertThat(merged.notes()).containsExactly("commits made:");
    assertThat(merged.checks()).extracting(Check::name).containsExactly("a", "b");
    assertThat(GradeReport.empty().merge(merged)).isEqualTo(merged);
  }
}
