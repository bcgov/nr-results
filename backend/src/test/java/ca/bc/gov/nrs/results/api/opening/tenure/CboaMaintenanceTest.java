package ca.bc.gov.nrs.results.api.opening.tenure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao.CboaKey;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao.ReconcileRow;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao.Rollup;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao.Snapshot;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;

/** RESULTS_CUT_BLOCK_OPEN_ADMIN (V9.00857): ASSIGN_TENURE, SET_PRIME, RECONCILE, 9-arg MAINLINE. */
class CboaMaintenanceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final long OPENING = 42L;
  private static final BigDecimal GROSS = new BigDecimal("12.5");

  private CboaDao dao;
  private CboaMaintenance m;

  @BeforeEach
  void setUp() {
    dao = mock(CboaDao.class);
    m = new CboaMaintenance(dao);
    when(dao.reconcileRows(anyLong())).thenReturn(List.of());
  }

  private static Timestamp day(String d) {
    return Timestamp.valueOf(d + " 00:00:00");
  }

  // ---- GET_OPENING_GROSS_AREA

  @Test
  void openingGrossAreaIsThePrimeRowsNullWithoutOneAndFailsWithTwo() {
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of(GROSS));
    assertThat(m.openingGrossArea(OPENING)).isEqualByComparingTo("12.5");
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of());
    assertThat(m.openingGrossArea(OPENING)).isNull();
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of(GROSS, GROSS));
    assertThatThrownBy(() -> m.openingGrossArea(OPENING)).isInstanceOf(IncorrectResultSizeDataAccessException.class);
  }

  // ---- ASSIGN_TENURE (lines 707-889)

  @Test
  void assignTenure_blockResolvesTheFtaRowThenClaimsItAndDeletesTheLeftoverBlankRow() {
    TenureValues in = new TenureValues("A12345", null, "B1", null);
    when(dao.resolveByBlock(in)).thenReturn(List.of(new CboaKey(9L, "A12345", " ", "B1", "TM1", null)));
    when(dao.claimRow(eq(OPENING), any(), eq("N"), eq(GROSS), eq(USER))).thenReturn(1);

    m.assignTenure(OPENING, in, GROSS, "N", USER);

    TenureValues resolved = new TenureValues("A12345", " ", "B1", "TM1");
    verify(dao).claimRow(OPENING, resolved, "N", GROSS, USER);
    verify(dao).deleteBlankRows(OPENING);
    verify(dao, never()).fillBlankRow(anyLong(), any(), anyString(), any(), any());
    verify(dao, never()).insertTenure(anyLong(), any(), anyString(), any(), any());
    verify(dao, never()).clearPrime(anyLong(), any());
  }

  @Test
  void assignTenure_noFtaRowFillsTheBlankRow() {
    TenureValues in = new TenureValues("A12345", null, null, null);
    when(dao.claimRow(anyLong(), any(), anyString(), any(), any())).thenReturn(0);
    when(dao.fillBlankRow(anyLong(), any(), anyString(), any(), any())).thenReturn(1);

    m.assignTenure(OPENING, in, null, "N", USER);

    // Licence only: the CP, block and mark are dropped (lines 742-744).
    verify(dao).fillBlankRow(OPENING, new TenureValues("A12345", null, null, null), "N", null, USER);
    verify(dao, never()).insertTenure(anyLong(), any(), anyString(), any(), any());
    verify(dao, never()).deleteBlankRows(anyLong());
  }

  @Test
  void assignTenure_licenceOnlyDropsAnEnteredTimberMark() {
    m.assignTenure(OPENING, new TenureValues("A12345", null, null, "TM1"), null, "N", USER);
    verify(dao).claimRow(OPENING, new TenureValues("A12345", null, null, null), "N", null, USER);
  }

  @Test
  void assignTenure_noFtaRowNorBlankRowInsertsOne() {
    TenureValues in = new TenureValues("A12345", "1", null, null);
    when(dao.resolveByPermit(in)).thenReturn(List.<String[]>of(new String[] {"A12345", "1", "TM9"}));

    m.assignTenure(OPENING, in, GROSS, "N", USER);

    verify(dao).insertTenure(OPENING, new TenureValues("A12345", "1", null, "TM9"), "N", GROSS, USER);
  }

  @Test
  void assignTenure_unguardedSelectIntoFailsAsASystemError() {
    TenureValues in = new TenureValues("A12345", null, "B1", null);
    when(dao.resolveByBlock(in)).thenReturn(List.of());
    assertThatThrownBy(() -> m.assignTenure(OPENING, in, GROSS, "Y", USER))
        .isInstanceOf(EmptyResultDataAccessException.class);
    CboaKey k = new CboaKey(1L, "A12345", " ", "B1", "TM1", null);
    when(dao.resolveByBlock(in)).thenReturn(List.of(k, k));
    assertThatThrownBy(() -> m.assignTenure(OPENING, in, GROSS, "Y", USER))
        .isInstanceOf(IncorrectResultSizeDataAccessException.class);
  }

  @Test
  void assignTenure_primeRunsSetPrimeWithTheResolvedValuesThenReconcile() {
    TenureValues in = new TenureValues("A12345", null, "B1", null);
    when(dao.resolveByBlock(in)).thenReturn(List.of(new CboaKey(9L, "A12345", " ", "B1", "TM1", null)));
    when(dao.claimRow(anyLong(), any(), anyString(), any(), any())).thenReturn(1);
    when(dao.setPrime(anyLong(), any(), any())).thenReturn(1);

    m.assignTenure(OPENING, in, GROSS, "Y", USER);

    InOrder o = inOrder(dao);
    o.verify(dao).claimRow(eq(OPENING), any(), eq("Y"), eq(GROSS), eq(USER));
    o.verify(dao).deleteBlankRows(OPENING);
    o.verify(dao).clearPrime(OPENING, USER);
    o.verify(dao).setPrime(OPENING, new TenureValues("A12345", " ", "B1", "TM1"), USER);
    o.verify(dao).reconcileRows(OPENING);
  }

  // ---- SET_PRIME (lines 591-665)

  @Test
  void setPrime_noMatchingRowIsTheKeyedModifiedMessage() {
    when(dao.setPrime(anyLong(), any(), any())).thenReturn(0);
    assertThatThrownBy(() -> m.setPrime(OPENING, new TenureValues("A1", null, "B1", null), USER))
        .satisfies(e -> {
          RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
          assertThat(v.key()).isEqualTo("results.web.usr.database.record.modified");
          assertThat(v.args()).containsExactly("RESULTS_CUT_BLOCK_OPEN_ADMIN", "SET_PRIME", "CBOA");
        });
    verify(dao).clearPrime(OPENING, USER);
    verify(dao, never()).reconcileRows(anyLong());
  }

  // ---- RECONCILE (lines 498-581)

  @Test
  void reconcile_primeRowAlsoTakesTheUnassignedDisturbances() {
    ReconcileRow prime = new ReconcileRow(1L, 4L, "Y", new BigDecimal("3"), day("2020-05-01"), day("2020-06-01"));
    ReconcileRow other = new ReconcileRow(2L, 7L, "N", BigDecimal.ZERO, null, null);
    when(dao.reconcileRows(OPENING)).thenReturn(List.of(prime, other));
    when(dao.unassignedDisturbance(OPENING))
        .thenReturn(new Rollup(new BigDecimal("2"), day("2020-04-01"), day("2020-05-15")));

    m.reconcile(OPENING, GROSS, USER);

    ArgumentCaptor<Rollup> v = ArgumentCaptor.forClass(Rollup.class);
    verify(dao).reconcileRow(eq(prime), eq(GROSS), v.capture(), eq(USER));
    assertThat(v.getValue().area()).isEqualByComparingTo("5");
    assertThat(v.getValue().start()).isEqualTo(day("2020-04-01")); // earlier unassigned start wins
    assertThat(v.getValue().end()).isEqualTo(day("2020-06-01")); // later prime end kept
    verify(dao).reconcileRow(other, GROSS, new Rollup(BigDecimal.ZERO, null, null), USER);
  }

  @Test
  void reconcile_primeWithNoDatesTakesTheUnassignedOnesEvenNull() {
    ReconcileRow prime = new ReconcileRow(1L, 4L, "Y", null, null, null);
    when(dao.reconcileRows(OPENING)).thenReturn(List.of(prime));
    when(dao.unassignedDisturbance(OPENING)).thenReturn(new Rollup(null, null, null));

    m.reconcile(OPENING, null, USER);

    verify(dao).reconcileRow(prime, null, new Rollup(BigDecimal.ZERO, null, null), USER);
  }

  // ---- 9-arg MAINLINE (lines 214-490)

  @Test
  void rollUp_threeValuedChangedTestUpdatesWhenANewValueIsNull() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.rowsByIndicator(anyLong(), anyString(), anyBoolean(), any())).thenReturn(List.of());
    when(dao.disturbanceOfTenure(anyLong(), anyBoolean(), any(), any(), any()))
        .thenReturn(new Rollup(null, null, null));
    CboaKey old = new CboaKey(1L, "A1", " ", "B1", "TM1", GROSS);

    m.rollUpPrimeChange(OPENING, old, 'Y', 'N', USER);

    // Old cursors read after the flag flipped: old = 0 / NULL; new SUM of nothing = NULL -> "changed".
    verify(dao).rowsByIndicator(OPENING, "Y", true, new TenureValues("A1", " ", "B1", "TM1"));
    verify(dao).disturbanceOfTenure(OPENING, false, "A1", " ", "B1");
    verify(dao).updateRollup(OPENING, false, new TenureValues("A1", " ", "B1", "TM1"), GROSS,
        new Rollup(null, null, null), USER);
  }

  @Test
  void rollUp_nothingChangedWhenEveryValueIsEqualAndPresent() {
    Timestamp s = day("2020-01-01");
    Timestamp e = day("2020-02-01");
    when(dao.countForOpening(OPENING)).thenReturn(3);
    when(dao.rowsByIndicator(anyLong(), anyString(), anyBoolean(), any()))
        .thenReturn(List.of(new Snapshot(GROSS, new BigDecimal("4.0"), s, e)));
    when(dao.disturbanceOfTenure(anyLong(), anyBoolean(), any(), any(), any()))
        .thenReturn(new Rollup(new BigDecimal("4"), s, e));

    m.rollUpPrimeChange(OPENING, new CboaKey(2L, "A1", " ", "B2", "TM1", GROSS), 'N', 'Y', USER);

    verify(dao).disturbanceOfTenure(OPENING, true, "A1", " ", "B2");
    verify(dao, never()).updateRollup(anyLong(), anyBoolean(), any(), any(), any(), any());
  }

  @Test
  void rollUp_nullCpBecomesASpaceAndAMissingMarkComesFromFtaCutBlock() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.ftaLicencePermits(anyString(), anyString())).thenReturn(List.of());
    when(dao.rowsByIndicator(anyLong(), anyString(), anyBoolean(), any())).thenReturn(List.of());
    when(dao.disturbanceOfTenure(anyLong(), anyBoolean(), any(), any(), any()))
        .thenReturn(new Rollup(BigDecimal.ONE, day("2020-01-01"), day("2020-01-02")));
    when(dao.ftaTimberMarks("A1", "2", "B1")).thenReturn(List.of("M1", "M2"));

    // Licence + CP + block and no mark: the mark is the last FTA CUT_BLOCK row's.
    m.rollUpPrimeChange(OPENING, new CboaKey(1L, "A1", "2", "B1", null, null), 'N', 'Y', USER);
    verify(dao).rowsByIndicator(OPENING, "N", true, new TenureValues("A1", "2", "B1", "M2"));

    // Block, mark and no CP: licence / CP from FTA CUT_BLOCK by mark and block (none found: NULL).
    m.rollUpPrimeChange(OPENING, new CboaKey(1L, "A1", null, "B1", "TM1", null), 'N', 'Y', USER);
    verify(dao).ftaLicencePermits("TM1", "B1");
    verify(dao).disturbanceOfTenure(eq(OPENING), eq(true), isNull(), isNull(), eq("B1"));
    // A NULL gross keeps the old one (0 here): area 1 differs from old 0 -> update the raw tenure's row.
    verify(dao).updateRollup(eq(OPENING), eq(false), eq(new TenureValues("A1", null, "B1", "TM1")),
        eq(BigDecimal.ZERO), any(), eq(USER));
  }

  @Test
  void rollUp_singleTenureUpdatesEveryRowOfTheOpening() {
    when(dao.countForOpening(OPENING)).thenReturn(1);
    when(dao.rowsByIndicator(anyLong(), anyString(), anyBoolean(), any())).thenReturn(List.of());
    when(dao.disturbanceOfTenure(anyLong(), anyBoolean(), any(), any(), any()))
        .thenReturn(new Rollup(null, null, null));
    m.rollUpPrimeChange(OPENING, new CboaKey(1L, "A1", " ", "B1", "TM1", GROSS), 'Y', 'N', USER);
    verify(dao).rowsByIndicator(OPENING, "Y", false, new TenureValues("A1", " ", "B1", "TM1"));
    verify(dao).updateRollup(eq(OPENING), eq(true), any(), eq(GROSS), any(), eq(USER));
  }

  @Test
  void sqlNotEqualIsOnlyTrueForTwoDifferentValues() {
    assertThat(CboaMaintenance.differs(BigDecimal.ONE, new BigDecimal("1.00"))).isFalse();
    assertThat(CboaMaintenance.differs(BigDecimal.ONE, BigDecimal.TEN)).isTrue();
    assertThat(CboaMaintenance.differs((BigDecimal) null, BigDecimal.TEN)).isFalse();
    assertThat(CboaMaintenance.differs((Timestamp) null, day("2020-01-01"))).isFalse();
  }
}
