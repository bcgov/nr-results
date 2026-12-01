package ca.bc.gov.nrs.results.api.search.standards;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

class StandardsSearchServiceTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final ClientDao clients = mock(ClientDao.class);
  private final StandardsSearchService service = new StandardsSearchService(clients, jdbc, new StaticMessageSource());

  /** Request with only the given fields set: pairs of (field, value). */
  private static StandardsSearchRequest req(String... kv) {
    String[] f = new String[18];
    List<String> names = List.of("orgUnitNo", "clientNumber", "standardsRegimeId", "standardsRegimeName", "fspId",
        "defaultInd", "standardsObjective", "geographicDescription", "preferredSpecies", "acceptableSpecies",
        "standardsRegimeStatusCode", "bgcZoneCode", "bgcSubzoneCode", "bgcVariant", "bgcPhase", "becSiteSeriesCd",
        "becSiteSeriesPhaseCd", "becSeral");
    for (int i = 0; i < kv.length; i += 2) f[names.indexOf(kv[i])] = kv[i + 1];
    return new StandardsSearchRequest(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9], f[10], f[11],
        f[12], f[13], f[14], f[15], f[16], f[17]);
  }

  private static List<String> keys(Runnable r) {
    try {
      r.run();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations().stream().map(RuleViolation::key).toList();
    }
  }

  // Results501StdsSrchForm.java:56-85
  @Test
  void searchCriteria_atLeastOneCriterionIsRequired() {
    assertThatThrownBy(() -> service.search(req(), 0))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
          assertThat(e.getViolations()).extracting(RuleViolation::key)
              .containsExactly("results.web.error.user.oneSearchCriteriaRequired");
          assertThat(e.getViolations().get(0).args()).containsExactly(" criteria ");
        });
    // hasAValue does not trim: a single space is a criterion.
    assertThat(StandardsSearchService.searchCriteria(req("standardsObjective", " "))).isNull();
    assertThat(StandardsSearchService.searchCriteria(req("becSeral", "x"))).isNull();
  }

  // Results501StdsSrchForm.initValidators :221-230 (order: client, criteria, BEC chain, BEC fill, Standard ID, FSP ID)
  @Test
  void validatorsRunInLegacyOrderAndAllReport() {
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class), eq(String.class))).thenReturn(List.of());
    StandardsSearchRequest r = req("clientNumber", "NOPE", "bgcSubzoneCode", "m-k", "standardsRegimeId", "1a",
        "fspId", "x");
    assertThat(keys(() -> service.search(r, 0))).containsExactly(
        "sil.web.error.field.client.invalid2",
        "sil.error.usr.field.notAlphaNumeric",
        "results.error.usr.bgc.partial.entry",
        "sil.error.usr.numeric.int.type",
        "sil.error.usr.numeric.int.type");
  }

  // BecValidatorSet.java:60-66,133-142: one error for the chain, the first failing field.
  @Test
  void becAlphaNumericChainStopsAtFirstFailure() {
    RuleViolation v = StandardsSearchService.becAlphaNumeric(req("bgcVariant", "*", "becSeral", "#"));
    assertThat(v.field()).isEqualTo("bgcVariant");
    assertThat(v.args()).containsExactly("BGC Variant");
    // Trimmed before the check.
    assertThat(StandardsSearchService.becAlphaNumeric(req("bgcZoneCode", " IDF "))).isNull();
  }

  // BecValidatorSet.java:69-90
  @Test
  void becFieldFill_leftToRight() {
    assertThat(StandardsSearchService.becFieldFill(req("bgcSubzoneCode", "dk"))).isNotNull();
    assertThat(StandardsSearchService.becFieldFill(req("bgcZoneCode", "IDF", "bgcVariant", "1"))).isNotNull();
    assertThat(StandardsSearchService.becFieldFill(req("bgcZoneCode", "IDF", "bgcSubzoneCode", "dk",
        "bgcPhase", "a"))).isNull();
    // Site series without zone is allowed.
    assertThat(StandardsSearchService.becFieldFill(req("becSiteSeriesCd", "01"))).isNull();
  }

  // Results501StdsSrchForm.forceFormats :337-351
  @Test
  void forceFormats_zoneUpperSubzoneAndPhaseLower() {
    StandardsSearchRequest r = req("bgcZoneCode", "idf", "bgcSubzoneCode", "DK", "bgcVariant", "A", "bgcPhase", "B",
        "becSeral", "Ab").forceFormats();
    assertThat(List.of(r.bgcZoneCode(), r.bgcSubzoneCode(), r.bgcVariant(), r.bgcPhase(), r.becSeral()))
        .containsExactly("IDF", "dk", "A", "b", "Ab");
  }

  // Sil30ClientDisplayField.resolveClientId + PKG_SIL30_CLIENT.FILL_CLIENT
  @Test
  void clientIsPaddedOrResolvedFromAcronym() {
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    when(jdbc.queryForList(contains("client_acronym"), p.capture(), eq(String.class)))
        .thenReturn(List.of()).thenReturn(List.of("00001234"));
    when(jdbc.queryForList(contains("v_client_public"), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("00000123"));
    assertThat(ClientField.resolve(jdbc, "123")).isEqualTo("00000123");
    assertThat(p.getAllValues().get(0).getValue("number")).isEqualTo("00000123");
    assertThat(ClientField.resolve(jdbc, "acme")).isEqualTo("00001234");
    assertThat(p.getAllValues().get(1).getValue("acronym")).isEqualTo("ACME");
    assertThat(ClientField.resolve(jdbc, "")).isEmpty();
  }

  @Test
  void unknownAcronymIsTheLegacyMinusOne() {
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class), eq(String.class))).thenReturn(List.of());
    assertThat(ClientField.resolve(jdbc, "ZZZ")).isEqualTo("-1");
  }

  // Results501StdsSrchAction.handleGet :257-260: zero rows is a confirmation; p_client_name returned.
  @Test
  void noRecordsIsAConfirmationAndClientNameIsReturned() {
    when(jdbc.queryForList(contains("client_acronym"), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("00012345"));
    when(clients.clientName("00012345")).thenReturn("ACME FOREST");
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
    StandardsSearchResponse res = service.search(req("clientNumber", "12345"), 0);
    assertThat(res.messages()).extracting(UiMessage::kind).containsExactly(UiMessage.Kind.INFO);
    assertThat(res.clientNumber()).isEqualTo("00012345");
    assertThat(res.clientName()).isEqualTo("ACME FOREST");
    assertThat(res.size()).isEqualTo(50);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).queryForObject(contains("SELECT COUNT(*)"), p.capture(), eq(Long.class));
    assertThat(p.getValue().getValue("clientNumber")).isEqualTo("00012345");
  }

  // Results501StdsSrchAction.java:168
  @Test
  void detailsOpensReadOnlyViewWhenAnyFspOrNotDraft() {
    assertThat(StandardsSearchRow.detailsReadOnly(false, "Draft")).isFalse();
    assertThat(StandardsSearchRow.detailsReadOnly(true, "Draft")).isTrue();
    assertThat(StandardsSearchRow.detailsReadOnly(false, "Approved")).isTrue();
  }

  // RESULTS_GET_FSP_WITH_AMD_LIST: ROWNUM < 5 before ORDER BY fsp_id; one entry per amendment row.
  @Test
  void fspListTakesFirstFourRowsThenSortsThem() throws Exception {
    long[][] data = {{7, 500, 2}, {7, 100, 1}, {7, 100, 1}, {7, 300, -1}, {7, 50, 0}};
    doAnswer(inv -> {
      RowCallbackHandler h = inv.getArgument(2);
      for (long[] d : data) {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("standards_regime_id")).thenReturn(d[0]);
        when(rs.getLong("fsp_id")).thenReturn(d[1]);
        when(rs.getString("amd")).thenReturn(d[2] < 0 ? null : Long.toString(d[2]));
        h.processRow(rs);
      }
      return null;
    }).when(jdbc).query(anyString(), any(SqlParameterSource.class), any(RowCallbackHandler.class));
    var lists = service.fspLists(List.of(7L));
    assertThat(lists.get(7L)).containsExactly(
        new StandardsSearchService.FspXref(100, "1"), new StandardsSearchService.FspXref(100, "1"),
        new StandardsSearchService.FspXref(300, ""), new StandardsSearchService.FspXref(500, "2"));
  }

  // setDefaultValues :307-332
  @Test
  void defaults_licenseeGetsClientMinistryGetsOrgUnit() {
    when(clients.clientName("00012345")).thenReturn("ACME");
    assertThat(service.defaults(new UserContext("BCEID\\x", "RESULTS_UPDATE", false, null, "", "00012345", "00")))
        .isEqualTo(new StandardsSearchDefaults("", "00012345", "ACME"));
    assertThat(service.defaults(new UserContext("IDIR\\x", "RESULTS_UPDATE", true, 1648L, "D", "", "")))
        .isEqualTo(new StandardsSearchDefaults("1648", "", ""));
    // A ministry user acting for a client still gets the org unit (keyed on isMinistryUser).
    assertThat(service.defaults(new UserContext("IDIR\\x", "RESULTS_UPDATE", true, 1648L, "D", "00012345", "")))
        .isEqualTo(new StandardsSearchDefaults("1648", "", ""));
  }
}
