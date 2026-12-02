package ca.bc.gov.nrs.results.api.opening.amalgamation;

import static ca.bc.gov.nrs.results.api.opening.amalgamation.AmgJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** RESULTS_OPENING_AMALGAMATION MERGE_TENURE / _ACTIVITIES / _LAND_STATUS / _AUDIT_AND_AMENDMENTS, descriptions. */
class AmalgamationMergeStepsTest {

  private static final long NEW = 900L;
  private static final UserContext USER = new UserContext("IDIR\\APPR", "RESULTS_APPROVAL", true, 1817L, "D", "", "");

  private AmgJdbc db;
  private AuditService audit;
  private AtuReader atus;
  private AtuStore atuStore;
  private CboaMaintenance cboa;
  private AmalgamationMergeSteps steps;

  @BeforeEach
  void setUp() {
    db = new AmgJdbc();
    audit = mock(AuditService.class);
    atus = mock(AtuReader.class);
    atuStore = mock(AtuStore.class);
    cboa = mock(CboaMaintenance.class);
    steps = new AmalgamationMergeSteps(db.jdbc, audit, atus, atuStore, cboa);
  }

  private static java.util.Map<String, Object> descRow(long id, String subQuad) {
    return row("OPENING_ID", BigDecimal.valueOf(id), "MAPSHEET_GRID", "82", "MAPSHEET_LETTER", "F",
        "MAPSHEET_SQUARE", "011", "MAPSHEET_QUAD", "1", "MAPSHEET_SUB_QUAD", subQuad, "OPENING_NUMBER", "12",
        "ORG_UNIT_CODE", "DKA", "CLIENT_NUMBER", "00012345", "CLIENT_LOCN_CODE", "00",
        "FOREST_FILE_ID", "A1", "CUTTING_PERMIT_ID", "CP", "TIMBER_MARK", "TM", "CUT_BLOCK_ID", "B1");
  }

  @Test
  void descriptionIsLegacyTextWithTheDotOnlyForASubQuad() {
    assertThat(AmalgamationMergeSteps.describe(descRow(1, "2"))).isEqualTo("Opening ID = 1 Opening No. = 82F 011 1.2"
        + " 12, Admin District = DKA, Licensee = 00012345 00, Licence = A1, Cutting Permit = CP, Timber Mark = TM,"
        + " Cut Block = B1");
    assertThat(AmalgamationMergeSteps.describe(descRow(1, null))).contains("Opening No. = 82F 011 1 12,");
  }

  @Test
  void auditDescriptionListsEveryChildAndIsCutAt2000() {
    db.rows.put(AmalgamationMergeSteps.AUDIT_DESCRIPTION, List.of(descRow(1, null), descRow(2, null)));
    String d = steps.auditDescription(NEW);
    assertThat(d).startsWith("Amalgamation approved: ***Opening amalgamated : Opening ID = 1 ")
        .contains(".   ***Opening amalgamated : Opening ID = 2 ").endsWith("Cut Block = B1.   ");
    db.rows.put(AmalgamationMergeSteps.AUDIT_DESCRIPTION, java.util.Collections.nCopies(30, descRow(1, null)));
    assertThat(steps.auditDescription(NEW)).hasSize(2000);
  }

