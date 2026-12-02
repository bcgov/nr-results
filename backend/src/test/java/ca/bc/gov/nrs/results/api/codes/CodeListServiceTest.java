package ca.bc.gov.nrs.results.api.codes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

class CodeListServiceTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final CodeListService service = new CodeListService(jdbc);

  @Test
  void everyLegacyLookupCodeIsServed() throws IOException {
    String file = new ClassPathResource("legacy/packagemap-lookup-codes.txt")
        .getContentAsString(StandardCharsets.UTF_8);
    List<String> legacy = file.lines().filter(l -> !l.isBlank() && !l.startsWith("#")).toList();
    assertThat(legacy).hasSize(92);
    assertThat(service.lookupCodes()).containsAll(legacy);
  }

  @Test
  void fiscalYearsAreTheCurrentAndTenPreviousNewestFirst() {
    List<CodeEntry> june = CodeListService.fiscalYears(LocalDate.of(2026, 6, 15));
    assertThat(june).hasSize(11);
    assertThat(june.get(0)).isEqualTo(new CodeEntry("2027", "F2027 - 2026-04-01 to 2027-03-31", "1990-01-01", "9999-12-31"));
    assertThat(june.get(10).code()).isEqualTo("2017");
    // January to March belong to the fiscal year ending that March.
    assertThat(CodeListService.fiscalYears(LocalDate.of(2026, 3, 31)).get(0).code()).isEqualTo("2026");
    assertThat(CodeListService.fiscalYears(LocalDate.of(2026, 4, 1)).get(0).code()).isEqualTo("2027");
  }

  @Test
  void tenureTypeSelectsTheLegacyTable() {
    assertThat(CodeListService.fileStatusTable("timber")).isEqualTo("tenure_status_code");
    assertThat(CodeListService.fileStatusTable("R")).isEqualTo("range_tenure_status_code");
    assertThat(CodeListService.fileStatusTable("x")).isEqualTo("tenure_file_status_code");
    assertThat(CodeListService.fileTypeTable("p")).isEqualTo("private_mark_type_code");
    assertThat(CodeListService.fileTypeTable("")).isEqualTo("file_type_code");
  }

  @Test
  void orgUnitFilterBranchesLikeLegacy() {
    // District user: rollup_dist_code IN (codes).
    when(jdbc.queryForList(contains("SELECT org_unit_code"), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("DCK"));
    service.list("results.lookup.orgUnitFiltered", "1817,");
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbc).query(sql.capture(), any(SqlParameterSource.class), any(RowMapper.class));
    assertThat(sql.getValue()).contains("rollup_dist_code IN (:codes)").doesNotContain("UNION");
  }

  @Test
  void orgUnitFilterWithUnknownUnitsIsEmptyAndQueriesNothing() {
    when(jdbc.queryForList(contains("SELECT org_unit_code"), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of());
    assertThat(service.list("results.lookup.orgUnitFiltered", "999999")).isEmpty();
    verify(jdbc, never()).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
  }

  @Test
  void nonNumericFiltersAreRejectedNotSentToOracle() {
    assertThatThrownBy(() -> service.list("results.lookup.frpaDisturbanceList", "1; DROP"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> service.list("results.lookup.nope")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> service.list("results.lookup.orgUnitFiltered".replace("orgUnitFiltered", "adminZoneCodes")))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("needs a filter");
  }
}
