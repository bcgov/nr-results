package ca.bc.gov.nrs.results.api.opening.amalgamation;

import static ca.bc.gov.nrs.results.api.opening.amalgamation.AmgJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationMergeSteps.Child;
import ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteCascade;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** RESULTS_OPENING_AMALGAMATION MERGE / APPROVE_XML_SUBMISSION / REJECT in legacy order. */
class AmalgamationEngineTest {

  private static final long NEW = 900L;
  private static final UserContext USER = new UserContext("IDIR\\APPR", "RESULTS_APPROVAL", true, 1817L, "D", "", "");

  private AmgJdbc db;
  private AuditService audit;
  private GeoAudit geo;
  private AmalgamationMergeSteps steps;
  private CboaMaintenance cboa;
  private OpeningDeleteCascade cascade;
  private AmalgamationEngine engine;

  @BeforeEach
  void setUp() {
    db = new AmgJdbc();
    audit = mock(AuditService.class);
    geo = mock(GeoAudit.class);
    steps = mock(AmalgamationMergeSteps.class);
    cboa = mock(CboaMaintenance.class);
    cascade = mock(OpeningDeleteCascade.class);
    engine = new AmalgamationEngine(db.jdbc, audit, geo, steps, cboa, cascade);
    db.scalars.put(AmalgamationEngine.AMALGAMATION_ID, List.of(55L));
    when(steps.childrenPrimaryFirst(NEW)).thenReturn(List.of(new Child(1, 3), new Child(2, 4)));
    when(steps.auditDescription(NEW)).thenReturn("Amalgamation approved: x");
    when(steps.mergeLandStatus(eq(NEW), any())).thenReturn(List.of("FCMI"));
  }

  @Test
  void mergeRunsTheLegacySequenceAndDeletesTheChildren() {
    db.rows.put(AmalgamationEngine.PRIMARY_AND_SUBMITTER,
        List.of(row("PRIMARY_OPENING_ID", 1L, "ENTRY_USERID", "IDIR\\SUB")));
    db.scalars.put(AmalgamationEngine.STANDARDS, List.of(31L, 30L));
    db.scalars.put(AmalgamationEngine.FOREST_COVERS, List.of(40L));
    db.scalars.put(AmalgamationEngine.OMI_KEYS, List.of("OMI"));

    List<String> keys = engine.merge(NEW, USER);

    assertThat(keys).containsExactly("FCMI", "OMI", "OMI");
    assertThat(db.callsOf(AmalgamationEngine.MOVE_SSU)).extracting(c -> c.params().get("no"))
        .containsExactly("1", "2");
    assertThat(db.callsOf(AmalgamationEngine.MOVE_SSU)).extracting(c -> c.params().get("id"))
        .containsExactly(31L, 30L);
    assertThat(db.callsOf(AmalgamationEngine.FOREST_COVERS).get(0).params()).containsEntry("primary", 1L);
    List<String> dml = db.dml();
    assertThat(dml.indexOf(AmalgamationEngine.MOVE_FORHEALTH)).isLessThan(dml.indexOf(AmalgamationEngine.MOVE_ATTACHMENTS));
    assertThat(dml.indexOf(AmalgamationEngine.APPROVE_OPENING)).isLessThan(dml.indexOf(AmalgamationEngine.DELETE_RIP));
    assertThat(dml.indexOf(AmalgamationEngine.DELETE_RIP)).isLessThan(dml.indexOf(AmalgamationEngine.DEL_SLS_ARCHIVE));
    assertThat(db.callsOf(AmalgamationEngine.DEL_CHILD_OPENING)).extracting(c -> c.params().get("id"))
        .containsExactly(1L, 2L);
    assertThat(dml.get(dml.size() - 1)).isEqualTo(AmalgamationEngine.DELETE_OA);

    InOrder o = inOrder(audit, steps);
    o.verify(audit).stop();
    o.verify(steps).mergeActivities(NEW, 1L, USER);
    o.verify(steps).mergeLandStatus(NEW, USER);
    o.verify(steps).auditDescription(NEW);
    o.verify(steps).mergeTenure(NEW, 1L, USER, false);
    o.verify(steps).mergeAuditAndAmendments(NEW, 1L);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(ev.capture());
    o.verify(audit).stop();
    assertThat(ev.getValue().actionCode()).isEqualTo("APP");
    assertThat(ev.getValue().openingStatus()).isEqualTo("APP");
    assertThat(ev.getValue().description()).isEqualTo("Amalgamation approved: x");
    verify(audit).record(eq("OPENING"), eq("U"), any(), any());
  }

