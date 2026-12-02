package ca.bc.gov.nrs.results.api.opening.milestone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** RESULTS_MILESTONES.CALCULATE_DATA: anchor queries and Oracle ADD_MONTHS due dates (moved from OpeningMapsheetTest). */
class MilestoneDatesTest {

  @Test
  void calculateDataDueDates() {
    LocalDate d = LocalDate.of(2019, 2, 28);
    assertThat(MilestoneDates.due("PH", d, 1, 2)).isEqualTo(new MilestoneDates.Due(null, null));
    assertThat(MilestoneDates.due("RG", d, 1, 1)).isEqualTo(new MilestoneDates.Due(null, LocalDate.of(2020, 2, 29)));
    assertThat(MilestoneDates.due("FG", LocalDate.of(2020, 1, 15), 10, null))
        .isEqualTo(new MilestoneDates.Due(LocalDate.of(2030, 1, 15), null));
    assertThat(MilestoneDates.due("FG", null, 1, 2)).isEqualTo(new MilestoneDates.Due(null, null));
    assertThat(MilestoneDates.addMonths(LocalDate.of(2020, 2, 29), 12)).isEqualTo(LocalDate.of(2021, 2, 28));
  }

  @Test
  void anchorQueryPerRule() {
    assertThat(MilestoneDates.anchorSql("HARVEST", "NR")).contains("MAX(a.atu_completion_date)");
    assertThat(MilestoneDates.anchorSql("HARVEST", "FG")).contains("MIN(a.atu_start_date)");
    assertThat(MilestoneDates.anchorSql("APPROVE", "FG")).contains("approve_date");
    assertThat(MilestoneDates.anchorSql("NON-SU", "RG")).contains("silv_base_code <> 'SU'")
        .doesNotContain("results_ind");
    assertThat(MilestoneDates.anchorSql("OTHER", "FG")).isNull();
    assertThat(MilestoneDates.anchorSql(null, "FG")).isNull();
  }

  @Test
  void addYearsIsNullSafe() {
    assertThat(MilestoneDates.addYears(LocalDate.of(2019, 2, 28), 1)).isEqualTo(LocalDate.of(2020, 2, 29));
    assertThat(MilestoneDates.addYears(LocalDate.of(2019, 6, 15), null)).isNull();
    assertThat(MilestoneDates.addYears(null, 1)).isNull();
  }

  @Test
  void anchorDateReadsCategoryRuleThenTheRuleDate() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.queryForList(eq(MilestoneDates.OPEN_CATEGORY), any(MapSqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("FTML"));
    when(jdbc.queryForList(eq(MilestoneDates.DATE_RULE), any(MapSqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("APPROVE"));
    when(jdbc.queryForList(eq(MilestoneDates.ANCHOR_APPROVE), any(MapSqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("2010-03-31"));
    assertThat(MilestoneDates.anchorDate(jdbc, 42L, "FG")).isEqualTo(LocalDate.of(2010, 3, 31));
  }

  @Test
  void anchorDateWithoutACategoryIsNull() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.queryForList(eq(MilestoneDates.OPEN_CATEGORY), any(MapSqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of());
    assertThat(MilestoneDates.anchorDate(jdbc, 42L, "FG")).isNull();
    verify(jdbc, never()).queryForList(eq(MilestoneDates.DATE_RULE), any(MapSqlParameterSource.class),
        eq(String.class));
  }
}
