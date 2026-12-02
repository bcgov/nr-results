package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.SuValues;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** *_AMD writes: revision conflicts (R7 fixed), keyed messages, audit calls; RESULTS_VALIDATE_BGC criteria. */
class Amd312DaoTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final Map<String, Object> ROW = Map.of("STOCKING_STANDARD_UNIT_ID", new BigDecimal(7));

  private NamedParameterJdbcTemplate jdbc;
  private AuditService audit;
  private OpeningWriteSupport writes;
  private Amd312Dao dao;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    audit = mock(AuditService.class);
    writes = mock(OpeningWriteSupport.class);
    dao = new Amd312Dao(jdbc, audit, writes);
    when(writes.lockRow(anyString(), anyString(), any())).thenReturn(ROW);
    when(writes.readRow(anyString(), anyString(), any())).thenReturn(ROW);
  }

  private static SuValues values() {
    return new SuValues(42L, "A", null, BigDecimal.TEN, null, "Y", null, "Y", null, null, null, null, null);
  }

  @Test
  void aStaleSuRevisionIsRecordModifiedInsteadOfASilentNoOp() {
    when(jdbc.update(startsWith("UPDATE the.stocking_standard_unit_amd"), any(SqlParameterSource.class)))
        .thenReturn(0);
    assertThatThrownBy(() -> dao.updateSu(7L, 2L, values(), USER)).isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations())
            .containsExactly(RuleViolation.error("results.web.usr.database.record.modified2")));
    verify(audit, never()).record(anyString(), anyString(), any(), any());
  }

  @Test
  void suUpdateIsAuditedWithTheFullRows() {
    when(jdbc.update(startsWith("UPDATE the.stocking_standard_unit_amd"), any(SqlParameterSource.class)))
        .thenReturn(1);
    dao.updateSu(7L, 2L, values(), USER);
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbc).update(sql.capture(), any(SqlParameterSource.class));
    assertThat(sql.getValue()).contains("WHERE stocking_standard_unit_id = :w").endsWith("AND revision_count = :revisionCount");
    verify(audit).record("STOCKING_STANDARD_UNIT_AMD", "U", ROW, ROW);
  }

  @Test
  void removingAnAmendedSuWithAStaleRevisionUsesTheKeyedMessage() {
    when(jdbc.update(startsWith("DELETE FROM the.stocking_standard_unit_amd"), any(SqlParameterSource.class)))
        .thenReturn(0);
    assertThatThrownBy(() -> dao.deleteSu(7L, null, 2L)).satisfies(e ->
        assertThat(((BusinessRuleException) e).getViolations()).containsExactly(RuleViolation.error(
            "results.web.usr.database.record.modified", "RESULTS_312_SS_AMEND_RQST", "REMOVE_AMENDED_SU",
            "STOCKING_STANDARD_UNIT_AMD")));
  }

  @Test
  void discardingWithAStaleOpeningRevisionUsesTheRemoveKey() {
    when(jdbc.queryForList(startsWith("SELECT * FROM the.opening"), any(SqlParameterSource.class)))
        .thenReturn(List.of(Map.of("OPENING_ID", new BigDecimal(42))));
    when(jdbc.update(startsWith("UPDATE the.opening"), any(SqlParameterSource.class))).thenReturn(0);
    assertThatThrownBy(() -> dao.reopenAsApproved(42L, 5L, USER)).satisfies(e ->
        assertThat(((BusinessRuleException) e).getViolations()).containsExactly(RuleViolation.error(
            "results.web.usr.database.record.modified", "RESULTS_312_SS_AMEND_RQST", "REMOVE", "OPENING")));
  }

  @Test
  void speciesFlagDoesNotBumpTheRevisionButTheLayerFlagDoes() {
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    dao.flagSuAmended(7L, false);
    dao.flagSuAmended(7L, true);
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbc, org.mockito.Mockito.times(2)).update(sql.capture(), any(SqlParameterSource.class));
    assertThat(sql.getAllValues().get(0)).doesNotContain("revision_count").doesNotContain("update_userid");
    assertThat(sql.getAllValues().get(1)).contains("revision_count = revision_count + 1");
  }

  @SuppressWarnings("unchecked")
  @Test
  void validateBgcBlanksTheLevelsBetweenTheMostSpecificEnteredAndTheZone() {
    when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
        .thenReturn(List.<Object>of((Object) new String[] {"IDF ", "dk", "1", null, "01", null, null}));
    BecFields out = dao.validateBgc(new BecFields("idf", "DK", "", "", "01", "", ""));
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

  @Test
  void numbersPrintAsTheLegacyBeansShowedThem() {
    assertThat(Amd312Dao.num(new BigDecimal("12.50"))).isEqualTo("12.5");
    assertThat(Amd312Dao.num(new BigDecimal("100"))).isEqualTo("100");
    assertThat(Amd312Dao.num(new BigDecimal("0.0"))).isEqualTo("0");
    assertThat(Amd312Dao.num(null)).isEmpty();
  }

  @Test
  void ecologyWithoutALoadedRevisionIsNotUpdated() {
    dao.updateEcology(7L, null, new BecFields("IDF", "", "", "", "", "", ""), USER);
    verify(jdbc, never()).update(anyString(), any(SqlParameterSource.class));
    verify(jdbc, never()).update(eq("x"), any(MapSqlParameterSource.class));
  }
}
