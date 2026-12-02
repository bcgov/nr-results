package ca.bc.gov.nrs.results.api.opening.activity;

import static ca.bc.gov.nrs.results.api.opening.activity.AtuTestJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.IncorrectResultSizeDataAccessException;

/** RESULTS_ATU.validate / validate_remove (V9.00850 1676-1953): each rule, in legacy order, accumulating. */
class AtuValidatorTest {

  private AtuTestJdbc db;
  private CboaMaintenance cboa;
  private AtuValidator v;

  @BeforeEach
  void setUp() {
    db = new AtuTestJdbc();
    cboa = mock(CboaMaintenance.class);
    AtuDao dao = new AtuDao(db.jdbc);
    v = new AtuValidator(dao, new AtuTolerance(dao), new AtuProjects(db.jdbc, mock(AuditService.class)), cboa);
    // A valid planned PL activity by default.
    db.scalar(AtuDao.actXrefSql(false, false), 5L);
    db.scalar(AtuDao.actXrefSql(false, true), 6L);
    db.scalar(AtuDao.BASE_OBJ_COUNT, 1L);
    db.scalar(AtuDao.BASE_FUND, "X");
  }

  private static AtuDraft valid() {
    return AtuDraft.create()
        .set(AtuColumn.ORG_UNIT_NO, 1817L)
        .set(AtuColumn.OPENING_ID, 42L)
        .set(AtuColumn.SILV_BASE_CODE, "PL")
        .set(AtuColumn.RESULTS_IND, "N")
        .pa(AtuPa.TECHNIQUE_CODE, "PL")
        .pa(AtuPa.METHOD_CODE, "CTAIN")
        .pa(AtuPa.OBJECTIVE_CODE_1, "TI")
        .pa(AtuPa.FUND_SRCE_CODE, "IA")
        .pa(AtuPa.TREATMENT_AMOUNT, new BigDecimal("10"))
        .pa(AtuPa.COMPLETION_DATE, LocalDate.of(2026, 5, 1));
  }

  private static List<String> keys(List<RuleViolation> l) {
    return l.stream().map(RuleViolation::key).toList();
  }

  @Test
  void validActivityHasNoErrorsAndIsReconciledToThePlannedColumns() {
    AtuDraft d = valid();
    assertThat(v.validate(d)).isEmpty();
    assertThat(d.value(AtuColumn.PLAN_SILV_TECHNIQUE_CODE)).isEqualTo("PL");
    assertThat(d.value(AtuColumn.PLANNED_DATE)).isEqualTo(LocalDate.of(2026, 5, 1));
    assertThat(d.value(AtuColumn.SILV_TECHNIQUE_CODE)).isNull();
    assertThat(d.isSet(AtuColumn.SILV_TECHNIQUE_CODE)).isFalse();
  }

  @Test
  void rule1MandatoriesOrgUnitOpeningBase() {
    AtuDraft d = AtuDraft.create();
    List<RuleViolation> l = v.validate(d);
    assertThat(l.subList(0, 3)).extracting(RuleViolation::key, RuleViolation::args).containsExactly(
        org.assertj.core.groups.Tuple.tuple("sil.error.usr.required", List.of("Org Unit")),
        org.assertj.core.groups.Tuple.tuple("sil.error.usr.required", List.of("Opening ID")),
        org.assertj.core.groups.Tuple.tuple("sil.error.usr.required", List.of("Activity Base")));
    // A NULL base matches no xref row either.
    assertThat(keys(l)).containsExactly("sil.error.usr.required", "sil.error.usr.required",
        "sil.error.usr.required", AtuValidator.BASE_TECH_MTHD);
  }

  @Test
  void rule2BaseTechniqueMethodMustBeAnXrefRowWithNullMatchingNull() {
    AtuDraft d = valid().pa(AtuPa.METHOD_CODE, null);
    assertThat(v.validate(d)).isEmpty();
    assertThat(db.all()).contains(AtuDao.actXrefSql(false, true));

    db.scalar(AtuDao.actXrefSql(false, false));
    assertThat(keys(v.validate(valid()))).containsExactly(AtuValidator.BASE_TECH_MTHD);
  }

  @Test
  void rule2TwoXrefRowsAreASystemErrorAsTooManyRows() {
    db.scalarList(AtuDao.actXrefSql(false, false), List.of(5L, 6L));
    assertThatThrownBy(() -> v.validate(valid())).isInstanceOf(IncorrectResultSizeDataAccessException.class);
  }

  @Test
  void rule3EachInvalidObjectiveAddsOneError() {
    db.scalar(AtuDao.BASE_OBJ_COUNT, 0L);
    AtuDraft d = valid().pa(AtuPa.OBJECTIVE_CODE_3, "XX");
    assertThat(keys(v.validate(d))).containsExactly(AtuValidator.BASE_OBJ, AtuValidator.BASE_OBJ);
  }

