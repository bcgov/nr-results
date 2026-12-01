package ca.bc.gov.nrs.results.api.search.silvsystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** SIL_35_SILV_SYS_SRCH_V002.GET (V9.01057) and Sil35SilvSysSrchAction. */
class SilvSystemSearchServiceTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final SilvSystemSearchService service = new SilvSystemSearchService(jdbc, new StaticMessageSource());

  @Test
  void sqlMatchesLegacyCursor() {
    assertThat(SilvSystemSearchService.SELECT)
        .contains("ssvc.silv_system_variant_code(+) = ssx.silv_system_variant_code")
        .contains("ssc.description || ' / ' || ssvc.description || DECODE(ssvc.description, NULL, NULL, ' / ')"
            + " || scpc.description description")
        .contains("ORDER BY ssx.silv_system_code, ssx.silv_system_variant_code, ssx.silv_cut_phase_code");
  }

  @Test
  void noRowsIsAConfirmation() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    var result = service.search(0);
    assertThat(result.content()).isEmpty();
    assertThat(result.messages()).containsExactly(UiMessage.info("No records found."));
  }

  @Test
  @SuppressWarnings("unchecked")
  void pagesFiftyRows() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(120L);
    when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
        .thenReturn(List.of(new SilvSystemSearchRow("CCRES", null, "R", "Clearcut with reserves / Regeneration")));
    var result = service.search(2);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).query(eq(SilvSystemSearchService.SELECT), p.capture(), any(RowMapper.class));
    assertThat(p.getValue().getValue("offset")).isEqualTo(100);
    assertThat(p.getValue().getValue("size")).isEqualTo(50);
    assertThat(result.totalElements()).isEqualTo(120);
    assertThat(result.messages()).isEmpty();
  }
}
