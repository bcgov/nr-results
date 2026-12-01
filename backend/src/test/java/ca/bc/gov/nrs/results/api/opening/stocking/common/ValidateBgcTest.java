package ca.bc.gov.nrs.results.api.opening.stocking.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** RESULTS_VALIDATE_BGC criteria and write-back, shared by RESULTS311 and RESULTS312. */
class ValidateBgcTest {

  private NamedParameterJdbcTemplate jdbc;
  private ValidateBgc bgc;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    bgc = new ValidateBgc(jdbc);
  }

  @SuppressWarnings("unchecked")
  @Test
  void blanksTheLevelsBetweenTheMostSpecificEnteredAndTheZone() {
    when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
        .thenReturn(List.<Object>of((Object) new String[] {"IDF ", "dk", "1", null, "01", null, null}));
    BecFields out = bgc.validate(new BecFields("idf", "DK", "", "", "01", "", ""));
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).query(sql.capture(), p.capture(), any(RowMapper.class));
    assertThat(sql.getValue()).contains("UPPER(bss.bec_site_series_cd) = :ss", "TRIM(bct.phase) IS NULL",
        "TRIM(bct.variant) IS NULL", "UPPER(bct.bgc_subzone_code) = :subzone").doesNotContain("bss.seral) IS NULL");
    assertThat(p.getValue().getValue("zone")).isEqualTo("IDF");
    assertThat(p.getValue().getValue("subzone")).isEqualTo("DK");
    // Only entered values are replaced (trimmed DB case); the zone always.
    assertThat(out).isEqualTo(new BecFields("IDF", "dk", "", "", "01", "", ""));
  }

  @SuppressWarnings("unchecked")
  @Test
  void noRowIsInvalid() {
    when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
    assertThat(bgc.validate(new BecFields("IDF", "zz", "", "", "", "", ""))).isNull();
  }

  @Test
  void aBlankZoneNeverMatches() {
    assertThat(bgc.validate(new BecFields(" ", "dk", "", "", "", "", ""))).isNull();
    verifyNoInteractions(jdbc);
  }

  @Test
  void bgcCriteriaStripQuotesAndPercent() {
    assertThat(ValidateBgc.bgc(" i'd%f ")).isEqualTo("IDF");
    assertThat(ValidateBgc.bgc("  ")).isNull();
  }
}
