package ca.bc.gov.nrs.results.api.standards;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.support.StaticMessageSource;

/** RESULTS205 screen state, Pre-Approve and attachment View. */
class Std205ServiceTest {

  StandardsRegimeReader reader = mock(StandardsRegimeReader.class);
  StandardsRegimeDecisions decisions = mock(StandardsRegimeDecisions.class);
  StandardsRegimeDao dao = mock(StandardsRegimeDao.class);
  ObjectStore store = mock(ObjectStore.class);
  InboxPreApproval rip = mock(InboxPreApproval.class);
  @SuppressWarnings("unchecked")
  ObjectProvider<InboxPreApproval> rips = mock(ObjectProvider.class);
  Std205Service service;

  static final Caller PREVIEWER = StandardsRegimeButtonsTest.caller(StandardsRegimeButtonsTest.DISTRICT_10,
      ResultsRoles.PREVIEW, ResultsRoles.DECLARATION);
  static final Caller APPROVER = StandardsRegimeDecisionsTest.APPROVER;

  static StandardsRegimeView view(String status, String ripId) {
    StandardsRegimeView.Header h = StandardsRegimeDecisionsTest.header(status);
    h = new StandardsRegimeView.Header(h.standardsRegimeId(), "", h.standardsRegimeName(), "", "", "", "", status, "",
        "", "", "Y", "", "", "", "", "", "", "", "IDIR\\S", ripId, "N", "", 3L);
    return new StandardsRegimeView(h, List.of(), List.of(new StandardsRegimeView.OrgUnit(10L, "DCK", "Chilliwack")),
        List.of(), List.of(), List.of(), new StandardsRegimeView.Layers(1L, null, null, null, null), "I",
        StandardsRegimeView.Layer.empty("I"), List.of(), List.of());
  }

  @BeforeEach
  void setUp() {
    when(rips.getIfAvailable()).thenReturn(rip);
    when(rip.find(any())).thenReturn(Optional.empty());
    service = new Std205Service(reader, decisions, dao, store, new WebadeActions(), new StaticMessageSource(), rips);
    when(reader.read(eq(5L), any(), anyBoolean())).thenReturn(view("SUB", ""));
    when(reader.facts(5L)).thenReturn(new StandardsRegimeReader.Facts(view("SUB", "").header(),
        StandardsRegimeButtons.Regime.of(view("SUB", ""))));
  }

  @Test
  void approverSeesApproveAndEditableDates() {
    Std205Screen s = service.screen(5L, null, APPROVER);
    assertThat(s.buttons().approveVisible()).isTrue();
    assertThat(s.buttons().approveEnabled()).isTrue();
    assertThat(s.buttons().preApproveVisible()).isFalse();
    assertThat(s.buttons().notApproveEnabled()).isTrue();
    assertThat(s.buttons().datesEditable()).isTrue();
  }

  @Test
  void previewerPreApprovesWithTheComment() {
    service.preApprove(5L, new Std205Requests.PreApprove("looks fine"), PREVIEWER);
    verify(rip).preApprove(PreviewKey.standards(5L), "looks fine", PREVIEWER.user());
  }

  @Test
  void preApproveRefusedWhenAlreadyPreApprovedOrForAnApprover() {
    when(reader.facts(5L)).thenReturn(new StandardsRegimeReader.Facts(view("SUB", "8").header(),
        StandardsRegimeButtons.Regime.of(view("SUB", "8"))));
    assertThatThrownBy(() -> service.preApprove(5L, new Std205Requests.PreApprove("x"), PREVIEWER))
        .isInstanceOf(BusinessRuleException.class).hasMessage(Std205Service.PRE_APPROVE_REFUSED);
    assertThatThrownBy(() -> service.preApprove(5L, new Std205Requests.PreApprove("x"), APPROVER))
        .isInstanceOf(BusinessRuleException.class);
    verify(rip, never()).preApprove(any(), any(), any());
  }

  @Test
  void decisionWithoutRevisionIsRecordModified() {
    assertThatThrownBy(() -> service.approve(5L, new Std205Requests.Decision("", "", null, null), APPROVER))
        .isInstanceOf(BusinessRuleException.class).hasMessage("results.web.usr.database.record.modified");
    verify(decisions, never()).approve(anyLong(), any(StandardsRegimeDecisions.Decision.class), any());
  }

  @Test
  void attachmentStreamsTheObjectUnderItsGuid() {
    when(dao.attachments(5L)).thenReturn(List.of(
        new StandardsRegimeDao.AttachmentRow(7L, "plan.pdf", "d", "PDF", "ABCDEF0123456789ABCDEF0123456789", 1L)));
    when(store.get("ABCDEF0123456789ABCDEF0123456789")).thenReturn(new ByteArrayInputStream(new byte[] {1}));
    Std205Service.Content c = service.attachment(5L, 7L);
    assertThat(c.fileName()).isEqualTo("plan.pdf");
    assertThat(c.contentType()).isEqualTo("application/pdf");
    assertThatThrownBy(() -> service.attachment(5L, 8L)).isInstanceOf(RuntimeException.class);
  }
}
