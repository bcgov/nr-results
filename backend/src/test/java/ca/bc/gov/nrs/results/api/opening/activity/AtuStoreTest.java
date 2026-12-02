package ca.bc.gov.nrs.results.api.opening.activity;

import static ca.bc.gov.nrs.results.api.opening.activity.AtuTestJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** RESULTS_ATU.add / change / remove (V9.00850 2447-2803): SQL, defaults, locking, audit, post-save effects. */
class AtuStoreTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final String UPDATE_ATU = "UPDATE the.activity_treatment_unit SET ";
  private static final String DELETE_ATU = "DELETE FROM the.activity_treatment_unit WHERE";

  private AtuTestJdbc db;
  private AuditService audit;
  private MilestoneRecalc milestones;
  private CboaMaintenance cboa;
  private AtuStore store;

  @BeforeEach
  void setUp() {
    db = new AtuTestJdbc();
    audit = mock(AuditService.class);
    milestones = mock(MilestoneRecalc.class);
    cboa = mock(CboaMaintenance.class);
    AtuDao dao = new AtuDao(db.jdbc);
    AtuProjects projects = new AtuProjects(db.jdbc, audit);
    store = new AtuStore(db.jdbc, dao, projects, new AtuPostSave(dao, projects, audit), milestones, cboa, audit,
        new GeoAudit(db.jdbc, audit));
  }

  private static AtuDraft planned() {
    return AtuDraft.create()
        .set(AtuColumn.ORG_UNIT_NO, 1817L)
        .set(AtuColumn.OPENING_ID, 42L)
        .set(AtuColumn.SILV_BASE_CODE, "PL")
        .set(AtuColumn.RESULTS_IND, "N")
        .pa(AtuPa.TECHNIQUE_CODE, "PL")
        .pa(AtuPa.METHOD_CODE, "CTAIN")
        .pa(AtuPa.TREATMENT_AMOUNT, new BigDecimal("10"))
        .pa(AtuPa.COMPLETION_DATE, LocalDate.of(2026, 5, 1))
        .revisionCount(1L);
  }

  private static Map<String, Object> atuRow(String resultsInd, long rc) {
    return row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "OPENING_ID", 42L, "ORG_UNIT_NO", 1817L, "SILV_BASE_CODE", "PL",
        "RESULTS_IND", resultsInd, "REVISION_COUNT", rc, "PROJECT_UNIT_ID", null);
  }

  // ── add ───────────────────────────────────────────────────────────────

  @Test
  void addDefaultsUnitCostSequenceThenInsertsEveryColumnAuditsAndRecalculatesMilestones() {
    db.scalar(AtuDao.actXrefSql(false, false), 5L);
    db.scalar(AtuDao.UOM, "HA");
    db.scalar(AtuDao.UNIT_COST, new BigDecimal("12.45"));
    db.scalar(AtuDao.NEXT_SEQ_NO, 4L);
    db.scalar(AtuDao.NEXT_ID, 1001L);
    Map<String, Object> inserted = row("ACTIVITY_TREATMENT_UNIT_ID", 1001L);
    db.rows(AtuDao.ROW, List.of(inserted));

    AtuDraft d = planned();
    long id = store.add(d, USER);

    assertThat(id).isEqualTo(1001L);
    assertThat(d.activityTreatmentUnitId()).isEqualTo(1001L);
    Map<String, Object> p = db.last(AtuDao.INSERT).params();
    assertThat(p).containsEntry("id", 1001L).containsEntry("seq", 4L).containsEntry("rc", 1L)
        .containsEntry("user", "IDIR\\JSMITH")
        .containsEntry("silv_activity_measurement_code", "HA")
        .containsEntry("plan_silv_technique_code", "PL")
        .containsEntry("plan_silv_method_code", "CTAIN")
        .containsEntry("planned_date", java.sql.Date.valueOf("2026-05-01"))
        .containsEntry("planned_treatment_amount", new BigDecimal("10"))
        // ROUND(12.45 * 10, 0)
        .containsEntry("planned_treatment_cost", new BigDecimal("125"))
        .containsEntry("silv_technique_code", null)
        .containsEntry("atu_completion_date", null)
        .containsEntry("project_unit_id", null);
    assertThat(AtuDao.INSERT).contains("entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count")
        .contains(":user, SYSDATE, :user, SYSDATE, :rc");
    InOrder o = inOrder(audit, milestones);
    o.verify(audit).record("ACTIVITY_TREATMENT_UNIT", "I", null, inserted);
    o.verify(milestones).updateOpeningMilestones(42L, USER);
  }

  @Test
  void addKeepsAGivenUnitOfMeasureAndCostAndUsesAPresetKey() {
    AtuDraft d = planned().set(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE, "TR").pa(AtuPa.TREATMENT_COST, new BigDecimal(7))
        .activityTuSeqNo(2L);
    assertThat(store.add(d, USER, 555L)).isEqualTo(555L);
    assertThat(db.all()).doesNotContain(AtuDao.NEXT_ID, AtuDao.NEXT_SEQ_NO, AtuDao.UOM, AtuDao.UNIT_COST);
    assertThat(db.last(AtuDao.INSERT).params()).containsEntry("id", 555L).containsEntry("seq", 2L)
        .containsEntry("silv_activity_measurement_code", "TR").containsEntry("planned_treatment_cost", new BigDecimal(7));
  }

  @Test
  void addResolvesTheProjectKeyAssignsTheNextUnitAndUpdatesTheDerivedProjectStatusUnderAProjectEvent() {
    db.scalar(AtuProjects.KEY, 77L);
    db.scalar(AtuProjects.NEXT_UNIT, 3L);
    db.scalar(AtuProjects.DERIVED_STATUS, "PLN");
    Map<String, Object> before = row("SILVICULTURE_PROJECT_ID", 77L, "SILV_PROJECT_STATUS_CODE", "COM");
    Map<String, Object> after = row("SILVICULTURE_PROJECT_ID", 77L, "SILV_PROJECT_STATUS_CODE", "PLN");
    db.rows(AtuProjects.ROW, List.of(before), List.of(after));

    store.add(planned().projectId("PL2006DCR0005").set(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE, "HA"), USER, 9L);

    assertThat(db.last(AtuProjects.KEY).params()).containsEntry("base", "PL").containsEntry("year", new BigDecimal(2006))
        .containsEntry("org", "DCR").containsEntry("seq", "0005");
    assertThat(db.last(AtuDao.INSERT).params()).containsEntry("silviculture_project_id", 77L)
        .containsEntry("project_unit_id", 3L);
    assertThat(db.last(AtuProjects.UPDATE_STATUS).params()).containsEntry("status", "PLN").containsEntry("id", 77L);
    InOrder o = inOrder(audit, milestones);
    o.verify(audit).record(eq("ACTIVITY_TREATMENT_UNIT"), eq("I"), isNull(), any());
    o.verify(audit).stop();
    o.verify(audit).startEvent(AuditEventRequest.forProject(77L, "UPD", "Project details modified", "IDIR\\JSMITH"));
    o.verify(audit).record("SILVICULTURE_PROJECT", "U", before, after);
    o.verify(milestones).updateOpeningMilestones(42L, USER);
  }

  // ── change ────────────────────────────────────────────────────────────

  @Test
  void changeWritesOnlyTheSetColumnsAtTheLoadedRevisionAndAudits() {
    Map<String, Object> before = atuRow("N", 3);
    Map<String, Object> after = atuRow("N", 4);
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(before));
    db.rows(AtuDao.ROW, List.of(after));
    AtuDraft d = AtuDraft.create().activityTreatmentUnitId(9L).set(AtuColumn.RESULTS_IND, "N")
        .pa(AtuPa.TECHNIQUE_CODE, "MA").revisionCount(3L);

    store.change(d, USER);

    AtuTestJdbc.Call u = db.lastStartingWith(UPDATE_ATU);
    assertThat(u.sql()).isEqualTo("UPDATE the.activity_treatment_unit SET project_unit_id = :v0,"
        + " plan_silv_technique_code = :v1, results_ind = :v2, update_userid = :updateUserid,"
        + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
        + " WHERE activity_treatment_unit_id = :w3 AND revision_count = :revisionCount");
    assertThat(u.params()).containsEntry("v1", "MA").containsEntry("v2", "N").containsEntry("revisionCount", 3L)
        .containsEntry("w3", 9L).containsEntry("updateUserid", "IDIR\\JSMITH");
    assertThat(d.revisionCount()).isEqualTo(4L);
    verify(audit).record("ACTIVITY_TREATMENT_UNIT", "U", before, after);
    verify(milestones, never()).updateOpeningMilestones(anyLong(), any());
  }

  @Test
  void changeWithTheOpeningKnownRecalculatesMilestones() {
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(atuRow("N", 3)));
    store.change(AtuDraft.of(AtuRecord.fromRow(atuRow("N", 3))), USER);
    verify(milestones).updateOpeningMilestones(42L, USER);
  }

  @Test
  void changeOnAStaleRevisionIsRecordModifiedAndStopsBeforePostSave() {
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(atuRow("N", 4)));
    db.updatesStartingWith(UPDATE_ATU, 0);
    AtuDraft d = AtuDraft.of(AtuRecord.fromRow(atuRow("N", 3)));
    assertThatThrownBy(() -> store.change(d, USER)).isInstanceOf(BusinessRuleException.class)
        .hasMessage("results.web.usr.database.record.modified2");
    verify(milestones, never()).updateOpeningMilestones(anyLong(), any());
    verify(audit, never()).record(any(), any(), any(), any());
  }

  @Test
  void changeOfADeletedRowOrWithoutRevisionIsRecordModified() {
    assertThatThrownBy(() -> store.change(AtuDraft.create().activityTreatmentUnitId(9L).revisionCount(1L), USER))
        .hasMessage("results.web.usr.database.record.modified2");
    assertThatThrownBy(() -> store.change(AtuDraft.create().activityTreatmentUnitId(9L), USER))
        .hasMessage("results.web.usr.database.record.modified2");
    assertThat(db.dml()).isEmpty();
  }

  @Test
  void plannedToActualCopiesThePlantStockAndUpdatesActPlantedNoAtTheNewRevision() {
    Map<String, Object> before = atuRow("N", 3);
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(before));
    Map<String, Object> s1 = row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "RESULTS_IND", "Y", "PLANT_RSLT_SEQ_NO", 1L);
    Map<String, Object> s2 = row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "RESULTS_IND", "Y", "PLANT_RSLT_SEQ_NO", 2L);
    db.rows(AtuDao.PLANTING_ACTUAL_ROWS, List.of(s1, s2));
    db.scalar(AtuDao.ACTUAL_PLANTED, new BigDecimal(1500));
    db.rows(AtuDao.ROW, List.of(atuRow("Y", 4)));
    AtuDraft d = AtuDraft.of(AtuRecord.fromRow(before)).set(AtuColumn.RESULTS_IND, "Y")
        .pa(AtuPa.COMPLETION_DATE, LocalDate.of(2026, 6, 1));

    store.change(d, USER);

    List<String> dml = db.dml();
    assertThat(dml).hasSize(3);
    assertThat(dml.get(0)).startsWith(UPDATE_ATU).contains(" atu_completion_date = ").doesNotContain("planned_date");
    assertThat(dml.subList(1, 3)).containsExactly(AtuDao.PLANTING_COPY, AtuDao.UPDATE_ACT_PLANTED);
    assertThat(db.last(AtuDao.UPDATE_ACT_PLANTED).params()).containsEntry("planted", new BigDecimal(1500))
        .containsEntry("rc", 4L).containsEntry("id", 9L);
    verify(audit).record("PLANTING_RSLT", "I", null, s1);
    verify(audit).record("PLANTING_RSLT", "I", null, s2);
    verify(audit, times(2)).record(eq("ACTIVITY_TREATMENT_UNIT"), eq("U"), any(), any());
    // Stale by one afterwards, as legacy's g_revision_count.
    assertThat(d.revisionCount()).isEqualTo(4L);
  }

  // ── remove ────────────────────────────────────────────────────────────

  @Test
  void removeDeletesChildrenThenTheActivityThenRecalculatesMilestonesAndRollsUpDisturbances() {
    Map<String, Object> before = atuRow("N", 3);
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(before));
    Map<String, Object> stock = row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "RESULTS_IND", "N", "PLANT_RSLT_SEQ_NO", 1L);
    Map<String, Object> image = row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "OBJECT_KEY", "0A1B");
    db.rows(AtuDao.PLANTING_ROWS, List.of(stock));
    db.rows(AtuDao.MAP_IMAGE_ROWS, List.of(image));

    List<String> keys = store.remove(AtuDraft.of(AtuRecord.fromRow(before)), USER);

    assertThat(keys).containsExactly("0A1B");
    assertThat(db.dml()).containsExactly(AtuDao.DELETE_PLANTING, AtuDao.DELETE_MAP_IMAGE, AtuDao.DELETE_COMMENT_LINKS,
        AtuDao.DELETE_LINKED_COMMENTS,
        "DELETE FROM the.activity_treatment_unit WHERE activity_treatment_unit_id = :w0 AND revision_count = :revisionCount");
    assertThat(db.lastStartingWith(DELETE_ATU).params()).containsEntry("revisionCount", 3L);
    InOrder o = inOrder(audit, milestones, cboa);
    o.verify(audit).record("PLANTING_RSLT", "D", stock, null);
    o.verify(audit).record("ACTIVITY_TU_MAP_IMAGE", "D", image, null);
    o.verify(audit).record("ACTIVITY_TREATMENT_UNIT", "D", before, null);
    o.verify(milestones).updateOpeningMilestones(42L, USER);
    o.verify(cboa).reconcile(42L, null, USER);
  }

  @Test
  void removeAtAStaleRevisionIsRecordModified() {
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(atuRow("N", 4)));
    db.updatesStartingWith(DELETE_ATU, 0);
    assertThatThrownBy(() -> store.remove(AtuDraft.of(AtuRecord.fromRow(atuRow("N", 3))), USER))
        .hasMessage("results.web.usr.database.record.modified2");
    verify(cboa, never()).reconcile(anyLong(), any(), any());
  }

  @Test
  void removeDeletesTheGeometryAfterThePlantStockAtItsRevisionWithTheGeometryAudit() {
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(atuRow("N", 3)));
    db.scalar(AtuDao.GEOMETRY_REVISION, 6L);
    db.scalar("SELECT the.rad_seq.NEXTVAL FROM dual", 500L);
    when(audit.current()).thenReturn(new AuditContext(77L, 42L, null, null, "APP", null, "IDIR\\JSMITH"));

    store.remove(AtuDraft.of(AtuRecord.fromRow(atuRow("N", 3))), USER);

    List<String> dml = db.dml();
    assertThat(dml.get(0)).isEqualTo(AtuDao.DELETE_PLANTING);
    assertThat(dml.get(1)).startsWith("INSERT INTO the.results_audit_detail");
    assertThat(dml.get(2)).startsWith("INSERT INTO the.results_audit_geometry")
        .contains("FROM the.activity_treatment_geometry g WHERE g.activity_treatment_unit_id = :key");
    assertThat(dml.get(3)).isEqualTo(AtuDao.DELETE_GEOMETRY);
    assertThat(dml.get(4)).isEqualTo(AtuDao.DELETE_MAP_IMAGE);
    assertThat(db.lastStartingWith(AtuDao.DELETE_GEOMETRY).params()).containsEntry("rc", 6L).containsEntry("id", 9L);
    assertThat(db.lastStartingWith("INSERT INTO the.results_audit_detail").params())
        .containsEntry("bid", "ATU Id: 9").containsEntry("old", "Spatial").containsEntry("new", null)
        .containsEntry("event", 77L).containsEntry("tbl", "ACTIVITY_TREATMENT_GEOMETRY");
  }

  @Test
  void removeWithoutAnAuditEventDeletesTheGeometryUnaudited() {
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(atuRow("N", 3)));
    db.scalar(AtuDao.GEOMETRY_REVISION, 6L);
    store.remove(AtuDraft.of(AtuRecord.fromRow(atuRow("N", 3))), USER);
    assertThat(db.dml()).containsSubsequence(AtuDao.DELETE_PLANTING, AtuDao.DELETE_GEOMETRY, AtuDao.DELETE_MAP_IMAGE)
        .noneMatch(sql -> sql.contains("results_audit"));
  }

  @Test
  void removeWhenTheGeometryRowChangedMeanwhileIsRecordModified() {
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(atuRow("N", 3)));
    db.scalar(AtuDao.GEOMETRY_REVISION, 6L);
    db.updates(AtuDao.DELETE_GEOMETRY, 0);
    assertThatThrownBy(() -> store.remove(AtuDraft.of(AtuRecord.fromRow(atuRow("N", 3))), USER))
        .hasMessage("results.web.usr.database.record.modified2");
    assertThat(db.dml()).doesNotContain(AtuDao.DELETE_MAP_IMAGE);
  }

  // ── RESULTS_PLANTING_RSLT.post_update_processing ──────────────────────

  @Test
  void refreshActualPlantedChangesAnActualActivityAtItsCurrentRevision() {
    Map<String, Object> r = row("ACTIVITY_TREATMENT_UNIT_ID", 9L, "OPENING_ID", 42L, "SILV_BASE_CODE", "PL",
        "RESULTS_IND", "Y", "ATU_COMPLETION_DATE", Timestamp.valueOf("2026-01-01 00:00:00"), "REVISION_COUNT", 6L,
        "SILVICULTURE_PROJECT_ID", null, "PROJECT_UNIT_ID", null);
    db.rows(AtuDao.ROW, List.of(r));
    db.rows(AtuDao.ROW_FOR_UPDATE, List.of(r));
    db.scalar(AtuDao.ACTUAL_PLANTED, new BigDecimal(800));

    store.refreshActualPlanted(9L, "Y", USER);

    AtuTestJdbc.Call u = db.lastStartingWith(UPDATE_ATU);
    assertThat(u.sql()).startsWith("UPDATE the.activity_treatment_unit SET project_unit_id = :v0, act_planted_no = :v1,");
    assertThat(u.params()).containsEntry("v1", new BigDecimal(800)).containsEntry("revisionCount", 6L);
    verify(milestones).updateOpeningMilestones(42L, USER);
  }

  @Test
  void refreshActualPlantedSkipsPlannedStockAndPlannedActivities() {
    store.refreshActualPlanted(9L, "N", USER);
    db.rows(AtuDao.ROW, List.of(atuRow("N", 2)));
    store.refreshActualPlanted(9L, null, USER);
    assertThat(db.dml()).isEmpty();
  }
}
