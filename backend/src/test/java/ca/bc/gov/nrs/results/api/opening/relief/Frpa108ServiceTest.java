package ca.bc.gov.nrs.results.api.opening.relief;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.opening.attachment.AttachmentFileSizes;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppRow;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppValues;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.OpeningFacts;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;

/** RESULTS108 screen service: the write template, button rules (S-items), Save / Submit / Delete / Pre-Approve. */
class Frpa108ServiceTest {

  static final UserContext USER = new UserContext("BCEID\\LIC", "RESULTS_DECLARATION", false, null, "", "00001", "00");
  static final long OPENING = 42L;
  static final long APP_ID = 7L;
  static final TombstoneKeys KEYS = TombstoneKeys.ofOpeningId(OPENING);
  static final TombstoneKeyCheck CHECK = new TombstoneKeyCheck(OPENING, KEYS, KEYS);

  Frpa108Dao dao = mock(Frpa108Dao.class);
  TombstoneService tombstones = mock(TombstoneService.class);
  OpeningWriteSupport writes = mock(OpeningWriteSupport.class);
  ReliefAccess access = mock(ReliefAccess.class);
  ReliefApproval approval = mock(ReliefApproval.class);
  ReliefMail mail = mock(ReliefMail.class);
  AuditService audit = mock(AuditService.class);
  CodeListService codes = mock(CodeListService.class);
  AttachmentFileSizes sizes = mock(AttachmentFileSizes.class);
  StoredObjects stored = mock(StoredObjects.class);
  InboxPreApproval preApproval = mock(InboxPreApproval.class);
  ReliefAmendmentWorkflow workflow = mock(ReliefAmendmentWorkflow.class);
  MessageSource messages = mock(MessageSource.class);
  Tombstone tombstone = mock(Tombstone.class);
  Frpa108Service service;

  static AppRow app(String status) {
    return new AppRow(APP_ID, 1, status, "", 900L, OPENING, "DN", "", "Fire", "", "", "", "", "", "", null,
        "2019-01-01", "2021-01-01", null, null, "N", "Y", "N", "N", "N", "Y", "", "", "", "", "", 3L);
  }

  static Frpa108Views.SaveRequest request(Long id) {
    return new Frpa108Views.SaveRequest(id, id == null ? null : 3L, "900", "2019-01-01", "2021-01-01", "N", "Y", "N",
        "N", "N", "Y", CHECK);
  }

  @SuppressWarnings("unchecked")
  static <T> ObjectProvider<T> provider(T bean) {
    ObjectProvider<T> p = mock(ObjectProvider.class);
    when(p.getIfAvailable()).thenReturn(bean);
    return p;
  }

  @BeforeEach
  void setUp() {
    service = new Frpa108Service(dao, tombstones, writes, access, approval, mail, audit, codes, sizes, stored,
        provider(preApproval), provider(workflow), messages,
        Clock.fixed(Instant.parse("2026-11-30T18:00:00Z"), ZoneId.of("America/Vancouver")));
    when(tombstone.openingId()).thenReturn(OPENING);
    when(tombstone.keys()).thenReturn(KEYS);
    when(tombstone.editEnabled()).thenReturn(true);
    when(tombstone.narArea()).thenReturn("20.0");
    when(tombstones.get(eq(OPENING), any())).thenReturn(tombstone);
    when(tombstones.requireViewable(eq(OPENING), any())).thenReturn(tombstone);
    when(writes.begin(eq(OPENING), any(), any()))
        .thenReturn(new OpeningWriteSupport.OpeningWriteContext(OPENING, "APP", 8L, USER));
    when(access.mayMaintain()).thenReturn(true);
    when(dao.opening(OPENING)).thenReturn(new OpeningFacts("APP", 1919L, 8L));
    when(dao.isOpeningDisturbance(OPENING, 900L)).thenReturn(true);
    when(dao.applicationIds(OPENING)).thenReturn(List.of(APP_ID));
    when(preApproval.find(any())).thenReturn(Optional.empty());
    when(messages.getMessage(any(String.class), any(), any(String.class), any())).thenAnswer(i -> i.getArgument(0));
  }

  @Test
  void saveInsertsADraftAndShowsIt() {
    when(dao.insert(eq(OPENING), any(), eq(USER))).thenReturn(APP_ID);
    when(dao.find(OPENING, APP_ID)).thenReturn(app("DFT"));

    Frpa108Views.View v = service.save(OPENING, request(null), USER);

    ArgumentCaptor<AppValues> values = ArgumentCaptor.forClass(AppValues.class);
    verify(dao).insert(eq(OPENING), values.capture(), eq(USER));
    assertThat(values.getValue().statusCode()).isEqualTo("DFT");
    assertThat(values.getValue().atuId()).isEqualTo(900L);
    assertThat(values.getValue().obligationMetInd()).isEqualTo("Y");
    assertThat(v.application().applicationId()).isEqualTo(APP_ID);
    assertThat(v.selectedRecord()).isEqualTo(1);
    assertThat(v.messages()).extracting(UiMessage::text).containsExactly("results.web.warning.save.success");
    assertThat(v.buttons().save()).isTrue();
    assertThat(v.buttons().submit()).isTrue();
    assertThat(v.buttons().saveActivity()).isTrue();
  }

