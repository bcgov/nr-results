package ca.bc.gov.nrs.results.api.search.activitycode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** SIL67: Base is required; SIL_67_ACTVTY_CODE_SEARCH_V002.GET's query and order. */
class ActivityCodeSearchServiceTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final ActivityCodeSearchService service = new ActivityCodeSearchService(jdbc, new StaticMessageSource());

  @Test
  void baseIsMandatory() {
    assertThatThrownBy(() -> service.search(new ActivityCodeSearchRequest(""), 0))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
          assertThat(e.getViolations()).hasSize(1);
          assertThat(e.getViolations().get(0).key()).isEqualTo("sil.error.usr.required");
          assertThat(e.getViolations().get(0).args()).containsExactly("Base");
        });
    verify(jdbc, never()).queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class));
  }

  @Test
  void zeroRowsIsAConfirmation() {
    when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    PagedResult<ActivityCodeSearchRow> r = service.search(new ActivityCodeSearchRequest("PL"), 0);
    assertThat(r.totalElements()).isZero();
    assertThat(r.messages()).containsExactly(UiMessage.info("No records found."));
  }

  @Test
  void queryMatchesThePackage() {
    assertThat(ActivityCodeSearchService.FROM_WHERE)
        .contains("UPPER(sax.silv_base_code) LIKE NVL(UPPER(:base), '%')")
        .contains("stc.silv_technique_code(+) = sax.silv_technique_code")
        .contains("smc.silv_method_code(+) = sax.silv_method_code");
    assertThat(ActivityCodeSearchService.SELECT)
        .contains("sbc.description||DECODE(stc.description, NULL, NULL, '/')||stc.description"
            + "||DECODE(smc.description, NULL, NULL, '/')||smc.description description")
        .contains("ORDER BY NVL(sax.silv_base_code, '1'), NVL(sax.silv_technique_code, '1'),"
            + " NVL(sax.silv_method_code, '1')");
  }
}
