package ca.bc.gov.nrs.results.api.opening.activity.list;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The deterministic replacements for the undefined legacy 315 orders (Act315Sort ruling). */
class Act315SortTest {

  static Act315Row row(long id, String ind, String start, String completion, String planned) {
    return new Act315Row(ind, id, "PL", "", "", "", start, completion, planned, "", "", "", "N", "N", 1L);
  }

  private static List<Long> ids(List<Act315Row> rows) {
    return rows.stream().map(Act315Row::activityTreatmentUnitId).toList();
  }

  @Test
  void completionDateOrderPutsCompletedLatestFirstThenPlannedEarliestFirst() {
    List<Act315Row> rows = List.of(
        row(1, "N", "", "2027-01-01", "2027-01-01"),
        row(2, "Y", "", "2020-01-01", ""),
        row(3, "Y", "", "", ""),
        row(4, "N", "", "2026-01-01", "2026-01-01"),
        row(5, "Y", "", "2024-05-05", ""),
        row(6, "N", "", "", ""));
    assertThat(ids(Act315Sort.COMPLETION_DATE.sort(rows))).containsExactly(5L, 2L, 3L, 4L, 1L, 6L);
  }

  @Test
  void disturbanceDateOrderIsStartDateLatestFirstResultsBeforePlannedThenId() {
    List<Act315Row> rows = List.of(
        row(1, "N", "2020-01-01", "", ""),
        row(2, "Y", "2020-01-01", "", ""),
        row(3, "N", "", "", ""),
        row(4, "N", "2022-01-01", "", ""),
        row(5, "Y", "2020-01-01", "", ""));
    assertThat(ids(Act315Sort.DISTURBANCE_DATE.sort(rows))).containsExactly(4L, 2L, 5L, 1L, 3L);
  }

  @Test
  void blankIsTheLegacyGetDefaultAndUnknownIsRefused() {
    assertThat(Act315Sort.of(null)).isEqualTo(Act315Sort.COMPLETION_DATE);
    assertThat(Act315Sort.of("")).isEqualTo(Act315Sort.COMPLETION_DATE);
    assertThat(Act315Sort.of("DISTURBANCE_DATE")).isEqualTo(Act315Sort.DISTURBANCE_DATE);
    assertThatThrownBy(() -> Act315Sort.of("X")).isInstanceOf(IllegalArgumentException.class);
  }
}
