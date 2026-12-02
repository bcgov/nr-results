package ca.bc.gov.nrs.results.api.opening.tenure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** CBOA writes: legacy predicates, audit columns, and one trigger-equivalent audit call per row. */
class CboaDaoTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");

  private NamedParameterJdbcTemplate jdbc;
  private AuditService audit;
  private CboaDao dao;

  private static final Map<String, Object> BEFORE = Map.of("CUT_BLOCK_OPEN_ADMIN_ID", new BigDecimal(9),
      "OPENING_ID", new BigDecimal(42), "OPENING_PRIME_LICENCE_IND", "N");
  private static final Map<String, Object> AFTER = Map.of("CUT_BLOCK_OPEN_ADMIN_ID", new BigDecimal(9),
      "OPENING_ID", new BigDecimal(42), "OPENING_PRIME_LICENCE_IND", "Y");

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    audit = mock(AuditService.class);
    dao = new CboaDao(jdbc, audit);
  }

  @Test
  void setPrimeLocksTheRowsItWillChangeThenAuditsEachOne() {
    when(jdbc.queryForList(startsWith("SELECT * FROM the.cut_block_open_admin WHERE opening_id = :id AND"),
        any(SqlParameterSource.class))).thenReturn(List.of(BEFORE));
    when(jdbc.queryForList(eq("SELECT * FROM the.cut_block_open_admin WHERE cut_block_open_admin_id = :id"),
        any(SqlParameterSource.class))).thenReturn(List.of(AFTER));
    when(jdbc.update(startsWith("UPDATE"), any(SqlParameterSource.class))).thenReturn(1);

    int rows = dao.setPrime(42L, new TenureValues("A1", " ", "B1", "TM1"), USER);

    assertThat(rows).isEqualTo(1);
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<SqlParameterSource> p = ArgumentCaptor.forClass(SqlParameterSource.class);
    InOrder o = inOrder(jdbc, audit);
    o.verify(jdbc).queryForList(argThat((String s) -> s.endsWith(" FOR UPDATE")), any(SqlParameterSource.class));
    o.verify(jdbc).update(sql.capture(), p.capture());
    o.verify(audit).record("CUT_BLOCK_OPEN_ADMIN", "U", BEFORE, AFTER);
    // SET_PRIME (lines 611-619): plain equality on CP (no NVL); audit columns bumped.
    assertThat(sql.getValue()).isEqualTo("UPDATE the.cut_block_open_admin SET opening_prime_licence_ind = 'Y',"
        + " update_userid = :updateUserid, update_timestamp = SYSDATE, revision_count = revision_count + 1"
        + " WHERE opening_id = :id AND forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id = :cb");
    assertThat(p.getValue().getValue("updateUserid")).isEqualTo("IDIR\\JSMITH");
    assertThat(p.getValue().getValue("cp")).isEqualTo(" ");
  }

  @Test
  void setPrimePredicateFollowsTheMostSpecificValueGiven() {
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    dao.setPrime(42L, new TenureValues(null, null, null, null), USER);
    verify(jdbc).update(argThat((String s) -> s.endsWith("WHERE opening_id = :id AND forest_file_id IS NULL"
        + " AND cutting_permit_id IS NULL AND cut_block_id IS NULL")), any(SqlParameterSource.class));
  }

  @Test
  void claimOnlyTakesRowsWithoutAnOpeningOrAlreadyThisOnes() {
    dao.claimRow(42L, new TenureValues("A1", "2", null, "TM1"), "N", BigDecimal.ONE, USER);
    verify(jdbc).update(argThat((String s) -> s.startsWith("UPDATE the.cut_block_open_admin SET opening_id = :id,"
            + " opening_prime_licence_ind = :ind, opening_gross_area = :gross,")
            && s.endsWith("WHERE forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id IS NULL"
            + " AND (opening_id IS NULL OR opening_id = :id)")),
        any(SqlParameterSource.class));
  }

  @Test
  void insertUsesTheSequenceAndAuditsTheNewRow() {
    JdbcTemplate plain = mock(JdbcTemplate.class);
    when(jdbc.getJdbcTemplate()).thenReturn(plain);
    when(plain.queryForObject("SELECT the.cut_block_open_admin_seq.NEXTVAL FROM dual", Long.class)).thenReturn(77L);
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of(AFTER));

    long id = dao.insertBlankRow(42L, new CboaDao.Snapshot(BigDecimal.TEN, null, null, null), USER);

    assertThat(id).isEqualTo(77L);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).update(argThat((String s) -> s.startsWith("INSERT INTO the.cut_block_open_admin")
        && s.contains("'Y'") && s.contains("SYSDATE, 1)")), p.capture());
    assertThat(p.getValue().getValue("entryUserid")).isEqualTo("IDIR\\JSMITH");
    assertThat(p.getValue().getValue("newId")).isEqualTo(77L);
    verify(audit).record(eq("CUT_BLOCK_OPEN_ADMIN"), eq("I"), isNull(), eq(AFTER));
  }

  @Test
  void physicalDeleteIsRevisionCheckedAndAuditedAsADelete() {
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of(BEFORE));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    assertThat(dao.deleteRow(42L, 9L, 3L)).isEqualTo(1);
    verify(jdbc).update(eq("DELETE FROM the.cut_block_open_admin WHERE cut_block_open_admin_id = :cboaId"
        + " AND revision_count = :rc AND opening_id = :id"), any(SqlParameterSource.class));
    verify(audit).record("CUT_BLOCK_OPEN_ADMIN", "D", BEFORE, null);
  }

  @Test
  void unlinkReleasesTheRowToFta() {
    dao.unlink(42L, 9L, 3L, USER);
    verify(jdbc).update(argThat((String s) -> s.startsWith("UPDATE the.cut_block_open_admin SET opening_id = NULL,"
        + " opening_prime_licence_ind = NULL, opening_gross_area = NULL, disturbance_gross_area = NULL,"
        + " disturbance_start_date = NULL, disturbance_end_date = NULL,")
        && s.endsWith("WHERE cut_block_open_admin_id = :cboaId AND revision_count = :rc AND opening_id = :id")),
        any(SqlParameterSource.class));
  }

  @Test
  void rollupOfOneTenureUpdatesEveryRowOfTheOpening() {
    dao.updateRollup(42L, true, TenureValues.NONE, BigDecimal.ONE, new CboaDao.Rollup(null, null, null), USER);
    verify(jdbc).update(argThat((String s) -> s.endsWith(" WHERE opening_id = :id")), any(SqlParameterSource.class));
    dao.updateRollup(42L, false, TenureValues.NONE, BigDecimal.ONE, new CboaDao.Rollup(null, null, null), USER);
    verify(jdbc).update(argThat((String s) -> s.endsWith("cutting_permit_id = NVL(:cp, ' ') AND cut_block_id = :cb"
        + " AND timber_mark = :tm")), any(SqlParameterSource.class));
  }
}
