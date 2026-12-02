package ca.bc.gov.nrs.results.api.inbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteCascade;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310ActionRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310ActionResult;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.support.StaticMessageSource;

class AmendmentWorkflowTest {

  private static final UserContext USER = new UserContext("IDIR\\A", "RESULTS_APPROVAL", true, 1817L, "D", "", "");

  private final OpeningWriteSupport writes = mock(OpeningWriteSupport.class);
  private final AmendmentDao dao = mock(AmendmentDao.class);
  private final AmendmentCopy copy = mock(AmendmentCopy.class);
  private final PreviewDao previews = mock(PreviewDao.class);
  private final AuditService audit = mock(AuditService.class);
  private final MilestoneRecalc recalc = mock(MilestoneRecalc.class);
  private final OpeningDeleteCascade cascade = mock(OpeningDeleteCascade.class);
  private final StoredObjects objects = mock(StoredObjects.class);
  private final Ssu310Service ssu310 = mock(Ssu310Service.class);
  private final AmendmentMail mail = mock(AmendmentMail.class);
  private final AmendmentWorkflow wf = new AmendmentWorkflow(writes, dao, copy, previews, audit, recalc, cascade,
      objects, ssu310, mail, new StaticMessageSource());

  private final AuditContext app = new AuditContext(500L, 42L, null, 3, "APP", null, "IDIR\\A");