  @Test
  void mergeWithoutAPrimaryIsTheUnexpectedError() {
    assertThatThrownBy(() -> engine.merge(NEW, USER)).isInstanceOf(BusinessRuleException.class);
    assertThat(db.dml()).isEmpty();
  }

  @Test
  void mergeSpatialUnionsTheChildPolygonsWithTheSubmitterAsUser() {
    db.objects.put(AmalgamationEngine.INVALID_CHILD_GEOMETRIES, 0L);
    db.objects.put(AmalgamationEngine.CHILD_GEOMETRIES, 2L);
    db.rows.put(AmalgamationEngine.NEW_CBOA_ROWS, List.of(row("CUT_BLOCK_OPEN_ADMIN_ID", 8L)));
    engine.mergeSpatial(NEW, "IDIR\\SUB");
    assertThat(db.callsOf(AmalgamationEngine.INSERT_GEOMETRY).get(0).params()).containsEntry("sub", "IDIR\\SUB");
    verify(geo).inserted(GeoTable.OPENING_GEOMETRY, NEW);
    assertThat(db.dml()).containsExactly(AmalgamationEngine.INSERT_GEOMETRY,
        AmalgamationEngine.CBOA_GROSS_FROM_GEOMETRY);
    verify(audit).record(eq("CUT_BLOCK_OPEN_ADMIN"), eq("U"), any(), any());
    assertThat(AmalgamationEngine.INSERT_GEOMETRY).contains("SDO_AGGR_UNION", "'Amalgamated by RESULTS'", "2409");
  }

