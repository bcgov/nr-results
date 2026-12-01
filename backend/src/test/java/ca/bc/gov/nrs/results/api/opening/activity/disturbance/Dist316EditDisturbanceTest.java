package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuTolerance;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_ACTIVITY.edit_disturbance online (V9.00847 252-731), one test per rule. */
class Dist316EditDisturbanceTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
  private Dist316Dao dao;
  private AtuTolerance tolerance;
  private CboaMaintenance cboa;
  private Dist316EditDisturbance edit;

  @BeforeEach
  void setUp() {
    dao = mock(Dist316Dao.class);
    tolerance = mock(AtuTolerance.class);
    cboa = mock(CboaMaintenance.class);
    edit = new Dist316EditDisturbance(dao, tolerance, cboa);
    when(dao.licenceExists(anyString())).thenReturn(true);
    when(dao.tenureCount(anyLong(), any(), any(), any())).thenReturn(1L);
    when(dao.codeEffective(anyString(), anyString(), anyString())).thenReturn(true);
    when(dao.techniqueInXref(any(), any())).thenReturn(true);
    when(dao.silvSystemXrefExists(any(), any(), any())).thenReturn(true);
    when(tolerance.isTreatedAreaInTolerance(any(), any(), any(), any(), any(), any())).thenReturn(true);
  }

  static Dist316EditDisturbance.Input in(Long atuId, String file, String cp, String block, String code,
      String system, String variant, String phase, LocalDate start, LocalDate end, BigDecimal area, String done) {
    return new Dist316EditDisturbance.Input(atuId, null, area, 42L, "FTML", end, "Y", "DN", null, file, cp, block,
        code, start, system, phase, variant, done);
  }

  static Dist316EditDisturbance.Input ok() {
    return in(null, null, null, null, "B", null, null, null, LocalDate.of(2020, 1, 1), null, BigDecimal.ONE, "N");
  }

  private List<String> keys(Dist316EditDisturbance.Input i) {
    return edit.validate(i, TODAY).stream().map(RuleViolation::key).toList();
  }

  @Test
  void validDisturbancePasses() {
    assertThat(keys(ok())).isEmpty();
  }

  @Test
  void rule2LicenceNotInProvForestUse() {
    when(dao.licenceExists("A1")).thenReturn(false);
    assertThat(keys(in(null, "A1", null, "B1", "B", null, null, null, LocalDate.of(2020, 1, 1), null,
        BigDecimal.ONE, "N"))).containsExactly(Dist316EditDisturbance.LICENCE_NOT_FOUND);
  }

  @Test
  void rule4TenureMustBeOnTheOpening() {
    when(dao.tenureCount(42L, "A1", null, null)).thenReturn(0L);
    assertThat(keys(in(null, "A1", null, null, "B", null, null, null, LocalDate.of(2020, 1, 1), null,
        BigDecimal.ONE, "N"))).containsExactly(Dist316EditDisturbance.DIST_TENURE);
  }

  @Test
  void rule5DuplicateWhenAddingWithOneOrChangingWithTwo() {
    assertThat(Dist316EditDisturbance.isDuplicate(null, 1)).isTrue();
    assertThat(Dist316EditDisturbance.isDuplicate(null, 0)).isFalse();
    assertThat(Dist316EditDisturbance.isDuplicate(9L, 1)).isFalse();
    assertThat(Dist316EditDisturbance.isDuplicate(9L, 2)).isTrue();
    when(dao.duplicateCount(eq(42L), eq("DN"), isNull(), eq(BigDecimal.ONE), isNull(), eq("Y"))).thenReturn(1L);
    assertThat(keys(ok())).containsExactly(Dist316EditDisturbance.DUP_ACTIVITY);
  }

  @Test
  void duplicateSqlIsNullSafe() {
    assertThat(Dist316Dao.duplicateSql(true, true, true)).contains("silv_technique_code IS NULL")
        .contains("treatment_amount IS NULL").contains("atu_completion_date IS NULL")
        .contains("silv_method_code IS NULL");
    assertThat(Dist316Dao.duplicateSql(false, false, false)).contains("results_ind = :ind");
  }

  @Test
  void rule6CodeNotEffectiveOrMissing() {
    when(dao.codeEffective("disturbance_code", "disturbance_code", "B")).thenReturn(false);
    assertThat(keys(ok())).containsExactly(Dist316EditDisturbance.DIST_CODE);
    assertThat(edit.validate(in(null, null, null, null, null, null, null, null, LocalDate.of(2020, 1, 1), null,
        BigDecimal.ONE, "N"), TODAY).get(0).args()).containsExactly("Disturbance Code");
  }

  @Test
  void rule7TechniqueNotInTheXref() {
    when(dao.techniqueInXref("DN", "ZZ")).thenReturn(false);
    Dist316EditDisturbance.Input i = new Dist316EditDisturbance.Input(null, null, BigDecimal.ONE, 42L, "FTML", null,
        "Y", "DN", "ZZ", null, null, null, "B", LocalDate.of(2020, 1, 1), null, null, null, "N");
    assertThat(keys(i)).containsExactly(Dist316EditDisturbance.DIST_TECHNIQUE);
  }

  @Test
  void rule8OtherCodeWithASystemIsTheCombinationError() {
    assertThat(keys(in(null, null, null, null, "B", "CC", null, "F", LocalDate.of(2020, 1, 1), null,
        BigDecimal.ONE, "N"))).containsExactly(Dist316EditDisturbance.SYSTEM_VARIANT_PHASE);
  }

  @Test
  void rule8bLoggedWithoutSystem() {
    assertThat(keys(in(null, null, null, null, "L", null, null, null, LocalDate.of(2020, 1, 1), null,
        BigDecimal.ONE, "N"))).containsExactly(Dist316EditDisturbance.SYSTEM_REQUIRED);
  }

  @Test
  void rule8aceCodesNotEffectiveAndRule8eNoXref() {
    when(dao.codeEffective("silv_system_code", "silv_system_code", "CC")).thenReturn(false);
    when(dao.codeEffective("silv_system_variant_code", "silv_system_variant_code", "R")).thenReturn(false);
    when(dao.codeEffective("silv_cut_phase_code", "silv_cut_phase_code", "F")).thenReturn(false);
    when(dao.silvSystemXrefExists("CC", "R", "F")).thenReturn(false);
    assertThat(keys(in(null, null, null, null, "L", "CC", "R", "F", LocalDate.of(2020, 1, 1), null,
        BigDecimal.ONE, "N"))).containsExactly(Dist316EditDisturbance.SYSTEM_CODE,
        Dist316EditDisturbance.VARIANT_CODE, Dist316EditDisturbance.PHASE_CODE,
        Dist316EditDisturbance.SYSTEM_VARIANT_PHASE);
  }

  @Test
  void rule8eNullCodeTakesTheElseBranch() {
    when(dao.silvSystemXrefExists("CC", null, null)).thenReturn(false);
    List<String> k = keys(in(null, null, null, null, null, "CC", null, null, LocalDate.of(2020, 1, 1), null,
        BigDecimal.ONE, "N"));
    assertThat(k).containsExactly("sil.error.usr.required", Dist316EditDisturbance.SYSTEM_VARIANT_PHASE);
  }

  @Test
  void rules9To13Dates() {
    assertThat(keys(in(null, null, null, null, "B", null, null, null, null, null, BigDecimal.ONE, "Y")))
        .containsExactly("sil.error.usr.required", Dist316EditDisturbance.END_DATE_MANDATORY);
    assertThat(keys(in(null, null, null, null, "B", null, null, null, LocalDate.of(1900, 1, 1),
        LocalDate.of(2050, 1, 1), BigDecimal.ONE, "N"))).containsExactly(Dist316EditDisturbance.YEAR_RANGE,
        Dist316EditDisturbance.YEAR_RANGE, Dist316EditDisturbance.COMPLETE_DATE);
    assertThat(keys(in(null, null, null, null, "B", null, null, null, LocalDate.of(2020, 2, 1),
        LocalDate.of(2020, 1, 1), BigDecimal.ONE, "N"))).containsExactly(Dist316EditDisturbance.LESS_EQUAL);
  }

  @Test
  void rule14AreaNotPositiveSkipsTheTolerance() {
    assertThat(keys(in(null, null, null, null, "B", null, null, null, LocalDate.of(2020, 1, 1), null,
        BigDecimal.ZERO, "N"))).containsExactly(Dist316EditDisturbance.GROSS_AREA);
    verify(tolerance, never()).isTreatedAreaInTolerance(any(), any(), any(), any(), any(), any());
  }

  @Test
  void rule14bToleranceUsesTheOpeningCategoryAndTheSystemAsMethod() {
    when(cboa.openingGrossArea(42L)).thenReturn(new BigDecimal("10"));
    when(tolerance.isTreatedAreaInTolerance("DN", null, "CC", new BigDecimal("20"), new BigDecimal("10"), "FTML"))
        .thenReturn(false);
    assertThat(keys(in(null, null, null, null, "L", "CC", null, "F", LocalDate.of(2020, 1, 1), null,
        new BigDecimal("20"), "N"))).containsExactly(Dist316EditDisturbance.AREA_TOLERANCE);
  }
}
