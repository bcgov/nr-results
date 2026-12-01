package ca.bc.gov.nrs.results.api.search.client;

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
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.RowMapper;
import java.util.List;

class ClientSearchServiceTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final ClientSearchService service = new ClientSearchService(jdbc, new StaticMessageSource());

  @Test
  void needsOneCriterionAndAnIntegerNumber() {
    assertThatThrownBy(() -> service.search(new ClientSearchRequest("", "", "", "", ""), 0))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations())
            .extracting(RuleViolation::key).containsExactly("sil.web.error.usr.field.numberOfEntries"));
    assertThatThrownBy(() -> service.search(new ClientSearchRequest("", "12a", "", "", ""), 0))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations())
            .extracting(RuleViolation::key).containsExactly("sil.error.usr.numeric.int.type"));
  }

  @Test
  void clientNumberIsZeroPaddedAndNoRecordsIsAnError() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    var result = service.search(new ClientSearchRequest("", "123", "", "", ""), 0);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).queryForObject(anyString(), p.capture(), eq(Long.class));
    assertThat(p.getValue().getValue("clientNumber")).isEqualTo("00000123");
    assertThat(result.messages()).extracting(UiMessage::kind).containsExactly(UiMessage.Kind.ERROR);
  }

  @Test
  void displayNameMatchesLegacyBean() {
    assertThat(ClientSearchRow.displayName("SMITH", "JOHN", "A")).isEqualTo("SMITH, JOHN A");
    assertThat(ClientSearchRow.displayName("SMITH", "JOHN", null)).isEqualTo("SMITH, JOHN ");
    assertThat(ClientSearchRow.displayName("ACME LTD", "", "")).isEqualTo("ACME LTD");
  }

  @Test
  @SuppressWarnings("unchecked")
  void suggestMatchesNumberOrNameAndKeepsLicenseesToTheirOwnClients() {
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    when(jdbc.query(sql.capture(), p.capture(), any(RowMapper.class))).thenReturn(List.of());

    service.suggest(" lign ", null);
    assertThat(sql.getValue()).contains("UPPER(t2.client_name) LIKE '%' || :typed || '%'")
        .contains("the.v_client_public").doesNotContain("client_number IN (:own)");
    assertThat(p.getValue().getValue("typed")).isEqualTo("LIGN");

    service.suggest("00002", List.of("00002084"));
    assertThat(sql.getValue()).contains("t2.client_number LIKE '%' || :typed || '%'")
        .contains("t2.client_number IN (:own)");
    assertThat(p.getValue().getValue("own")).isEqualTo(List.of("00002084"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void suggestNeedsThreeCharactersAndALicenseeWithClients() {
    assertThat(service.suggest("ab", null)).isEmpty();
    assertThat(service.suggest("acme", List.of())).isEmpty();
    verify(jdbc, never()).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
  }
}
