package ca.bc.gov.nrs.results.api.opening.delete;

import static ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteCascade.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/**
 * RESULTS_DELETE_OPENING (nr-mof-db PROCEDURES/V202610091457.10__RESULTS_DELETE_OPENING.sql): guards, the
 * 31 steps in legacy order, the R4 additions and the MIL audit wrapping of the milestone deletes.
 */
class OpeningDeleteCascadeTest {

  private static final long ID = 42L;
  private static final UserContext USER = new UserContext("IDIR\\APPR", "RESULTS_APPROVAL", true, 1817L, "D", "", "");
  private static final AuditContext DEL = new AuditContext(900L, ID, null, null, "APP", null, "IDIR\\APPR");

  private RecordingJdbc db;
  private AuditService audit;
  private AuditScope scope;
  private OpeningDeleteCascade cascade;

  @BeforeEach
  void setUp() {
    db = new RecordingJdbc();
    audit = mock(AuditService.class);
    scope = mock(AuditScope.class);
    when(scope.preserve()).thenReturn(DEL);
    cascade = new OpeningDeleteCascade(db.jdbc, audit, scope, new DeleteMilestoneRecalc(db.jdbc, audit),
        new GeoAudit(db.jdbc, audit));
    db.rows.put(S31_SELECT, List.of(row("OPENING_ID", ID)));
  }