  @Test
  void childWithoutPrimeTenureIsTheUnexpectedError() {
    assertThatThrownBy(() -> steps.amalgAuditDescription(5))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).key())
            .isEqualTo(AmalgamationErrors.UNEXPECTED));
  }

  @Test
  void mergeTenureAuditsEachChildDeletionThenMovesItsTenuresAndReconciles() {
    db.scalars.put(AmalgamationMergeSteps.PRIMARY_CBOA, List.of(77L));
    db.objects.put(AmalgamationMergeSteps.GROSS_ONLINE, new BigDecimal("12.5"));
    db.rows.put(AmalgamationMergeSteps.CHILDREN_PRIMARY_FIRST, List.of(
        row("OPENING_ID", 1L, "REVISION_COUNT", 3L), row("OPENING_ID", 2L, "REVISION_COUNT", 4L)));
    db.rows.put(AmalgamationMergeSteps.AMALG_DESCRIPTION, List.of(descRow(1, null)));

    steps.mergeTenure(NEW, 1L, USER, false);

    assertThat(db.dml()).containsExactly(AmalgamationMergeSteps.DELETE_NEW_CBOA, AmalgamationMergeSteps.MOVE_CBOA,
        AmalgamationMergeSteps.MOVE_CBOA);
    assertThat(db.callsOf(AmalgamationMergeSteps.MOVE_CBOA)).extracting(c -> c.params().get("child"))
        .containsExactly(1L, 2L);
    assertThat(db.callsOf(AmalgamationMergeSteps.MOVE_CBOA).get(0).params()).containsEntry("primaryCboa", 77L)
        .containsEntry("newId", NEW);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    InOrder o = inOrder(audit, cboa);
    o.verify(audit).startEvent(ev.capture());
    o.verify(audit).stop();
    o.verify(audit).startEvent(any());
    o.verify(audit).stop();
    o.verify(cboa).reconcile(NEW, new BigDecimal("12.5"), USER);
    assertThat(ev.getValue().actionCode()).isEqualTo("DEL");
    assertThat(ev.getValue().openingStatus()).isEqualTo("AMG");
    assertThat(ev.getValue().description()).startsWith("Opening is deleted : Opening ID = 1 Opening No. = 82F");
  }

  @Test
  void mergeTenureFallsBackToTheLargestDisturbanceAndUsesTheSubmittedAreaForEsf() {
    db.scalars.put(AmalgamationMergeSteps.LARGEST_CBOA, List.of(55L, 56L));
    db.objects.put(AmalgamationMergeSteps.GROSS_ESF, new BigDecimal("3"));
    steps.mergeTenure(NEW, null, USER, true);
    assertThat(db.callsOf(AmalgamationMergeSteps.GROSS_ONLINE)).isEmpty();
    verify(cboa).reconcile(NEW, new BigDecimal("3"), USER);
    assertThat(db.callsOf(AmalgamationMergeSteps.DELETE_NEW_CBOA)).hasSize(1);
  }

  @Test
  void mergeActivitiesMovesEachActivityThroughTheAtuPortAndGivesUnlinkedDisturbancesTheChildPrimeTenure() {
    db.rows.put(AmalgamationMergeSteps.CHILD_ATUS, List.of(
        row("ACTIVITY_TREATMENT_UNIT_ID", 10L, "OPENING_ID", 1L, "SILV_BASE_CODE", "DN",
            "CUT_BLOCK_OPEN_ADMIN_ID", null, "REVISION_COUNT", 5L),
        row("ACTIVITY_TREATMENT_UNIT_ID", 11L, "OPENING_ID", 2L, "SILV_BASE_CODE", "PL",
            "CUT_BLOCK_OPEN_ADMIN_ID", null, "REVISION_COUNT", 6L)));
    db.scalars.put(AmalgamationMergeSteps.CHILD_PRIME_CBOA, List.of(44L));
    when(atus.find(any(Long.class))).thenReturn(Optional.empty());

    steps.mergeActivities(NEW, 1L, USER);

    ArgumentCaptor<AtuDraft> d = ArgumentCaptor.forClass(AtuDraft.class);
    verify(atuStore, org.mockito.Mockito.times(2)).change(d.capture(), eq(USER));
    AtuDraft dn = d.getAllValues().get(0);
    assertThat(dn.activityTreatmentUnitId()).isEqualTo(10L);
    assertThat(dn.revisionCount()).isEqualTo(5L);
    assertThat(dn.value(AtuColumn.OPENING_ID)).isEqualTo(NEW);
    assertThat(dn.value(AtuColumn.CUT_BLOCK_OPEN_ADMIN_ID)).isEqualTo(44L);
    assertThat(dn.activityTuSeqNo()).as("legacy renumbering never reached the row").isNull();
    AtuDraft pl = d.getAllValues().get(1);
    assertThat(pl.isSet(AtuColumn.CUT_BLOCK_OPEN_ADMIN_ID)).isFalse();
    assertThat(db.callsOf(AmalgamationMergeSteps.CHILD_ATUS).get(0).params()).containsEntry("primary", 1L);
    verify(audit).stop();
  }

  @Test
  void mergeLandStatusSumsThenDeletesTheChildMapImagesAndLandStatus() {
    db.scalars.put(AmalgamationMergeSteps.FCMI_KEYS, List.of("ABC"));
    List<String> keys = steps.mergeLandStatus(NEW, USER);
    assertThat(keys).containsExactly("ABC");
    assertThat(db.dml()).containsExactly(AmalgamationMergeSteps.INSERT_LAND_STATUS,
        AmalgamationMergeSteps.DELETE_FCMI, AmalgamationMergeSteps.DELETE_CHILD_LAND_STATUS);
    assertThat(AmalgamationMergeSteps.INSERT_LAND_STATUS)
        .contains("NVL(:maxDate, SYSDATE)", "SUM(fg_norm_area) fg_norm_area", "ROWS UNBOUNDED PRECEDING");
    assertThat(db.callsOf(AmalgamationMergeSteps.INSERT_LAND_STATUS).get(0).params())
        .containsEntry("user", "IDIR\\APPR");
  }

  @Test
  void amendmentsAreRenumberedOneUpThenTwentyThirtyPerLaterChild() {
    db.rows.put(AmalgamationMergeSteps.AMENDMENTS, List.of(
        row("OPENING_ID", 1L, "OPENING_AMENDMENT_NUMBER", 1L, "RANK_AMENDS", 1L),
        row("OPENING_ID", 1L, "OPENING_AMENDMENT_NUMBER", 4L, "RANK_AMENDS", 2L),
        row("OPENING_ID", 2L, "OPENING_AMENDMENT_NUMBER", 2L, "RANK_AMENDS", 1L),
        row("OPENING_ID", 2L, "OPENING_AMENDMENT_NUMBER", 3L, "RANK_AMENDS", 2L),
        row("OPENING_ID", 3L, "OPENING_AMENDMENT_NUMBER", 7L, "RANK_AMENDS", 1L)));
    steps.mergeAuditAndAmendments(NEW, 1L);
    assertThat(db.callsOf(AmalgamationMergeSteps.COPY_AMENDMENT)).extracting(c -> c.params().get("newNo"))
        .containsExactly(1L, 2L, 20L, 21L, 30L);
    assertThat(db.dml().subList(0, 7)).containsExactly(AmalgamationMergeSteps.COPY_AMENDMENT,
        AmalgamationMergeSteps.MOVE_RELIEF, AmalgamationMergeSteps.MOVE_SSU_ARCHIVE,
        AmalgamationMergeSteps.MOVE_SE_ARCHIVE, AmalgamationMergeSteps.MOVE_SL_ARCHIVE,
        AmalgamationMergeSteps.MOVE_SEH, AmalgamationMergeSteps.DELETE_OLD_AMENDMENT);
  }

  @Test
  void aVanishedAmendmentIsRecordModified2() {
    db.rows.put(AmalgamationMergeSteps.AMENDMENTS, List.of(
        row("OPENING_ID", 1L, "OPENING_AMENDMENT_NUMBER", 1L, "RANK_AMENDS", 1L)));
    db.updates.put(AmalgamationMergeSteps.DELETE_OLD_AMENDMENT, 0);
    assertThatThrownBy(() -> steps.mergeAuditAndAmendments(NEW, 1L))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations())
            .extracting(RuleViolation::key).containsExactly("results.web.usr.database.record.modified2"));
  }
}
