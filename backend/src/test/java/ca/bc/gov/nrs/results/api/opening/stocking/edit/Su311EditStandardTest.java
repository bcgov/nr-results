package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_STANDARDS.edit_standard / edit_ssid, online path (V9.00880 :275-467, :673-1732). */
class Su311EditStandardTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final long OPENING = 42L;
  private static final BecFields BEC = new BecFields("CWH", "vm", "", "", "", "", "");
  private static final BigDecimal R1 = new BigDecimal("100");
  private static final BigDecimal R2 = new BigDecimal("200");

  private Su311Dao dao;
  private ValidateBgc bgc;
  private AuditService audit;
  private Su311EditStandard es;
  private Su311Dao.OpeningInfo opening;

  @BeforeEach
  void setUp() {
    dao = mock(Su311Dao.class);
    bgc = mock(ValidateBgc.class);
    audit = mock(AuditService.class);
    es = new Su311EditStandard(dao, bgc, audit);
    opening = new Su311Dao.OpeningInfo("APP", 3L, "2010-01-01", "FTML", 1817L, new BigDecimal("50"), "N", false);
    when(bgc.validate(any())).thenAnswer(i -> i.getArgument(0));
    when(dao.fspIds(any())).thenReturn(List.of());
    when(dao.regimeFacts(any())).thenReturn(new Su311Dao.RegimeFacts("APP", false, 0));
    when(dao.regimeCoversDistrict(any(), any())).thenReturn(true);
    // Mockito answers 0 for a Long; legacy's cursor found no row.
    when(dao.ssuWithLabel(anyLong(), any())).thenReturn(null);
  }

  private void existing(long ssu, Long regime) {
    when(dao.exists(ssu)).thenReturn(true);
    when(dao.unit(OPENING, ssu)).thenReturn(new Su311Dao.UnitRow(ssu, OPENING, "A", BigDecimal.TEN, null, "N", regime,
        1L, null, null, null, null, null, 5L, 1L, BEC, "N", "N", null));
  }

  private Su311EditStandard.Input in(Long ssu, BigDecimal regime, BigDecimal net, Su311Mode mode) {
    return new Su311EditStandard.Input(OPENING, ssu, "A", null, BEC, regime, net, "00012345", mode);
  }

  private static List<String> keys(Su311EditStandard.Result r) {
    return r.violations().stream().map(RuleViolation::key).toList();
  }

  @Test
  void minorAmendmentNeedsAFrpa197Regime() {
    existing(7L, null);
    Su311EditStandard.Result r = es.check(in(7L, R1, BigDecimal.ONE, Su311Mode.MIN), opening, USER);
    assertThat(keys(r)).containsExactly("results.web.usr.database.record.regimeNotValidForFRPA197");
    assertThat(r.violations().get(0).args()).containsExactly("100");
  }

  @Test
  void nonSpaChangeToA197RegimeWritesTheFrpa197Event() {
    existing(7L, null);
    when(dao.isElection197(R1)).thenReturn(true);
    Su311EditStandard.Result r = es.check(in(7L, R1, BigDecimal.ONE, Su311Mode.MIN), opening, USER);
    assertThat(r.violations()).isEmpty();
    verify(audit).auditFrpa197RegimeChange(OPENING, 100L, null, "197", null, "N", "IDIR\\JSMITH", false);
    verify(audit, never()).auditRegimeChange(anyLong(), any(), any(), anyString(), any(), anyString(), anyString(),
        eq(false));
  }

  @Test
  void spaRegimeChangeFromARegimeWithFspsAuditsTheRegimeChange() {
    existing(7L, 100L);
    when(dao.fspIds(R1)).thenReturn(List.of("55"));
    assertThat(es.check(in(7L, R2, BigDecimal.ONE, Su311Mode.SPA), opening, USER).violations()).isEmpty();
    verify(audit).auditRegimeChange(OPENING, 200L, 100L, "SPA", null, "N", "IDIR\\JSMITH", false);
  }

  @Test
  void spaChangeFromAnFsplessRegimeToAnFspRegimeThatIsNot197IsRefused() {
    existing(7L, 100L);
    when(dao.fspIds(R2)).thenReturn(List.of("66"));
    assertThat(keys(es.check(in(7L, R2, BigDecimal.ONE, Su311Mode.SPA), opening, USER)))
        .containsExactly("results.web.usr.database.record.regimeNotValidForFRPA197");
  }

  @Test
  void spaChangeToA197RegimeFromAnFsplessOneIsThe197Event() {
    existing(7L, 100L);
    when(dao.isElection197(R2)).thenReturn(true);
    when(dao.fspIds(R2)).thenReturn(List.of("66"));
    assertThat(es.check(in(7L, R2, BigDecimal.ONE, Su311Mode.SPA), opening, USER).violations()).isEmpty();
    verify(audit).auditFrpa197RegimeChange(OPENING, 200L, 100L, "197", null, "N", "IDIR\\JSMITH", false);
  }

  @Test
  void freeGrowingDeclaredBlocksARegimeChange() {
    existing(7L, 100L);
    when(dao.fspIds(R1)).thenReturn(List.of("55"));
    when(dao.freeGrowingDeclared(7L)).thenReturn(true);
    assertThat(keys(es.check(in(7L, R2, BigDecimal.ONE, Su311Mode.SPA), opening, USER)))
        .containsExactly("results.web.usr.database.record.cannot.amendSU.milestone.FG");
  }

  @Test
  void suLabelMustBeUniqueAndNotInTheAmendmentForANewSu() {
    when(dao.ssuWithLabel(OPENING, "A")).thenReturn(9L);
    when(dao.amendmentHasLabel(OPENING, "A")).thenReturn(true);
    assertThat(keys(es.check(in(null, null, BigDecimal.ONE, Su311Mode.COR), opening, USER))).containsExactly(
        "results.web.usr.database.record.SUExists", "results.web.usr.database.record.SUAmdExists");
    existing(9L, null);
    assertThat(es.check(in(9L, null, BigDecimal.ONE, Su311Mode.COR), opening, USER).violations()).isEmpty();
  }

  @Test
  void netAreaRules() {
    existing(7L, null);
    assertThat(keys(es.check(in(7L, null, new BigDecimal("60"), Su311Mode.COR), opening, USER)))
        .containsExactly("results.web.usr.database.record.SUNetAreaOpening");
    when(dao.totalNetArea(OPENING, 7L, new BigDecimal("30"))).thenReturn(new BigDecimal("51"));
    assertThat(keys(es.check(in(7L, null, new BigDecimal("30"), Su311Mode.COR), opening, USER)))
        .containsExactly("results.web.usr.database.gross.area");
  }

  @Test
  void becRulesAndCanonicalValues() {
    existing(7L, null);
    BecFields canonical = new BecFields("CWH", "vm", "1", "", "", "", "");
    when(bgc.validate(any())).thenReturn(canonical);
    assertThat(es.check(in(7L, null, BigDecimal.ONE, Su311Mode.COR), opening, USER).bec()).isEqualTo(canonical);

    when(bgc.validate(any())).thenReturn(null);
    assertThat(keys(es.check(in(7L, null, BigDecimal.ONE, Su311Mode.COR), opening, USER)))
        .containsExactly("results.web.usr.database.record.badBEC");
    Su311EditStandard.Input series = new Su311EditStandard.Input(OPENING, 7L, "A", null,
        new BecFields("CWH", "vm", "", "", "01", "", ""), null, BigDecimal.ONE, "", Su311Mode.COR);
    assertThat(keys(es.check(series, opening, USER)))
        .containsExactly("results.web.usr.database.record.badBECSiteSeries");
  }

  @Test
  void subzoneWithoutZoneAndSitePlanCategoryNeedsZoneAndSubzone() {
    when(bgc.validate(any())).thenReturn(null);
    when(dao.sitePlanCategory("FTML")).thenReturn(true);
    Su311EditStandard.Input noZone = new Su311EditStandard.Input(OPENING, null, "A", null,
        new BecFields("", "vm", "", "", "", "", ""), null, BigDecimal.ONE, "", Su311Mode.COR);
    assertThat(keys(es.check(noZone, opening, USER))).containsExactly("results.web.usr.database.record.badBEC",
        "results.web.usr.database.record.badBECZone", "results.web.usr.database.record.badBECSPExempt");
  }

  @Test
  void editSsidChecks() {
    when(dao.regimeFacts(R1)).thenReturn(null);
    assertThat(keys(es.check(in(null, R1, BigDecimal.ONE, Su311Mode.COR), opening, USER)))
        .containsExactly("results.web.usr.database.record.regimeNRF");

    when(dao.regimeFacts(R1)).thenReturn(new Su311Dao.RegimeFacts("DFT", true, 2));
    when(dao.regimeCoversDistrict(R1, 1817L)).thenReturn(false);
    assertThat(keys(es.check(in(null, R1, BigDecimal.ONE, Su311Mode.COR), opening, USER))).containsExactly(
        "results.web.usr.database.record.regimeAPP", "results.web.usr.database.record.regimeExpired",
        "results.web.usr.database.record.regimeClient", "results.web.usr.database.record.regimeDistrict");
  }

  @Test
  void expiredAndClientOnlyWhenTheRegimeChanges() {
    existing(7L, 100L);
    when(dao.regimeFacts(R1)).thenReturn(new Su311Dao.RegimeFacts("APP", true, 2));
    assertThat(es.check(in(7L, R1, BigDecimal.ONE, Su311Mode.COR), opening, USER).violations()).isEmpty();
  }
}