  private static Map<String, Object> row(Object... kv) {
    Map<String, Object> m = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  /** One forest cover, one SU with one layer and milestones, all three geometries present. */
  private void populated() {
    db.scalars.put(S8_IDS, List.of(7L));
    db.scalars.put(S8E_INIT, List.of(3L));
    db.scalars.put(S11_IDS, List.of(11L)); // also DeleteMilestoneRecalc.SSU_IDS (same text)
    db.scalars.put(S11A_IDS, List.of(21L));
    db.scalars.put(S11F_INIT, List.of(4L));
    db.scalars.put(S23_INIT, List.of(5L));
    db.counts.put(S10, 2L);
    db.rows.put(DeleteMilestoneRecalc.MILESTONES_FOR_UPDATE,
        List.of(row("STOCKING_STANDARD_UNIT_ID", 11L, "SILV_MILESTONE_TYPE_CODE", "RG", "LATE_OFFSET_YEARS", 6)));
  }

  @Test
  void runsTheLegacyCascadeInOrderWithTheR4Additions() {
    populated();
    cascade.delete(ID, 9L, USER);

    assertThat(db.dml()).containsExactly(
        S1,                                    // 1  planting_rslt
        S2,                                    // 2  activity_tu_map_image
        S3,                                    // 3  activity_tu_comment_link
        S4,                                    // 4  activity_treatment_geometry (results_ind N)
        R4_RIP,                                // R4 results_inbox_preview of the s.108 applications
        R4_FRPA,                               // R4 results_frpa_attachment
        R4_SRAR,                               // R4 silv_relief_atu_regime
        R4_SRA,                                // R4 silv_relief_application
        S5,                                    // 5  activity_treatment_unit (results_ind N)
        DeleteMilestoneRecalc.UPDATE_MILESTONE, // 6  UPDATE_OPENING_MILESTONES (reconcile)
        S7,                                    // 7  forhealth_rslt (opening)
        S8A, S8B, S8C, S8D, S8E,               // 8  per forest cover
        S9,                                    // 9  forest_cover
        S11A, S11B, S11C, S11D, S11E, S11F,    // 11 per SU (d under the MIL event)
        S12,                                   // 12 forest_cover_map_image
        S13,                                   // 13 stocking_ecology
        S14,                                   // 14 stocking_standard_unit
        S15,                                   // 15 opening_land_status
        S16,                                   // 16 opening_comment_link
        S17,                                   // 17 results_inbox_preview
        S18,                                   // 18 opening_map_image
        S19,                                   // 19 cut_block_open_admin, incomplete tenures
        S20,                                   // 20 cut_block_open_admin released
        S21,                                   // 21 amalgamated_opening
        S22,                                   // 22 opening_amalgamation
        S23_SEA, S23,                          // 23 opening_slope_aspect_elevation, opening_geometry
        S24, S25, S26, S27, S28,               // 24-28 archives
        S29,                                   // 29 stocking_event_history
        S30,                                   // 30 opening_amendment_history
        R4_OA,                                 // R4 opening_attachment
        S31);                                  // 31 opening, revision-checked
  }

  @Test
  void statementsMatchTheProcedureText() {
    assertThat(S4).isEqualTo("DELETE FROM the.activity_treatment_geometry WHERE activity_treatment_unit_id IN"
        + " (SELECT activity_treatment_unit_id FROM the.activity_treatment_unit WHERE opening_id = :id"
        + " AND results_ind = 'N')");
    assertThat(S19).isEqualTo("DELETE FROM the.cut_block_open_admin WHERE opening_id = :id AND NOT"
        + " (forest_file_id IS NOT NULL AND cutting_permit_id IS NOT NULL AND cut_block_id IS NOT NULL)");
    assertThat(S20).contains("SET opening_id = NULL, opening_gross_area = NULL, opening_prime_licence_ind = NULL,"
        + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1");
    assertThat(S17).contains("WHERE opening_id = :id OR opening_amalgamation_id IN")
        .contains("(oa.opening_id = :id OR ao.opening_id = :id)");
    assertThat(S31).isEqualTo("DELETE FROM the.opening WHERE opening_id = :id AND revision_count = :rc");
    assertThat(R4_SRA).isEqualTo("DELETE FROM the.silv_relief_application WHERE activity_treatment_unit_id IN"
        + " (SELECT activity_treatment_unit_id FROM the.activity_treatment_unit WHERE opening_id = :id)"
        + " OR amendment_opening_id = :id");
  }

  @Test
  void withNoChildrenTheGeometryAndPerRowStepsAreSkipped() {
    cascade.delete(ID, 9L, USER);
    assertThat(db.dml()).containsExactly(S1, S2, S3, S4, R4_RIP, R4_FRPA, R4_SRAR, R4_SRA, S5, S7, S9, S12, S13,
        S14, S15, S16, S17, S18, S19, S20, S21, S22, S24, S25, S26, S27, S28, S29, S30, R4_OA, S31);
    verify(audit, never()).startEvent(any());
  }

  @Test
  void guardActivitiesStopsBeforeAnyDelete() {
    db.counts.put(GUARD_ACTIVITIES, 1L);
    assertThatThrownBy(() -> cascade.delete(ID, 9L, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.activities.exist"));
    assertThat(db.dml()).isEmpty();
  }

  @Test
  void guardSparRequestStopsBeforeAnyDelete() {
    db.counts.put(GUARD_SPAR, 1L);
    assertThatThrownBy(() -> cascade.delete(ID, 9L, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.sparRequest.exist"));
    assertThat(db.dml()).isEmpty();
  }

  @Test
  void staleOpeningRevisionIsTheKeyedRecordModifiedAtTheLastStep() {
    db.updates.put(S31, 0);
    assertThatThrownBy(() -> cascade.delete(ID, 8L, USER)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("results.web.usr.database.record.modified");
      assertThat(v.args()).containsExactly("RESULTS_201_INBOX_SRCH", "REMOVE", "OPENING");
    });
    assertThat(db.lastCall(S31).params()).containsEntry("rc", 8L).containsEntry("id", ID);
    assertThat(db.dml().get(db.dml().size() - 1)).isEqualTo(S31);
  }

  @Test
  void aMissingRevisionNeverMatches() {
    db.updates.put(S31, 0);
    assertThatThrownBy(() -> cascade.delete(ID, null, USER)).isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void geometryIsDeletedAtTheRevisionJustReadAndAMismatchIsModified2() {
    populated();
    db.updates.put(S23, 0);
    assertThatThrownBy(() -> cascade.delete(ID, 9L, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified2"));
    assertThat(db.lastCall(S23).params()).containsEntry("rc", 5L);
    assertThat(db.lastCall(S8E).params()).containsEntry("rc", 3L).containsEntry("fc", 7L);
    assertThat(db.lastCall(S11F).params()).containsEntry("rc", 4L).containsEntry("ssu", 11L);
  }

  @Test
  void withTheDelEventActiveEachGeometryDeleteIsPrecededByItsGeometryAudit() {
    populated();
    when(audit.current()).thenReturn(DEL);
    db.scalars.put(S4_IDS, List.of(31L, 32L));
    db.scalars.put(GeoAudit.NEXT_DETAIL_ID, List.of(500L));
    cascade.delete(ID, 9L, USER);

    List<String> dml = db.dml();
    String detail = GeoAudit.INSERT_DETAIL;
    int s4 = dml.indexOf(S4);
    assertThat(dml.subList(s4 - 4, s4)).containsExactly(detail,
        snapshot("activity_treatment_geometry", "activity_treatment_unit_id"), detail,
        snapshot("activity_treatment_geometry", "activity_treatment_unit_id"));
    int s11f = dml.indexOf(S11F);
    assertThat(dml.subList(s11f - 2, s11f)).containsExactly(detail,
        snapshot("stocking_standard_geometry", "stocking_standard_unit_id"));
    int s23 = dml.indexOf(S23);
    assertThat(dml.subList(s23 - 3, s23)).containsExactly(S23_SEA, detail,
        snapshot("opening_geometry", "opening_id"));
    // Forest cover geometry has no audit trigger.
    assertThat(dml.get(dml.indexOf(S8E) - 1)).isEqualTo(S8D);

    List<Map<String, Object>> details = db.calls.stream().filter(c -> c.sql().equals(detail))
        .map(RecordingJdbc.Call::params).toList();
    assertThat(details).extracting(p -> p.get("bid"))
        .containsExactly("ATU Id: 31", "ATU Id: 32", "SU Id: ", "Opening Id: 42");
    assertThat(details).allSatisfy(p -> {
      assertThat(p).containsEntry("event", 900L).containsEntry("old", "Spatial").containsEntry("new", null)
          .containsEntry("userId", "IDIR\\APPR");
    });
  }

  private static String snapshot(String table, String key) {
    return "INSERT INTO the.results_audit_geometry (results_audit_detail_id, geometry, feature_area,"
        + " feature_perimeter, capture_method_code, data_source_code, feature_class_skey, observation_date,"
        + " data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
        + " SELECT :detail, g.geometry, g.feature_area, g.feature_perimeter, g.capture_method_code,"
        + " g.data_source_code, g.feature_class_skey, g.observation_date, g.data_quality_comment, g.update_userid,"
        + " g.update_timestamp, g.update_userid, g.update_timestamp, g.revision_count FROM the." + table
        + " g WHERE g." + key + " = :key";
  }

  @Test
  void milestoneDeletesAreAuditedUnderAMilEventThenTheDelEventIsRestored() {
    populated();
    Map<String, Object> sm = row("STOCKING_STANDARD_UNIT_ID", 11L, "SILV_MILESTONE_TYPE_CODE", "FG");
    db.rows.put(S11D_SELECT, List.of(sm));
    cascade.delete(ID, 9L, USER);

    InOrder o = inOrder(scope, audit);
    o.verify(scope).preserve();
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(ev.capture());
    o.verify(audit).record("STOCKING_MILESTONE", "D", sm, null);
    o.verify(scope).recover(DEL);
    assertThat(ev.getValue().actionCode()).isEqualTo("MIL");
    assertThat(ev.getValue().description()).isEqualTo("Milestone was modified.");
    assertThat(ev.getValue().openingStatus()).isNull(); // looked up from OPENING, as legacy
    assertThat(ev.getValue().openingId()).isEqualTo(ID);
    // The MIL event surrounds exactly the milestone delete.
    List<String> all = db.all();
    assertThat(all.indexOf(S11D)).isGreaterThan(all.indexOf(S11C)).isLessThan(all.indexOf(S11E));
  }

  @Test
  void noMilEventWhenTheOpeningHasNoMilestones() {
    populated();
    db.counts.put(S10, 0L);
    cascade.delete(ID, 9L, USER);
    assertThat(db.dml()).doesNotContain(S11D);
    verify(audit, never()).startEvent(any());
    verify(scope, never()).recover(any());
  }

  @Test
  void auditedTablesRecordEachDeletedRowAfterItsDelete() {
    Map<String, Object> pr = row("ACTIVITY_TREATMENT_UNIT_ID", 1L);
    Map<String, Object> atu = row("ACTIVITY_TREATMENT_UNIT_ID", 1L);
    Map<String, Object> cboaGone = row("CUT_BLOCK_OPEN_ADMIN_ID", 50L, "OPENING_ID", ID);
    Map<String, Object> cboaKept = row("CUT_BLOCK_OPEN_ADMIN_ID", 51L, "OPENING_ID", ID);
    Map<String, Object> cboaReleased = row("CUT_BLOCK_OPEN_ADMIN_ID", 51L, "OPENING_ID", null);
    Map<String, Object> opening = row("OPENING_ID", ID, "REVISION_COUNT", 9L);
    db.rows.put(S1_SELECT, List.of(pr));
    db.rows.put(S5_SELECT, List.of(atu));
    db.rows.put(S19_SELECT, List.of(cboaGone));
    db.rows.put(S20_SELECT, List.of(cboaKept));
    db.rows.put(S20_ROW, List.of(cboaReleased));
    db.rows.put(S31_SELECT, List.of(opening));
    cascade.delete(ID, 9L, USER);

    InOrder o = inOrder(audit);
    o.verify(audit).record("PLANTING_RSLT", "D", pr, null);
    o.verify(audit).record("ACTIVITY_TREATMENT_UNIT", "D", atu, null);
    o.verify(audit).record("CUT_BLOCK_OPEN_ADMIN", "D", cboaGone, null);
    o.verify(audit).record("CUT_BLOCK_OPEN_ADMIN", "U", cboaKept, cboaReleased);
    o.verify(audit).record("OPENING", "D", opening, null);
    assertThat(db.lastCall(S20).params()).containsEntry("user", "IDIR\\APPR");
    // Each row is read before its delete.
    List<String> all = db.all();
    assertThat(all.indexOf(S1_SELECT)).isLessThan(all.indexOf(S1));
    assertThat(all.indexOf(S31_SELECT)).isLessThan(all.indexOf(S31));
  }

  @Test
  void returnsTheObjectKeysOfDeletedAttachmentsAndMapImages() {
    db.rows.put(S2_SELECT, List.of(row("ACTIVITY_TU_MAP_IMAGE_ID", 1L, "OBJECT_KEY", "AAAA0000AAAA0000AAAA0000AAAA0001")));
    db.scalars.put(R4_FRPA_KEYS, List.of("BBBB0000BBBB0000BBBB0000BBBB0002"));
    db.scalars.put(S12_KEYS, List.of("CCCC0000CCCC0000CCCC0000CCCC0003"));
    db.rows.put(S18_SELECT, List.of(row("OPENING_MAP_IMAGE_ID", 2L, "OBJECT_KEY", "DDDD0000DDDD0000DDDD0000DDDD0004")));
    db.scalars.put(R4_OA_KEYS, List.of("EEEE0000EEEE0000EEEE0000EEEE0005"));
    assertThat(cascade.delete(ID, 9L, USER)).containsExactly(
        "AAAA0000AAAA0000AAAA0000AAAA0001", "BBBB0000BBBB0000BBBB0000BBBB0002", "CCCC0000CCCC0000CCCC0000CCCC0003",
        "DDDD0000DDDD0000DDDD0000DDDD0004", "EEEE0000EEEE0000EEEE0000EEEE0005");
    // Keys are read before their rows are deleted.
    List<String> all = db.all();
    assertThat(all.indexOf(R4_OA_KEYS)).isLessThan(all.indexOf(R4_OA));
    assertThat(all.indexOf(S12_KEYS)).isLessThan(all.indexOf(S12));
    assertThat(all.indexOf(R4_FRPA_KEYS)).isLessThan(all.indexOf(R4_FRPA));
  }

  @Test
  void theOpeningAttachmentsGoBeforeTheOpeningAndTheReliefApplicationsBeforeTheActivities() {
    cascade.delete(ID, 9L, USER);
    List<String> dml = db.dml();
    assertThat(dml.indexOf(R4_OA)).isEqualTo(dml.indexOf(S31) - 1);
    assertThat(dml.indexOf(R4_SRA)).isLessThan(dml.indexOf(S5)).isLessThan(dml.indexOf(S30));
    assertThat(dml.indexOf(R4_RIP)).isLessThan(dml.indexOf(R4_SRA));
    assertThat(dml.indexOf(R4_FRPA)).isLessThan(dml.indexOf(R4_SRA));
    assertThat(dml.indexOf(R4_SRAR)).isLessThan(dml.indexOf(R4_SRA));
  }

  @Test
  void stepSixRunsAfterTheActivitiesAreGone() {
    populated();
    cascade.delete(ID, 9L, USER);
    List<String> all = db.all();
    assertThat(all.indexOf(DeleteMilestoneRecalc.MILESTONES_FOR_UPDATE))
        .isGreaterThan(all.indexOf(S5)).isLessThan(all.indexOf(S7));
    verify(audit).record(eq("STOCKING_MILESTONE"), eq("U"), any(), isNull());
    verify(audit, never()).insertDetail(any(), any());
    verify(audit, never()).record(eq("FOREST_COVER"), anyString(), any(), any());
  }
}
