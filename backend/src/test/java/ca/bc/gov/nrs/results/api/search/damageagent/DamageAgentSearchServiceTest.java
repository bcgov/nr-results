package ca.bc.gov.nrs.results.api.search.damageagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** RESULTS_125_DAMAGE_AGENT_SRCH.GET (V9.00789) and Results125DamageAgentSrchForm.forceFormats. */
class DamageAgentSearchServiceTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final DamageAgentSearchService service = new DamageAgentSearchService(jdbc, new StaticMessageSource());

  @Test
  void sqlMatchesLegacyCursor() {
    assertThat(DamageAgentSearchService.SELECT)
        .contains("(UPPER(silv_damage_agent_code) LIKE UPPER(:code) || '%') OR (:code IS NULL)")
        .contains("(UPPER(description) LIKE '%' || UPPER(:description) || '%') OR (:description IS NULL)")
        .contains("silv_damage_agent_code || ' - ' || description description");
  }

  @Test
  void criteriaAreUpperCasedAndBlankMeansAll() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    var result = service.search(new DamageAgentSearchRequest("ib", ""), 0);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).queryForObject(anyString(), p.capture(), eq(Long.class));
    assertThat(p.getValue().getValue("code")).isEqualTo("IB");
    assertThat(p.getValue().getValue("description")).isNull();
    assertThat(result.messages()).containsExactly(UiMessage.info("No records found."));
  }

  @Test
  void valuesAreNotTrimmed() {
    // Legacy passed the typed text through; only an empty field means "no criterion".
    assertThat(DamageAgentSearchService.upperOrNull(" bark ")).isEqualTo(" BARK ");
    assertThat(DamageAgentSearchService.upperOrNull(null)).isNull();
  }
}
