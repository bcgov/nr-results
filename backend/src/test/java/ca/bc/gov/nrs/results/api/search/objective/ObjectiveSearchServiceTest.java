package ca.bc.gov.nrs.results.api.search.objective;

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

/** RESULTS_120_OBJECTIVE_SEARCH.GET (V9.00788) and Results120ObjectiveSearchAction. */
class ObjectiveSearchServiceTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final ObjectiveSearchService service = new ObjectiveSearchService(jdbc, new StaticMessageSource());

  @Test
  void sqlMatchesLegacyCursor() {
    assertThat(ObjectiveSearchService.SELECT)
        .contains("UPPER(sbo.silv_base_code) LIKE NVL(UPPER(:base), '%')")
        .contains("sbc.description || ' / ' || soc.description description")
        .doesNotContain("expiry_date");
  }

  @Test
  void blankBaseIsNullSoEveryPairIsListed() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    service.search(new ObjectiveSearchRequest(null), 0);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).queryForObject(anyString(), p.capture(), eq(Long.class));
    assertThat(p.getValue().getValue("base")).isNull();
  }

  @Test
  void baseIsPassedAndNoRowsIsAConfirmation() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    var result = service.search(new ObjectiveSearchRequest("PL"), 0);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).queryForObject(anyString(), p.capture(), eq(Long.class));
    assertThat(p.getValue().getValue("base")).isEqualTo("PL");
    assertThat(result.messages()).containsExactly(UiMessage.info("No records found."));
  }
}