  @Test
  void mergeSpatialSkipsWhenNoChildHasAPolygonAndFailsOnAnInvalidOne() {
    db.objects.put(AmalgamationEngine.INVALID_CHILD_GEOMETRIES, 0L);
    db.objects.put(AmalgamationEngine.CHILD_GEOMETRIES, 0L);
    engine.mergeSpatial(NEW, "IDIR\\SUB");
    assertThat(db.dml()).isEmpty();

    db.objects.put(AmalgamationEngine.INVALID_CHILD_GEOMETRIES, 1L);
    assertThatThrownBy(() -> engine.mergeSpatial(NEW, "IDIR\\SUB"))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).args())
            .contains("-20100"));
  }

  @Test
  void esfApprovalKeepsTheChildrenByDefaultAsLegacyDid() {
    db.scalars.put(AmalgamationEngine.PRIMARY, List.of(1L));
    engine.approveXmlSubmission(NEW, USER, false);
    verify(cascade, never()).delete(anyLong(), any(), any());
    InOrder o = inOrder(steps, audit, cboa);
    o.verify(steps).mergeTenure(NEW, 1L, USER, true);
    o.verify(steps).mergeActivities(NEW, null, USER);
    o.verify(steps).mergeLandStatus(NEW, USER);
    o.verify(steps).mergeAuditAndAmendments(NEW, 1L);
    o.verify(audit).startEvent(any());
    o.verify(cboa).reconcile(NEW, null, USER);
    assertThat(db.dml()).containsExactly(AmalgamationEngine.DELETE_RIP, AmalgamationEngine.DELETE_AO,
        AmalgamationEngine.DELETE_OA, AmalgamationEngine.APPROVE_OPENING);
    assertThat(db.calls.stream().anyMatch(c -> c.sql().equals(AmalgamationEngine.DEL_CHILD_OPENING))).isFalse();
  }

  @Test
  void esfApprovalDeletesTheChildrenWhenTheR3SwitchIsOn() {
    db.scalars.put(AmalgamationEngine.CURRENT_REVISION, List.of(9L));
    when(cascade.delete(anyLong(), any(), any())).thenReturn(List.of("K"));
    List<String> keys = engine.approveXmlSubmission(NEW, USER, true);
    verify(cascade).delete(1L, 9L, USER);
    verify(cascade).delete(2L, 9L, USER);
    assertThat(keys).containsExactly("FCMI", "K", "K");
  }

  @Test
  void rejectReopensEachChildUnderItsOwnRejEventThenDeletesTheNewOpening() {
    db.rows.put(AmalgamationEngine.REJECT_HEADER, List.of(row("OPENING_AMALGAMATION_ID", 55L,
        "REVISION_COUNT", 2L, "ENTRY_USERID", "IDIR\\SUB")));
    db.rows.put(AmalgamationEngine.REJECT_CHILDREN, List.of(row("OPENING_ID", 1L, "REVISION_COUNT", 3L),
        row("OPENING_ID", 2L, "REVISION_COUNT", 4L)));
    when(cascade.delete(NEW, 2L, USER)).thenReturn(List.of("K"));

    AmalgamationEngine.RejectOutcome out = engine.reject(NEW, "Too small", USER);

    assertThat(out.submittedByUser()).isEqualTo("IDIR\\SUB");
    assertThat(out.childOpeningIds()).containsExactly(1L, 2L);
    assertThat(out.objectKeys()).containsExactly("K");
    assertThat(db.callsOf(AmalgamationEngine.REOPEN_CHILD)).extracting(c -> c.params().get("rc"))
        .containsExactly(3L, 4L);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    InOrder o = inOrder(audit, cascade);
    o.verify(audit).startEvent(ev.capture());
    o.verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    o.verify(audit).startEvent(ev.capture());
    o.verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    o.verify(cascade).delete(NEW, 2L, USER);
    o.verify(audit).startEvent(ev.capture());
    List<AuditEventRequest> events = ev.getAllValues();
    assertThat(events.get(0).actionCode()).isEqualTo("REJ");
    assertThat(events.get(0).openingId()).isEqualTo(1L);
    assertThat(events.get(0).openingStatus()).isEqualTo("APP");
    assertThat(events.get(0).description()).isEqualTo("Opening amalgamation is rejected, all openings in list will"
        + " have status set back to APP(approve). Rejection note: Too small");
    assertThat(events.get(1).openingId()).isEqualTo(2L);
    assertThat(events.get(2).actionCode()).isEqualTo("DEL");
    assertThat(events.get(2).openingStatus()).isEqualTo("AMG");
    assertThat(events.get(2).description())
        .isEqualTo("Opening created for amalgamtaion is deleted : Opening ID = 900. Reject note: Too small");
    assertThat(db.dml()).containsSubsequence(AmalgamationEngine.REOPEN_CHILD, AmalgamationEngine.DELETE_RIP,
        AmalgamationEngine.DELETE_AO);
  }

  @Test
  void rejectWithAChildChangedMeanwhileIsRecordModified2() {
    db.rows.put(AmalgamationEngine.REJECT_HEADER, List.of(row("OPENING_AMALGAMATION_ID", 55L,
        "REVISION_COUNT", 2L, "ENTRY_USERID", "IDIR\\SUB")));
    db.rows.put(AmalgamationEngine.REJECT_CHILDREN, List.of(row("OPENING_ID", 1L, "REVISION_COUNT", 3L)));
    db.updates.put(AmalgamationEngine.REOPEN_CHILD, 0);
    assertThatThrownBy(() -> engine.reject(NEW, "x", USER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.modified2"));
    verify(cascade, never()).delete(anyLong(), any(), any());
  }

  @Test
  void deleteChildRemovesTheGeometryAtItsRevisionAndTheOpening() {
    db.scalars.put(AmalgamationEngine.CHILD_GEOMETRY_REVISION, List.of(7L));
    engine.deleteChild(1L);
    assertThat(db.dml()).containsSubsequence(AmalgamationEngine.DEL_CHILD_AO, AmalgamationEngine.DEL_OMI,
        AmalgamationEngine.DEL_SEA, AmalgamationEngine.DEL_CHILD_GEOMETRY, AmalgamationEngine.DEL_CHILD_OPENING);
    assertThat(db.callsOf(AmalgamationEngine.DEL_CHILD_GEOMETRY).get(0).params()).containsEntry("rc", 7L);
  }
}