  @Test
  void rule4FundingSourceMustSuitTheBase() {
    db.scalar(AtuDao.BASE_FUND);
    assertThat(keys(v.validate(valid()))).containsExactly(AtuValidator.BASE_FUND);
    assertThat(v.validate(valid().pa(AtuPa.FUND_SRCE_CODE, null))).isEmpty();
  }

  @Test
  void rule5AreaToleranceWithTheAlwaysNullCategory() {
    when(cboa.openingGrossArea(42L)).thenReturn(new BigDecimal("10"));
    db.scalar(AtuDao.UOM, "HA");
    // PL is in the NULL-category exempt list (R2): never out of tolerance.
    assertThat(v.validate(valid().pa(AtuPa.TREATMENT_AMOUNT, new BigDecimal("13")))).isEmpty();
    // A base outside the list (e.g. MA) with HA units is checked: 12.5 passes, 12.6 fails.
    AtuDraft ok = valid().set(AtuColumn.SILV_BASE_CODE, "MA").pa(AtuPa.TREATMENT_AMOUNT, new BigDecimal("12.5"));
    assertThat(v.validate(ok)).isEmpty();
    AtuDraft bad = valid().set(AtuColumn.SILV_BASE_CODE, "MA").pa(AtuPa.TREATMENT_AMOUNT, new BigDecimal("12.6"));
    assertThat(keys(v.validate(bad))).containsExactly(AtuValidator.AREA_TOLERANCE);
  }

  @Test
  void rule5AreaToleranceSkippedWhenTheUnitIsNotHectares() {
    AtuDraft d = valid().set(AtuColumn.SILV_BASE_CODE, "MA").set(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE, "TR")
        .pa(AtuPa.TREATMENT_AMOUNT, new BigDecimal("999"));
    assertThat(v.validate(d)).isEmpty();
    verify(cboa, never()).openingGrossArea(anyLong());
  }

  @Test
  void rule6PruningRangeHasNoSemicolonSoTheNextErrorIsGluedIntoItsLastArgument() {
    db.scalar(AtuProjects.KEY);
    AtuDraft d = valid().set(AtuColumn.SILV_BASE_CODE, "PR").set(AtuColumn.PRUNING_MIN_CROWN_PCT, new BigDecimal("101"))
        .projectId("PR2006DCR0005");
    List<RuleViolation> l = v.validate(d);
    assertThat(l).hasSize(1);
    assertThat(l.get(0).key()).isEqualTo("sil.error.usr.field.range");
    assertThat(l.get(0).args()).containsExactly("Minimum % Live Crown", "0",
        "100results.web.usr.database.no.records.found:Silviculture Project");
  }

  @Test
  void rule6PruningRangeAloneAndNullPasses() {
    AtuDraft d = valid().set(AtuColumn.SILV_BASE_CODE, "PR").set(AtuColumn.PRUNING_MIN_CROWN_PCT, new BigDecimal("-1"));
    assertThat(v.validate(d)).extracting(RuleViolation::args)
        .containsExactly(List.of("Minimum % Live Crown", "0", "100"));
    assertThat(v.validate(valid().set(AtuColumn.SILV_BASE_CODE, "PR"))).isEmpty();
    // Not PR: not checked.
    assertThat(v.validate(valid().set(AtuColumn.PRUNING_MIN_CROWN_PCT, new BigDecimal("500")))).isEmpty();
  }

  @Test
  void rule7ProjectMustExistAndNotBeCancelled() {
    db.scalar(AtuProjects.KEY, 77L);
    db.scalar(AtuProjects.STATUS, "CAN");
    assertThat(keys(v.validate(valid().projectId("PL2006DCR0005")))).containsExactly(AtuValidator.PROJECT_CANCELLED);
    db.scalar(AtuProjects.STATUS, "PLN");
    assertThat(v.validate(valid().projectId("PL2006DCR0005"))).isEmpty();
    // A non-numeric fiscal year: get_key's exception handler returns NULL.
    assertThat(v.validate(valid().projectId("PLxxxxDCR0005"))).extracting(RuleViolation::key, RuleViolation::args)
        .containsExactly(org.assertj.core.groups.Tuple.tuple(AtuValidator.NOT_FOUND, List.of("Silviculture Project")));
  }