  private void opening(String status, long rc) {
    when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, status, rc, USER));
    when(writes.lockRow(anyString(), anyString(), any())).thenReturn(Map.of());
  }

  private static String key(BusinessRuleException e) {
    return e.getViolations().get(0).key();
  }

  @Test
  void approveRunsTheCopyWithAuditingOffThenAuditsTheStatusChange() {
    opening("SUB", 7);
    when(dao.currentAmendmentNumber(42L)).thenReturn(3);
    when(dao.submission(42L, 3)).thenReturn(new String[] {"BCEID\\L", "2026-01-02"});
    when(audit.startEvent(any())).thenReturn(app);
    when(audit.preserve()).thenReturn(app);
    when(dao.approveAmendmentHistory(42L, 3, "IDIR\\A")).thenReturn(1);
    when(dao.approveAmendedOpening(42L, "IDIR\\A")).thenReturn(1);
    when(dao.hasComplianceDateRule(42L)).thenReturn(true);
    when(dao.standardsUnitIds(42L)).thenReturn(List.of(11L, 12L));
    when(dao.lastAuditEventId(42L)).thenReturn(501L);
    when(mail.decision(anyLong(), eq(true), any(), any(), any(), any())).thenReturn(List.of(UiMessage.info("w")));

    List<UiMessage> out = wf.approveAmendment(42L, 7L, USER);

    InOrder o = inOrder(audit, copy, previews, dao, recalc, mail);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(ev.capture());
    o.verify(audit).stop();
    o.verify(copy).prepareForCopy(42L);
    o.verify(copy).copyAmendment(42L, 3);
    o.verify(copy).recalcStandardsFromGeom(42L);
    o.verify(copy).deleteStockingAmendment(42L);
    o.verify(previews).deleteForAmendment(42L, 3);
    o.verify(audit).recover(app);
    o.verify(dao).approveAmendmentHistory(42L, 3, "IDIR\\A");
    o.verify(dao).approveAmendedOpening(42L, "IDIR\\A");
    o.verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    o.verify(recalc).reconcileSuMilestones(42L, 11L, USER);
    o.verify(recalc).reconcileSuMilestones(42L, 12L, USER);
    o.verify(mail).decision(42L, true, "BCEID\\L", "2026-01-02", "", 501L);
    assertThat(ev.getValue().actionCode()).isEqualTo("APP");
    assertThat(ev.getValue().description()).isEqualTo("Opening is approved.");
    assertThat(ev.getValue().openingStatus()).isEqualTo("APP");
    assertThat(ev.getValue().amendmentNumber()).isEqualTo(3);
    assertThat(out).extracting(UiMessage::text).containsExactly("results.web.warning.save.success", "w");
  }

  @Test
  void approveRefusesAnythingButSubAndAStaleRevision() {
    opening("AMD", 7);
    assertThatThrownBy(() -> wf.approveAmendment(42L, 7L, USER)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(key(e)).isEqualTo(OpeningWriteSupport.STATUS_CHANGED));
    opening("SUB", 8);
    assertThatThrownBy(() -> wf.approveAmendment(42L, 7L, USER)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(key(e)).isEqualTo(AmendmentWorkflow.MODIFIED_INBOX));
    verify(copy, never()).copyAmendment(anyLong(), any());
  }

  @Test
  void approveWithNoHistoryRowIsRecordModified() {
    opening("SUB", 7);
    when(audit.startEvent(any())).thenReturn(app);
    when(dao.submission(anyLong(), any())).thenReturn(new String[] {"", ""});
    assertThatThrownBy(() -> wf.approveAmendment(42L, null, USER)).isInstanceOfSatisfying(
        BusinessRuleException.class, e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified"));
  }

  @Test
  void rejectValidatesTheNoteFirst() {
    assertThatThrownBy(() -> wf.rejectAmendment(42L, 7L, "  ", USER)).isInstanceOfSatisfying(
        BusinessRuleException.class, e -> assertThat(key(e)).isEqualTo("sil.error.usr.required"));
    assertThatThrownBy(() -> wf.rejectAmendment(42L, 7L, "x".repeat(1801), USER)).isInstanceOfSatisfying(
        BusinessRuleException.class, e -> assertThat(e.getViolations()).extracting(RuleViolation::key)
            .containsExactly("results.web.error.invalid.length"));
    verify(writes, never()).begin(anyLong(), any(), any());
  }

  @Test
  void rejectSendsBackToAmdWithTheNoteInTheEvent() {
    opening("SUB", 7);
    when(dao.currentAmendmentNumber(42L)).thenReturn(3);
    when(dao.submission(42L, 3)).thenReturn(new String[] {"BCEID\\L", "2026-01-02"});
    when(dao.touchAmendmentHistory(42L, 3, "IDIR\\A")).thenReturn(1);
    when(dao.rejectOpening(42L, 7L, "IDIR\\A")).thenReturn(1);
    wf.rejectAmendment(42L, 7L, "redo it", USER);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("REJ");
    assertThat(ev.getValue().description()).isEqualTo("Opening amendment is rejected, status set back to"
        + " AMD(amended). Rejection note contents: redo it");
    assertThat(ev.getValue().openingStatus()).isEqualTo("APP");
    verify(previews).deleteForAmendment(42L, 3);
    verify(mail).decision(eq(42L), eq(false), eq("BCEID\\L"), eq("2026-01-02"), eq("redo it"), any());
  }

  @Test
  void rejectOfAStaleRowIsModifiedInbox() {
    opening("SUB", 8);
    assertThatThrownBy(() -> wf.rejectAmendment(42L, 7L, "n", USER)).isInstanceOfSatisfying(
        BusinessRuleException.class, e -> assertThat(key(e)).isEqualTo(AmendmentWorkflow.MODIFIED_INBOX));
  }

  @Test
  void acceptNeedsTheDistrictOrSystemAdmin() {
    opening("DFT", 2);
    when(dao.adminDistrict(42L)).thenReturn(99L);
    assertThatThrownBy(() -> wf.acceptDraft(42L, 2L, false, USER)).isInstanceOfSatisfying(
        BusinessRuleException.class, e -> assertThat(key(e)).isEqualTo(AmendmentWorkflow.ACCEPT_DISTRICT));
    when(dao.acceptDraft(42L, 2L, "IDIR\\A")).thenReturn(1);
    wf.acceptDraft(42L, 2L, true, USER);
    verify(dao).acceptDraft(42L, 2L, "IDIR\\A");
  }

  @Test
  void acceptOfAStaleDraftIsModifiedInbox() {
    opening("DFT", 2);
    when(dao.adminDistrict(42L)).thenReturn(1817L);
    when(dao.acceptDraft(42L, 2L, "IDIR\\A")).thenReturn(0);
    assertThatThrownBy(() -> wf.acceptDraft(42L, 2L, false, USER)).isInstanceOfSatisfying(
        BusinessRuleException.class, e -> assertThat(key(e)).isEqualTo(AmendmentWorkflow.MODIFIED_INBOX));
  }

  @Test
  void removeIsTheShortDelEventAndTheCascade() {
    opening("DFT", 2);
    when(cascade.delete(42L, 2L, USER)).thenReturn(List.of("0123456789ABCDEF0123456789ABCDEF", "bad key"));
    List<UiMessage> out = wf.removeDraft(42L, 2L, USER);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("DEL");
    assertThat(ev.getValue().description()).isEqualTo("Opening deleted.");
    assertThat(out).extracting(UiMessage::text).containsExactly("results.web.warning.delete.success");
  }

  @Test
  void removeOnlyForDrafts() {
    opening("APP", 2);
    assertThatThrownBy(() -> wf.removeDraft(42L, 2L, USER)).isInstanceOf(BusinessRuleException.class);
    verify(cascade, never()).delete(anyLong(), any(), any());
  }

  @Test
  void submitReusesTheRESULTS310PortWhichSendsTheEmails() {
    when(ssu310.submitAmendment(eq(42L), any(), eq(USER)))
        .thenReturn(new Ssu310ActionResult(true, List.of(UiMessage.info("Save successful."))));
    List<UiMessage> out = wf.submitAmendment(42L, 5L, USER);
    ArgumentCaptor<Ssu310ActionRequest> r = ArgumentCaptor.forClass(Ssu310ActionRequest.class);
    verify(ssu310).submitAmendment(eq(42L), r.capture(), eq(USER));
    assertThat(r.getValue().openingRevisionCount()).isEqualTo(5L);
    assertThat(r.getValue().keyCheck().openingId()).isEqualTo(42L);
    assertThat(out).extracting(UiMessage::text).containsExactly("Save successful.");
    verifyNoInteractions(mail);
  }
}
