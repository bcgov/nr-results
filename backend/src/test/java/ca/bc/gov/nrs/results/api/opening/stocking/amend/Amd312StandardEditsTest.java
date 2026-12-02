package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.EditOpening;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.PriorRegime;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.Regime;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.SpatialDates;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_STANDARDS.edit_standard_amd (online) and edit_ssid, V9.00880. */
class Amd312StandardEditsTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0);
  private static final BecFields BEC = new BecFields("IDF", "dk", "", "", "", "", "");

  private Amd312Dao dao;
  private Amd312StandardEdits edits;

  @BeforeEach
  void setUp() {
    dao = mock(Amd312Dao.class);
    edits = new Amd312StandardEdits(dao);
    when(dao.editOpening(42L)).thenReturn(new EditOpening(1817L, "FTML", new BigDecimal("20"), "Y",
        LocalDate.of(2010, 1, 1)));
    when(dao.regimeOf(anyString(), anyLong())).thenReturn(new PriorRegime(true, null));
    when(dao.spatialDates(eq(42L), any())).thenReturn(new SpatialDates(null, null, NOW));
    when(dao.validateBgc(any())).thenAnswer(i -> i.getArgument(0));
    when(dao.milestones(anyLong())).thenReturn(List.of());
    when(dao.regimeCoversDistrict(anyLong(), any())).thenReturn(true);
    // Mockito answers 0L for a Long; legacy found no row (NULL).
    when(dao.amdSuByLabel(anyLong(), any())).thenReturn(null);
    when(dao.totalNetArea(anyLong(), any(), any())).thenReturn(null);
  }

  private List<String> keys(Long ssu, String netArea, Long regime) {
    return edits.edit(42L, ssu, "A", new BigDecimal(5), BEC, regime, netArea == null ? null : new BigDecimal(netArea),
        "00012345").errors().stream().map(RuleViolation::key).toList();
  }

  @Test
  void suLabelUsedByAnotherAmendedSu() {
    when(dao.amdSuByLabel(42L, "A")).thenReturn(8L);
    assertThat(keys(7L, "5", null)).containsExactly("results.web.usr.database.record.SUExists");
    when(dao.amdSuByLabel(42L, "A")).thenReturn(7L);
    assertThat(keys(7L, "5", null)).isEmpty();
  }

  @Test
  void netAreaRules() {
    assertThat(keys(7L, null, null)).containsExactly("results.web.usr.database.record.SUNetAreaZero");
    assertThat(keys(7L, "0", null)).isEmpty();
    assertThat(keys(7L, "25", null)).containsExactly("results.web.usr.database.record.SUNetAreaOpening");
    when(dao.totalNetArea(eq(42L), eq(7L), any())).thenReturn(new BigDecimal("21"));
    assertThat(keys(7L, "5", null)).containsExactly("results.web.usr.database.gross.area");
  }

  @Test
  void invalidBecIsSiteSeriesOrPlainByWhatWasEntered() {
    when(dao.validateBgc(any())).thenReturn(null);
    assertThat(keys(7L, "5", null)).containsExactly("results.web.usr.database.record.badBEC");
    BecFields withSeries = new BecFields("IDF", "dk", "", "", "01", "", "");
    assertThat(edits.edit(42L, 7L, "A", null, withSeries, null, new BigDecimal(5), "").errors())
        .extracting(RuleViolation::key).containsExactly("results.web.usr.database.record.badBECSiteSeries");
  }

  @Test
  void validBecValuesComeBackInTheTablesCase() {
    BecFields canonical = new BecFields("IDF", "dk", "1", "", "", "", "");
    when(dao.validateBgc(any())).thenReturn(canonical);
    assertThat(edits.edit(42L, 7L, "A", null, BEC, null, new BigDecimal(5), "").bec()).isEqualTo(canonical);
  }

  @Test
  void regimeChangeAfterFreeGrowingIsRefused() {
    when(dao.regimeOf("stocking_standard_unit_amd", 7L)).thenReturn(new PriorRegime(true, 100L));
    when(dao.milestones(7L)).thenReturn(List.of(new Amd312Milestones.Row("FG", null, null, "Y", null, null)));
    when(dao.regime(200L)).thenReturn(regime("APP", null, 0));
    assertThat(keys(7L, "5", 200L)).containsExactly("results.web.usr.database.record.SUUpdateRegime");
  }

  @Test
  void newSuRulesNeedNoRowInEitherTable() {
    when(dao.editOpening(42L)).thenReturn(new EditOpening(1817L, "FTML", new BigDecimal("20"), "N",
        LocalDate.of(2003, 1, 1)));
    when(dao.sitePlanCategory("FTML")).thenReturn(true);
    BecFields noSubzone = new BecFields("IDF", "", "", "", "", "", "");
    assertThat(edits.edit(42L, null, "B", new BigDecimal(101), noSubzone, null, new BigDecimal(5), "").errors())
        .extracting(RuleViolation::key).containsExactly("results.web.usr.database.record.badBECSPExempt",
            "results.web.usr.database.record.maxAllowSDP100", "results.web.usr.database.record.regimeSPExempt");
  }

  @Test
  void spatialRequiredUsesThreeValuedLogic() {
    LocalDateTime req = LocalDate.of(2006, 1, 1).atStartOfDay();
    // no required date: never
    assertThat(Amd312StandardEdits.spatialRequired(new SpatialDates(null, null, NOW), null)).isFalse();
    // approved before release and spatial (none) before conversion: exempt
    assertThat(Amd312StandardEdits.spatialRequired(new SpatialDates(req, null, NOW), LocalDate.of(2003, 1, 1)))
        .isFalse();
    // approved after release: required
    assertThat(Amd312StandardEdits.spatialRequired(new SpatialDates(req, null, NOW), LocalDate.of(2004, 1, 1)))
        .isTrue();
    // no approval date and old spatial: NULL AND TRUE is NULL, NOT NULL is NULL: not required
    assertThat(Amd312StandardEdits.spatialRequired(new SpatialDates(req, null, NOW), null)).isFalse();
    // no approval date and spatial after the conversion: required
    assertThat(Amd312StandardEdits.spatialRequired(new SpatialDates(req, LocalDateTime.of(2007, 1, 1, 0, 0), NOW),
        null)).isTrue();
  }

  @Test
  void spatialErrorNamesTheCategoryAndDate() {
    when(dao.spatialDates(eq(42L), any())).thenReturn(new SpatialDates(LocalDate.of(2006, 1, 1).atStartOfDay(),
        null, NOW));
    assertThat(edits.edit(42L, 7L, "A", null, BEC, null, new BigDecimal(5), "").errors())
        .containsExactly(RuleViolation.error("results.web.usr.database.record.spatialReqd", "FTML", "2006-01-01"));
  }

  @Test
  void editSsidChecksExpiryAndClientOnlyWhenTheLiveRegimeChanges() {
    when(dao.regime(200L)).thenReturn(regime("SUB", LocalDate.of(2020, 1, 1), 2));
    when(dao.regimeHasClient(200L, "00012345")).thenReturn(false);
    when(dao.regimeOf("stocking_standard_unit", 7L)).thenReturn(new PriorRegime(true, 100L));
    assertThat(edits.editSsid(200L, 7L, 1817L, "00012345", NOW.toLocalDate())).extracting(RuleViolation::key)
        .containsExactly("results.web.usr.database.record.regimeAPP", "results.web.usr.database.record.regimeExpired",
            "results.web.usr.database.record.regimeClient");
    // an SU only in the amendment: not "changed"
    when(dao.regimeOf("stocking_standard_unit", 7L)).thenReturn(new PriorRegime(false, null));
    assertThat(edits.editSsid(200L, 7L, 1817L, "00012345", NOW.toLocalDate())).extracting(RuleViolation::key)
        .containsExactly("results.web.usr.database.record.regimeAPP");
    when(dao.regime(300L)).thenReturn(null);
    assertThat(edits.editSsid(300L, 7L, 1817L, "", NOW.toLocalDate())).extracting(RuleViolation::key)
        .containsExactly("results.web.usr.database.record.regimeNRF");
    when(dao.regimeCoversDistrict(200L, 1817L)).thenReturn(false);
    assertThat(edits.editSsid(200L, 7L, 1817L, "", NOW.toLocalDate())).extracting(RuleViolation::key)
        .contains("results.web.usr.database.record.regimeDistrict");
  }

  private static Regime regime(String status, LocalDate expiry, long clients) {
    return new Regime(200L, "R", status, null, expiry, "Y", null, null, null, null, null, "", clients);
  }
}