  @Test
  void saveIsRefusedWithoutTheMaintainRoles() {
    when(access.mayMaintain()).thenReturn(false);
    assertThatThrownBy(() -> service.save(OPENING, request(null), USER))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(e.getViolations().get(0).key()).isEqualTo("results.error.forbidden"));
    verify(dao, never()).insert(anyLong(), any(), any());
  }

  @Test
  void saveIsRefusedWithoutOpeningSecurity() {
    when(tombstone.editEnabled()).thenReturn(false);
    assertThatThrownBy(() -> service.save(OPENING, request(null), USER)).isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void aSubmittedApplicationCannotBeSaved() {
    when(dao.find(OPENING, APP_ID)).thenReturn(app("SUB"));
    assertThatThrownBy(() -> service.save(OPENING, request(APP_ID), USER))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(e.getViolations().get(0).key()).isEqualTo("results.error.forbidden"));
  }

  @Test
  void aDisturbanceOfAnotherOpeningIsRefused() {
    when(dao.isOpeningDisturbance(OPENING, 900L)).thenReturn(false);
    assertThatThrownBy(() -> service.save(OPENING, request(null), USER))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(e.getViolations().get(0).field()).isEqualTo("disAtuId"));
  }

  @Test
  void submitOnAnAmendedOpeningSubmitsTheAmendmentAndSendsTheMails() {
    when(dao.opening(OPENING)).thenReturn(new OpeningFacts("AMD", 1919L, 8L));
    when(writes.begin(eq(OPENING), any(), any()))
        .thenReturn(new OpeningWriteSupport.OpeningWriteContext(OPENING, "AMD", 8L, USER));
    when(dao.currentAmendmentNumber(OPENING)).thenReturn(4L);
    when(dao.find(OPENING, APP_ID)).thenReturn(app("DFT"));
    when(audit.startEvent(any())).thenReturn(new AuditContext(77L, OPENING, null, 4, "AMD", null, USER.userId()));
    when(mail.submitted(anyLong(), any(), any(), any(), any(), any()))
        .thenReturn(List.of(UiMessage.info("no district e-mail")));

    Frpa108Views.View v = service.submit(OPENING, request(APP_ID), USER);

    ArgumentCaptor<AppValues> values = ArgumentCaptor.forClass(AppValues.class);
    verify(dao).update(eq(APP_ID), eq(3L), values.capture(), eq(USER));
    assertThat(values.getValue().statusCode()).isEqualTo("SUB");
    assertThat(values.getValue().submittedDate()).isEqualTo("2026-11-30");
    assertThat(values.getValue().submittedByUserid()).isEqualTo("BCEID\\LIC");
    assertThat(values.getValue().openingAmendmentNumber()).isEqualTo(4L);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("SUB");
    verify(workflow).submitAmendment(OPENING, 8L, USER);
    verify(mail).submitted(eq(OPENING), eq(KEYS), eq(1919L), any(), eq(77L), eq(USER));
    assertThat(v.messages()).extracting(UiMessage::text)
        .containsExactly("no district e-mail", "results.web.warning.save.success");
  }

  @Test
  void submitNeedsTheEligibilityAndAuthorization() {
    when(dao.find(OPENING, APP_ID)).thenReturn(app("DFT"));
    Frpa108Views.SaveRequest r = new Frpa108Views.SaveRequest(APP_ID, 3L, "900", "2019-01-01", "2021-01-01", "N",
        "N", "N", "N", "N", "N", CHECK);
    assertThatThrownBy(() -> service.submit(OPENING, r, USER)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(e.getViolations()).hasSize(2));
    verify(writes, never()).begin(anyLong(), any(), any());
  }

  @Test
  void submitWithoutAnApplicationIsRefused() {
    assertThatThrownBy(() -> service.submit(OPENING, request(null), USER)).isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void deleteRemovesTheApplicationItsObjectsAfterCommitAndMailsTheDistrict() {
    when(dao.find(OPENING, APP_ID)).thenReturn(app("DFT"));
    when(dao.attachments(APP_ID)).thenReturn(
        List.of(new Frpa108Dao.AttachmentRow(1L, APP_ID, "a.pdf", "d", "PDF", "u", 1L, "ABCDEF")));
    when(dao.applicationIds(OPENING)).thenReturn(List.of());
    when(mail.deleted(anyLong(), any(), any(), any())).thenReturn(List.of());

    Frpa108Views.View v = service.delete(OPENING, APP_ID, new Frpa108Views.DeleteRequest(3L, CHECK), USER);

    verify(dao).remove(APP_ID, 3L);
    verify(stored).deleteAfterCommit("ABCDEF");
    verify(mail).deleted(eq(OPENING), eq(KEYS), eq(1919L), any());
    assertThat(v.application()).isNull();
    assertThat(v.messages()).extracting(UiMessage::text).containsExactly("results.web.warning.delete.success");
  }

  @Test
  void saveActivityNeedsADraftApplicationAndRejectsDuplicates() {
    Frpa108Views.RegimeRequest r = new Frpa108Views.RegimeRequest(null, null, "PL", "", "", "BCT", "5", "100", "",
        CHECK);
    when(dao.find(OPENING, APP_ID)).thenReturn(app("SUB"));
    assertThatThrownBy(() -> service.saveRegime(OPENING, APP_ID, r, USER)).isInstanceOf(BusinessRuleException.class);

    when(dao.find(OPENING, APP_ID)).thenReturn(app("DFT"));
    when(dao.duplicateRegime(eq(APP_ID), isNull(), eq("PL"), eq(""), eq(""), any())).thenReturn(true);
    assertThatThrownBy(() -> service.saveRegime(OPENING, APP_ID, r, USER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.SilvReliefActivity"));

    when(dao.duplicateRegime(anyLong(), any(), any(), any(), any(), any())).thenReturn(false);
    service.saveRegime(OPENING, APP_ID, r, USER);
    verify(dao).insertRegime(eq(APP_ID), any(), eq(USER));
  }

  @Test
  void aRegimeOfAnotherApplicationCannotBeDeleted() {
    when(dao.find(OPENING, APP_ID)).thenReturn(app("DFT"));
    when(dao.regimes(APP_ID)).thenReturn(List.of());
    assertThatThrownBy(() -> service.deleteRegime(OPENING, APP_ID, 99L, new Frpa108Views.DeleteRequest(1L, CHECK),
        USER)).isInstanceOf(BusinessRuleException.class);
    verify(dao, never()).deleteRegime(anyLong(), anyLong(), anyLong());
  }

  @Test
  void preApproveIsForAPreviewUserOnASubmittedApplication() {
    when(dao.find(OPENING, APP_ID)).thenReturn(app("SUB"));
    when(access.isPreview()).thenReturn(false);
    assertThatThrownBy(() -> service.preApprove(OPENING, APP_ID, new Frpa108Views.PreApproveRequest("ok"), USER))
        .isInstanceOf(BusinessRuleException.class);

    when(access.isPreview()).thenReturn(true);
    service.preApprove(OPENING, APP_ID, new Frpa108Views.PreApproveRequest("ok"), USER);
    verify(preApproval).preApprove(PreviewKey.relief(APP_ID), "ok", USER);
  }

  @Test
  void getShowsTheApprovalButtonsAndPreviewVisibility() {
    when(dao.find(OPENING, APP_ID)).thenReturn(app("SUB"));
    when(access.isPreview()).thenReturn(true);
    Frpa108Views.View v = service.get(OPENING, APP_ID, null, USER);
    assertThat(v.buttons().save()).isFalse();
    assertThat(v.buttons().approve()).isFalse();
    assertThat(v.buttons().preApproveVisible()).isTrue();
    assertThat(v.numberOfApps()).isEqualTo(1);
  }

  @Test
  void getOfAnApplicationOfAnotherOpeningFails() {
    assertThatThrownBy(() -> service.get(OPENING, 99L, null, USER)).isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void anAmdOpeningShowsTheCurrentAmendmentAndItsSus() {
    when(dao.opening(OPENING)).thenReturn(new OpeningFacts("AMD", 1919L, 8L));
    when(dao.currentAmendmentNumber(OPENING)).thenReturn(4L);
    when(dao.applicationIds(OPENING)).thenReturn(List.of());
    when(dao.amendedSus(OPENING)).thenReturn(List.of(new Frpa108Dao.AmendedSuRow("A", 11L, "Y")));
    Frpa108Views.View v = service.get(OPENING, null, null, USER);
    assertThat(v.amendmentNumber()).isEqualTo(4L);
    assertThat(v.amendmentOpeningId()).isEqualTo(OPENING);
    assertThat(v.amendedSus()).extracting(Frpa108Views.AmendedSu::stockingStandardUnitId).containsExactly(11L);
    assertThat(v.buttons().submit()).isFalse();
  }
}
