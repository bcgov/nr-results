package ca.bc.gov.nrs.results.api.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.batch.Batch601Dao.ClientNames;
import ca.bc.gov.nrs.results.api.batch.Batch601Dao.RawRow;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** docs/legacy/plsql-catalog.md "RESULTS_601_BATCH_SCRIPT": the cursors as direct SQL. */
class Batch601DaoTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final ClientDao clientDao = mock(ClientDao.class);
  private final Batch601Dao dao = new Batch601Dao(jdbc, clientDao);

  // ------------------------------------------------------------------ SQL shape

  @Test
  void noPlsqlIsCalled() {
    for (String sql : List.of(Batch601Dao.OVERDUE_AMALGAMATIONS, Batch601Dao.OVERDUE_AMENDMENTS,
        Batch601Dao.OVERDUE_RELIEF_APPLICATIONS, Batch601Dao.OVERDUE_STANDARDS_PROPOSALS,
        Batch601Dao.SUBMITTED_AMENDMENTS, Batch601Dao.MARK_EMAIL_SENT)) {
      assertThat(sql).doesNotContainIgnoringCase("RESULTS_601").doesNotContainIgnoringCase("SIL_GET_CLIENT_NAME")
          .doesNotContainIgnoringCase("GET_REGION").doesNotContainIgnoringCase("convert_to_");
    }
  }

  @Test
  void overdueThresholdsAreTheLegacyOnes() {
    assertThat(Batch601Dao.OVERDUE_AMALGAMATIONS)
        .contains("TRUNC(SYSDATE) - TRUNC(oa.submitted_date) > 60")
        .contains("o.opening_status_code = 'AMG'")
        .contains("SELECT DISTINCT")
        .contains("o.org_unit_no = ou.org_unit_no").contains("o.org_unit_no = rdp.org_unit_no");
    assertThat(Batch601Dao.OVERDUE_AMENDMENTS)
        .contains("TRUNC(SYSDATE) - TRUNC(oah.submitted_date) > 60")
        .contains("o.opening_status_code = 'SUB'")
        .contains("h.approve_date IS NULL")
        .contains("o.admin_district_no = ou.org_unit_no").contains("o.org_unit_no = rdp.org_unit_no")
        .doesNotContain("DISTINCT");
    assertThat(Batch601Dao.OVERDUE_RELIEF_APPLICATIONS)
        .contains("TRUNC(SYSDATE) - TRUNC(sra.submitted_date) >= 60")
        .contains("sra.silv_relief_appl_status_code = 'SUB'")
        .contains("tu.activity_treatment_unit_id = sra.activity_treatment_unit_id");
    assertThat(Batch601Dao.OVERDUE_STANDARDS_PROPOSALS)
        .contains("TRUNC(SYSDATE) - TRUNC(sreg.submitted_date) > 60")
        .contains("sreg.standards_regime_status_code = 'SUB'")
        .contains("sreg.submitted_by_userid AS client_number")
        .contains("sou.org_unit_no = rdp.org_unit_no");
  }

  @Test
  void everyCursorReturnsTheLegacyColumns() {
    for (String sql : List.of(Batch601Dao.OVERDUE_AMALGAMATIONS, Batch601Dao.OVERDUE_AMENDMENTS,
        Batch601Dao.OVERDUE_RELIEF_APPLICATIONS, Batch601Dao.OVERDUE_STANDARDS_PROPOSALS,
        Batch601Dao.SUBMITTED_AMENDMENTS)) {
      assertThat(sql).contains("AS item_id").contains("'YYYY-MM-DD') AS submitted_date").contains("AS client_number")
          .contains("AS days_overdue").contains("ou.org_unit_no, ou.org_unit_name AS district_name")
          .contains("rdp.inbox_notifier_email_address AS district_email_address").contains(" ORDER BY 5, 1");
    }
    assertThat(Batch601Dao.OVERDUE_AMENDMENTS).contains("TRUNC(SYSDATE - oah.submitted_date) AS days_overdue");
  }

  @Test
  void primeClientTiersAreRThenOThenA() {
    String p = Batch601Dao.PRIME_CLIENT_NUMBER;
    int r = p.indexOf("cut_block_client_type_code = 'R'");
    int o = p.indexOf("cut_block_client_type_code = 'O'");
    int a = p.indexOf("forest_file_client_type_code = 'A'");
    assertThat(r).isPositive().isLessThan(o);
    assertThat(o).isLessThan(a);
    assertThat(p).startsWith("COALESCE(").contains("opening_prime_licence_ind = 'Y'");
  }

  @Test
  void submittedAmendmentsKeepTheLegacyFilters() {
    assertThat(Batch601Dao.SUBMITTED_AMENDMENTS)
        .contains("rae.results_audit_action_code = 'SUB'")
        .contains("NOT rae.email_sent_ind = 'Y'")
        .contains("rae.action_date IS NOT NULL")
        .contains("(SYSDATE - rae.action_date) < 1")
        .contains("rae2.results_audit_action_code = 'AMD'")
        .contains("the.stocking_standard_unit_amd ssua WHERE ssua.opening_id = o.opening_id")
        .contains("rdp.org_unit_no = o.org_unit_no")
        .contains("ou.org_unit_no = o.org_unit_no")
        .contains("1 AS days_overdue")
        .contains("rae.results_audit_event_id AS audit_event_id");
    assertThat(Batch601Dao.MARK_EMAIL_SENT)
        .isEqualTo("UPDATE the.results_audit_event SET email_sent_ind = 'Y'"
            + " WHERE results_audit_event_id IN (:ids) AND results_audit_action_code = 'SUB'")
        .doesNotContain("user_id");
  }

  // ------------------------------------------------------------------ reading

  @SuppressWarnings("unchecked")
  private void returns(String sql, RawRow... rows) {
    when(jdbc.query(eq(sql), any(SqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of(rows));
  }

  @Test
  void overdueRowsAreNamedThroughTheClientLookupOncePerClient() {
    returns(Batch601Dao.OVERDUE_AMALGAMATIONS,
        new RawRow("1", "2026-01-01", "00012345", "90", "1817", "Mackenzie", "dmk@gov.bc.ca", null),
        new RawRow("2", "2026-01-02", "00012345", "89", "1817", "Mackenzie", "dmk@gov.bc.ca", null),
        new RawRow("3", "2026-01-03", null, "88", "1817", "Mackenzie", "dmk@gov.bc.ca", null));
    when(clientDao.clientName("00012345")).thenReturn("ACME LTD");
    ClientNames names = dao.clientNames();
    List<Batch601Item> items = dao.overdueAmalgamations(names);
    assertThat(items).extracting(Batch601Item::submitterName).containsExactly("ACME LTD", "ACME LTD", null);
    assertThat(items).extracting(Batch601Item::type).containsOnly(Batch601ItemType.OPENING);
    assertThat(items.get(0)).isEqualTo(new Batch601Item(Batch601ItemType.OPENING, "1", "2026-01-01", "ACME LTD",
        "90", "1817", "Mackenzie", "dmk@gov.bc.ca", List.of()));
    verify(clientDao, times(1)).clientName("00012345");
  }

  @Test
  void eachOverdueListReadsItsOwnCursor() {
    returns(Batch601Dao.OVERDUE_AMENDMENTS, new RawRow("5", "d", null, "61", "1", "n", "e", null));
    returns(Batch601Dao.OVERDUE_RELIEF_APPLICATIONS, new RawRow("6", "d", null, "60", "1", "n", "e", null));
    returns(Batch601Dao.OVERDUE_STANDARDS_PROPOSALS, new RawRow("7", "d", "IDIR\\JSMITH", "61", "1", "n", "e", null));
    ClientNames names = dao.clientNames();
    assertThat(dao.overdueAmendments(names)).extracting(Batch601Item::type).containsExactly(Batch601ItemType.AMENDMENT);
    assertThat(dao.overdueReliefApplications(names)).extracting(Batch601Item::type)
        .containsExactly(Batch601ItemType.FRPA);
    // SIL_GET_CLIENT_NAME(SUBMITTED_BY_USERID): a user id is not a client number -> not found
    assertThat(dao.overdueStandardsProposals(names)).extracting(Batch601Item::submitterName).containsOnlyNulls();
    verify(clientDao).clientName("IDIR\\JSMITH");
  }

  @Test
  void submittedAmendmentsFoldToTheLegacyDistinctRowsWithTheirEvents() {
    returns(Batch601Dao.SUBMITTED_AMENDMENTS,
        new RawRow("2001", "2026-11-29", "1", "1", "1817", "Mackenzie", "dmk@gov.bc.ca", 10L),
        new RawRow("2001", "2026-11-29", "1", "1", "1817", "Mackenzie", "dmk@gov.bc.ca", 11L),
        new RawRow("2001", "2026-11-30", "1", "1", "1817", "Mackenzie", "dmk@gov.bc.ca", 12L),
        new RawRow("2002", "2026-11-30", "1", "1", "1817", "Mackenzie", "dmk@gov.bc.ca", 13L));
    List<Batch601Item> items = dao.submittedAmendments(dao.clientNames());
    assertThat(items).extracting(Batch601Item::id).containsExactly("2001", "2001", "2002");
    assertThat(items).extracting(Batch601Item::auditEventIds)
        .containsExactly(List.of(10L, 11L), List.of(12L), List.of(13L));
    assertThat(items).extracting(Batch601Item::type).containsOnly(Batch601ItemType.SUBMITTED_AMENDMENTS);
  }

  @Test
  void markEmailSentUpdatesOnlyTheGivenEvents() {
    when(jdbc.update(eq(Batch601Dao.MARK_EMAIL_SENT), any(SqlParameterSource.class))).thenReturn(2);
    assertThat(dao.markEmailSent(List.of(10L, 11L))).isEqualTo(2);
    ArgumentCaptor<SqlParameterSource> p = ArgumentCaptor.forClass(SqlParameterSource.class);
    verify(jdbc).update(eq(Batch601Dao.MARK_EMAIL_SENT), p.capture());
    assertThat(p.getValue().getValue("ids")).isEqualTo(List.of(10L, 11L));
  }

  @Test
  void markEmailSentWithNothingDoesNothing() {
    assertThat(dao.markEmailSent(List.of())).isZero();
    assertThat(dao.markEmailSent(null)).isZero();
    verify(jdbc, never()).update(anyString(), any(SqlParameterSource.class));
  }

  @Test
  void numbersAreReadAsLegacyGetStringText() throws Exception {
    ResultSet rs = mock(ResultSet.class);
    ResultSetMetaData md = mock(ResultSetMetaData.class);
    when(rs.getMetaData()).thenReturn(md);
    when(md.getColumnCount()).thenReturn(8);
    when(md.getColumnLabel(8)).thenReturn("AUDIT_EVENT_ID");
    when(rs.getObject("ITEM_ID")).thenReturn(new BigDecimal("2001"));
    when(rs.getString("SUBMITTED_DATE")).thenReturn("2026-11-29");
    when(rs.getObject("CLIENT_NUMBER")).thenReturn("00012345");
    when(rs.getObject("DAYS_OVERDUE")).thenReturn(new BigDecimal("61.0"));
    when(rs.getObject("ORG_UNIT_NO")).thenReturn(new BigDecimal("1817"));
    when(rs.getString("DISTRICT_NAME")).thenReturn("Mackenzie");
    when(rs.getString("DISTRICT_EMAIL_ADDRESS")).thenReturn(null);
    when(rs.getBigDecimal("AUDIT_EVENT_ID")).thenReturn(new BigDecimal("99"));
    assertThat(Batch601Dao.raw(rs, 0)).isEqualTo(
        new RawRow("2001", "2026-11-29", "00012345", "61", "1817", "Mackenzie", null, 99L));
  }
}
