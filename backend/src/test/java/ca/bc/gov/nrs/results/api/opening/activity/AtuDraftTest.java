package ca.bc.gov.nrs.results.api.opening.activity;

import static ca.bc.gov.nrs.results.api.opening.activity.AtuTestJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The RESULTS_ATU package state: setters, gb flags, planned/actual routing (V9.00850 1418-1654). */
class AtuDraftTest {

  private static AtuRecord actualRow() {
    return AtuRecord.fromRow(row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "SILV_BASE_CODE", "SP", "RESULTS_IND", "Y",
        "SILV_TECHNIQUE_CODE", "ME", "PLAN_SILV_TECHNIQUE_CODE", "BU", "TREATMENT_AMOUNT", new BigDecimal("4.5"),
        "PLANNED_TREATMENT_AMOUNT", new BigDecimal("3"), "ATU_COMPLETION_DATE", Timestamp.valueOf("2024-03-01 10:00:00"),
        "PLANNED_DATE", Timestamp.valueOf("2023-01-01 00:00:00"), "REVISION_COUNT", 7L, "ACTIVITY_TU_SEQ_NO", 2L));
  }

  @Test
  void loadedDraftTakesPaValuesFromTheActualColumnsAndMarksNothingSet() {
    AtuDraft d = AtuDraft.of(actualRow());
    assertThat(d.pa(AtuPa.TECHNIQUE_CODE)).isEqualTo("ME");
    assertThat(d.pa(AtuPa.TREATMENT_AMOUNT)).isEqualTo(new BigDecimal("4.5"));
    assertThat(d.pa(AtuPa.COMPLETION_DATE)).isEqualTo(LocalDate.of(2024, 3, 1));
    assertThat(d.setColumns()).isEmpty();
    assertThat(d.revisionCount()).isEqualTo(7L);
    assertThat(d.activityTuSeqNo()).isEqualTo(2L);
    assertThat(d.isActual()).isTrue();
  }

  @Test
  void plannedRecordReadsThePlannedColumns() {
    AtuRecord r = AtuRecord.fromRow(row("RESULTS_IND", "N", "SILV_TECHNIQUE_CODE", "ME", "PLAN_SILV_TECHNIQUE_CODE", "BU"));
    assertThat(r.pa(AtuPa.TECHNIQUE_CODE)).isEqualTo("BU");
    assertThat(AtuDraft.of(r).pa(AtuPa.TECHNIQUE_CODE)).isEqualTo("BU");
  }

  @Test
  void actualIsResultsIndYOrACurrentCompletionDate() {
    assertThat(AtuDraft.create().set(AtuColumn.RESULTS_IND, "Y").isActual()).isTrue();
    assertThat(AtuDraft.create().set(AtuColumn.RESULTS_IND, "N").isActual()).isFalse();
    // The pa completion date does not count until reconcile routes it.
    assertThat(AtuDraft.create().pa(AtuPa.COMPLETION_DATE, LocalDate.now()).isActual()).isFalse();
  }

  @Test
  void reconcileRoutesOnlySetPaValuesToOnePairAndMarksThemSet() {
    AtuDraft d = AtuDraft.create().set(AtuColumn.RESULTS_IND, "Y").pa(AtuPa.TREATMENT_AMOUNT, 5)
        .pa(AtuPa.COMPLETION_DATE, LocalDate.of(2026, 1, 2));
    d.reconcilePlannedVsActual();
    assertThat(d.value(AtuColumn.TREATMENT_AMOUNT)).isEqualTo(new BigDecimal("5"));
    assertThat(d.value(AtuColumn.ATU_COMPLETION_DATE)).isEqualTo(LocalDate.of(2026, 1, 2));
    assertThat(d.setColumns()).containsExactly(AtuColumn.TREATMENT_AMOUNT, AtuColumn.ATU_COMPLETION_DATE,
        AtuColumn.RESULTS_IND);
    assertThat(d.isSet(AtuColumn.PLANNED_TREATMENT_AMOUNT)).isFalse();
  }

  @Test
  void clearingTheCompletionDateOfAnActualRoutesDifferentlyOnTheSecondReconcileAsLegacyDid() {
    // Loaded actual (RESULTS_IND N but completion date present), completion cleared through pa.
    AtuRecord r = AtuRecord.fromRow(row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "RESULTS_IND", "N",
        "ATU_COMPLETION_DATE", Timestamp.valueOf("2024-03-01 00:00:00"), "REVISION_COUNT", 1L));
    AtuDraft d = AtuDraft.of(r).pa(AtuPa.COMPLETION_DATE, null).pa(AtuPa.TECHNIQUE_CODE, "XX");
    d.reconcilePlannedVsActual(); // validate: actual -> clears ATU_COMPLETION_DATE
    assertThat(d.isSet(AtuColumn.ATU_COMPLETION_DATE)).isTrue();
    assertThat(d.value(AtuColumn.SILV_TECHNIQUE_CODE)).isEqualTo("XX");
    d.reconcilePlannedVsActual(); // change: now planned -> planned columns too
    assertThat(d.value(AtuColumn.PLAN_SILV_TECHNIQUE_CODE)).isEqualTo("XX");
    assertThat(d.isSet(AtuColumn.PLANNED_DATE)).isTrue();
  }

  @Test
  void routedColumnsHaveNoPublicSetterAndValuesAreTyped() {
    assertThatThrownBy(() -> AtuDraft.create().set(AtuColumn.TREATMENT_AMOUNT, BigDecimal.ONE))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("AtuPa.TREATMENT_AMOUNT");
    assertThatThrownBy(() -> AtuDraft.create().set(AtuColumn.OPENING_ID, "x"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(AtuDraft.create().set(AtuColumn.OPENING_ID, 42).value(AtuColumn.OPENING_ID)).isEqualTo(42L);
  }

  @Test
  void emptyStringsAreNullAsInOracle() {
    AtuDraft d = AtuDraft.create().set(AtuColumn.ACTIVITY_LICENSEE_ID, "").projectId("");
    assertThat(d.value(AtuColumn.ACTIVITY_LICENSEE_ID)).isNull();
    assertThat(d.isSet(AtuColumn.ACTIVITY_LICENSEE_ID)).isTrue();
    assertThat(d.projectId()).isNull();
  }

  @Test
  void baseHelpers() {
    assertThat(AtuDraft.create().set(AtuColumn.SILV_BASE_CODE, "DS").isPlanting()).isTrue();
    assertThat(AtuDraft.create().set(AtuColumn.SILV_BASE_CODE, "PR").isPruning()).isTrue();
    assertThat(AtuDraft.create().set(AtuColumn.SILV_BASE_CODE, "DN").isDenudation()).isTrue();
  }
}