  @Test
  void rule8ResultCannotGoBackToPlannedWhileACompletionDateIsPresent() {
    db.rows(AtuDao.ROW, List.of(row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "RESULTS_IND", "Y",
        "ATU_COMPLETION_DATE", java.sql.Timestamp.valueOf("2025-01-01 00:00:00"))));
    AtuRecord loaded = AtuRecord.fromRow(row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "ORG_UNIT_NO", 1817L, "OPENING_ID", 42L,
        "SILV_BASE_CODE", "PL", "SILV_TECHNIQUE_CODE", "PL", "SILV_METHOD_CODE", "CTAIN", "RESULTS_IND", "Y",
        "ATU_COMPLETION_DATE", java.sql.Timestamp.valueOf("2025-01-01 00:00:00"), "REVISION_COUNT", 3L));
    // Loaded completion date kept, RESULTS_IND set to N: error.
    AtuDraft d = AtuDraft.of(loaded).set(AtuColumn.RESULTS_IND, "N");
    assertThat(keys(v.validate(d))).containsExactly(AtuValidator.REQUIRED);
    assertThat(v.validate(AtuDraft.of(loaded).set(AtuColumn.RESULTS_IND, "N"))).extracting(RuleViolation::args)
        .containsExactly(List.of("Completion Date"));
    // 317 style (init without get): no current completion date, so the rule cannot fire.
    AtuDraft d317 = valid().activityTreatmentUnitId(9L).set(AtuColumn.RESULTS_IND, "N");
    assertThat(v.validate(d317)).isEmpty();
    assertThat(d317.previous().resultsInd()).isEqualTo("Y");
  }

  @Test
  void allErrorsAccumulateInLegacyOrder() {
    db.scalar(AtuDao.actXrefSql(false, false));
    db.scalar(AtuDao.BASE_OBJ_COUNT, 0L);
    db.scalar(AtuDao.BASE_FUND);
    db.scalar(AtuDao.UOM, "HA");
    db.scalar(AtuProjects.KEY, 77L);
    db.scalar(AtuProjects.STATUS, "CAN");
    when(cboa.openingGrossArea(42L)).thenReturn(BigDecimal.ONE);
    AtuDraft d = valid().set(AtuColumn.ORG_UNIT_NO, null).set(AtuColumn.SILV_BASE_CODE, "MA").projectId("MA2006DCR0005");
    assertThat(keys(v.validate(d))).containsExactly(AtuValidator.REQUIRED, AtuValidator.BASE_TECH_MTHD,
        AtuValidator.BASE_OBJ, AtuValidator.BASE_FUND, AtuValidator.PROJECT_CANCELLED);
    // MA's UOM lookup found no xref row, so no tolerance error: base/tech/method invalid.
  }

  // ── validate_remove ───────────────────────────────────────────────────

  private static AtuDraft loaded(String base) {
    return AtuDraft.of(AtuRecord.fromRow(row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "OPENING_ID", 42L,
        "SILV_BASE_CODE", base, "RESULTS_IND", "Y", "REVISION_COUNT", 2L)));
  }

  @Test
  void removeChildChecksAccumulate() {
    db.scalar(AtuDao.COUNT_PLANTING, 2L);
    db.scalar(AtuDao.COUNT_RELIEF, 1L);
    List<RuleViolation> l = v.validateRemove(loaded("PL"));
    assertThat(l).extracting(RuleViolation::key, RuleViolation::args).containsExactly(
        org.assertj.core.groups.Tuple.tuple(AtuValidator.CHILDREN_EXIST, List.of("Activity", "Plant Stock")),
        org.assertj.core.groups.Tuple.tuple(AtuValidator.CHILDREN_EXIST, List.of("Activity", "Application For Relief")));
    assertThat(db.all()).doesNotContain(AtuDao.COUNT_FOREST_COVER);
  }

  @Test
  void removeOfTheOnlyActivityAsADisturbanceWithForestCoverIsRefused() {
    db.scalar(AtuDao.COUNT_FOREST_COVER, 3L);
    db.scalar(AtuDao.COUNT_ATUS, 1L);
    assertThat(keys(v.validateRemove(loaded("DN")))).containsExactly(AtuValidator.INVALID_DELETE);
    db.scalar(AtuDao.COUNT_ATUS, 2L);
    assertThat(v.validateRemove(loaded("DN"))).isEmpty();
    db.scalar(AtuDao.COUNT_FOREST_COVER, 0L);
    db.scalar(AtuDao.COUNT_ATUS, 1L);
    assertThat(v.validateRemove(loaded("DN"))).isEmpty();
  }

  @Test
  void removeOfANonDisturbanceIgnoresForestCover() {
    db.scalar(AtuDao.COUNT_FOREST_COVER, 3L);
    db.scalar(AtuDao.COUNT_ATUS, 1L);
    assertThat(v.validateRemove(loaded("SU"))).isEmpty();
  }
}
