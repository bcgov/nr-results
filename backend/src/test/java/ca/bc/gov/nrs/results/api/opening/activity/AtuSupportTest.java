package ca.bc.gov.nrs.results.api.opening.activity;

import static ca.bc.gov.nrs.results.api.opening.activity.AtuTestJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** AtuProjects, AtuAudit, AtuLegacyErrors, AtuTolerance. */
class AtuSupportTest {

  // ── RESULTS_SILVICULTURE_PROJECT ──────────────────────────────────────

  @Test
  void projectKeyIsParsedWithOracleSubstrAndBadYearsGiveNull() {
    AtuTestJdbc db = new AtuTestJdbc().scalar(AtuProjects.KEY, 77L);
    AtuProjects p = new AtuProjects(db.jdbc, mock(AuditService.class));
    assertThat(p.keyOf("SU2010DKA12345")).isEqualTo(77L);
    assertThat(db.last(AtuProjects.KEY).params()).containsEntry("base", "SU").containsEntry("year", new BigDecimal(2010))
        .containsEntry("org", "DKA").containsEntry("seq", "12345");
    db.calls.clear();
    assertThat(p.keyOf("SU20x0DKA1")).isNull();
    assertThat(p.keyOf("SU2010DKA")).isNull(); // SUBSTR(10) is NULL: nothing matches
    assertThat(p.keyOf(null)).isNull();
    assertThat(db.calls).isEmpty();
  }

  @Test
  void projectIdIsBuiltFromItsParts() {
    AtuTestJdbc db = new AtuTestJdbc().rows(AtuProjects.PROJECT_ID, List.of(row("SILV_BASE_CODE", "PL",
        "FISCAL_YEAR", new BigDecimal(2006), "ORG_UNIT_CODE", "DCR", "PROJECT_SEQUENCE", "0005")));
    assertThat(new AtuProjects(db.jdbc, mock(AuditService.class)).projectIdOf(5L)).isEqualTo("PL2006DCR0005");
    assertThat(AtuProjects.substr("abc", 2, 5)).isEqualTo("bc");
    assertThat(AtuProjects.substr("abc", 4, 1)).isNull();
  }

  // ── audit events ──────────────────────────────────────────────────────

  @Test
  void updateEventOnlyForUpdatableStatusesWithTheLegacyText() {
    AuditService audit = mock(AuditService.class);
    AtuAudit a = new AtuAudit(audit);
    assertThat(a.updateEventIfUpdatable(42L, "DFT", "IDIR\\A")).isNull();
    verify(audit, never()).startEvent(any());
    audit = mock(AuditService.class);
    new AtuAudit(audit).updateEventIfUpdatable(42L, "APP", "IDIR\\A");
    InOrder o = inOrder(audit);
    o.verify(audit).stop();
    o.verify(audit).startEvent(AuditEventRequest.forOpening(42L, "UPD", "Opening/related details were modified.",
        "IDIR\\A").withOpeningStatus("APP"));
  }

  @Test
  void deleteEventHasTheTrailingSpaceAndLooksUpTheStatus() {
    AuditService audit = mock(AuditService.class);
    new AtuAudit(audit).deleteEvent(42L, 9L, "DN", "IDIR\\A");
    verify(audit).startEvent(AuditEventRequest.forOpening(42L, "DEL",
        "Deleting Activity: Activity ID=9; Activity Base = DN ", "IDIR\\A"));
  }

  // ── legacy message parsing ────────────────────────────────────────────

  @Test
  void legacyErrorTextIsSplitLikePackageErrorMessage() {
    List<RuleViolation> l = AtuLegacyErrors.parse("a.b;c.d:X,Y;;e.f:,Z,~W;g");
    assertThat(l).extracting(RuleViolation::key).containsExactly("a.b", "c.d", "e.f", "g");
    assertThat(l.get(1).args()).containsExactly("X", "Y");
    assertThat(l.get(2).args()).containsExactly("Z");
    assertThat(l.get(2).severity()).isEqualTo(RuleViolation.Severity.WARNING);
    assertThat(AtuLegacyErrors.parse("")).isEmpty();
  }

  // ── RESULTS_ACTIVITY tolerance ────────────────────────────────────────

  @Test
  void treatedAreaToleranceBranchesOnTheCategory() {
    AtuTestJdbc db = new AtuTestJdbc().scalar(AtuDao.actXrefSql(false, true), 1L).scalar(AtuDao.UOM, "HA");
    AtuTolerance t = new AtuTolerance(new AtuDao(db.jdbc));
    BigDecimal gross = new BigDecimal("8");
    // Categorised: PL is checked, DN is checked without a unit lookup.
    assertThat(t.isTreatedAreaInTolerance("PL", "PL", null, new BigDecimal("10.01"), gross, "FTML")).isFalse();
    assertThat(t.isTreatedAreaInTolerance("PL", "PL", null, new BigDecimal("10"), gross, "FTML")).isTrue();
    assertThat(t.isTreatedAreaInTolerance("DN", "PL", null, new BigDecimal("11"), gross, "FTML")).isFalse();
    assertThat(t.isTreatedAreaInTolerance("SU", "PL", null, new BigDecimal("99"), gross, "FTML")).isTrue();
    // NULL / NREQ category: PL and DN exempt.
    assertThat(t.isTreatedAreaInTolerance("PL", "PL", null, new BigDecimal("99"), gross, null)).isTrue();
    assertThat(t.isTreatedAreaInTolerance("DN", "PL", null, new BigDecimal("99"), gross, "NREQ")).isTrue();
    assertThat(t.isTreatedAreaInTolerance("MA", "PL", null, new BigDecimal("99"), gross, null)).isFalse();
    // NULLs are within tolerance.
    assertThat(t.isTreatedAreaInTolerance("MA", "PL", null, null, gross, null)).isTrue();
    assertThat(t.isTreatedAreaInTolerance(null, "PL", null, BigDecimal.TEN, gross, null)).isTrue();
  }

  @Test
  void treesPlantedTolerance() {
    assertThat(AtuTolerance.isTreesPlantedInTolerance(new BigDecimal("2"), new BigDecimal("6000"))).isTrue();
    assertThat(AtuTolerance.isTreesPlantedInTolerance(new BigDecimal("2"), new BigDecimal("6001"))).isFalse();
    assertThat(AtuTolerance.isTreesPlantedInTolerance(null, new BigDecimal("6001"))).isTrue();
  }
}
