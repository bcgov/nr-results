package ca.bc.gov.nrs.results.api.opening.relief;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppRow;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppValues;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.OpeningFacts;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.RegimeRow;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** RESULTS_108_FRPA_APP.approve / REJECT (ReliefApprover) with mocked tables. */
class ReliefApprovalTest {

  static final UserContext USER = new UserContext("IDIR\\APPR", "RESULTS_APPROVAL", true, 10L, "D", "", "");
  static final long OPENING = 42L;
  static final long APP_ID = 7L;

  Frpa108Dao dao = mock(Frpa108Dao.class);
  ReliefAccess access = mock(ReliefAccess.class);
  ResultsAccessGuard guard = mock(ResultsAccessGuard.class);
  AuditService audit = mock(AuditService.class);
  AtuDao atuDao = mock(AtuDao.class);
  AtuValidator validator = mock(AtuValidator.class);
  AtuStore store = mock(AtuStore.class);
  ReliefAmendmentWorkflow workflow = mock(ReliefAmendmentWorkflow.class);
  ReliefMail mail = mock(ReliefMail.class);
  TombstoneService tombstones = mock(TombstoneService.class);
  ReliefApproval approval;

  static AppRow app(String status, Long amdNo, String reliefInd) {
    return new AppRow(APP_ID, 1, status, "", 900L, OPENING, "DN", "", "Fire", "", "", "", "2020-01-01", "2020-02-01",
        "12.0", null, "2019-01-01", "2021-01-01", amdNo == null ? null : OPENING, amdNo, reliefInd, "Y", "N", "N",
        "N", "Y", "2026-11-01", "BCEID\\LIC", "", "", "", 3L);
  }

  static RegimeRow regime(String base, String tech, String updateUser) {
    return new RegimeRow(1L, APP_ID, base, tech, "", "BCT", "", "", "", "", new BigDecimal("5.0"),
        new BigDecimal("1000"), "LIC-1", "BCEID\\LIC", updateUser, 1L, "");
  }

  @SuppressWarnings("unchecked")
  @BeforeEach
  void setUp() {
    ObjectProvider<ReliefAmendmentWorkflow> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(workflow);
    approval = new ReliefApproval(dao, access, guard, audit, atuDao, validator, store, provider, mail, tombstones,
        Clock.fixed(Instant.parse("2026-11-30T18:00:00Z"), ZoneId.of("America/Vancouver")));
    when(access.mayApprove()).thenReturn(true);
    when(access.mayNotApprove()).thenReturn(true);
    when(dao.lockRevision(APP_ID)).thenReturn(3L);
    when(dao.opening(OPENING)).thenReturn(new OpeningFacts("APP", 1919L, 8L));
    when(audit.startEvent(any())).thenReturn(new AuditContext(555L, OPENING, null, null, "APP", null, "IDIR\\APPR"));
    Tombstone t = mock(Tombstone.class);
    when(t.keys()).thenReturn(TombstoneKeys.ofOpeningId(OPENING));
    when(tombstones.get(eq(OPENING), any())).thenReturn(t);
    when(validator.validate(any())).thenReturn(List.of());
    when(mail.decision(anyLong(), any(), any(), any(), anyString(), any())).thenReturn(List.of());
  }

  @Test
  void approvesASubmittedApplicationAndCopiesItsRegimesAsPlannedActivities() {
    when(dao.find(APP_ID)).thenReturn(app("SUB", null, "N"));
    when(dao.regimes(APP_ID)).thenReturn(List.of(regime("PL", "PL", "BCEID\\LIC")));
    when(atuDao.unitOfMeasure("PL", "PL", null)).thenReturn(null);

    ApprovalOutcome out = approval.approve(APP_ID, USER);

    assertThat(out.messages()).extracting(RuleViolation::key).containsExactly("results.web.warning.save.success");
    verify(guard).assertCanUpdateOpening(OPENING, USER);
    verify(dao).deletePreview(APP_ID);
    ArgumentCaptor<AppValues> v = ArgumentCaptor.forClass(AppValues.class);
    verify(dao).update(eq(APP_ID), eq(3L), v.capture(), eq(USER));
    assertThat(v.getValue().statusCode()).isEqualTo("APP");
    assertThat(v.getValue().approvedDate()).isEqualTo("2026-11-30");
    assertThat(v.getValue().approvedByUserid()).isEqualTo("IDIR\\APPR");
    assertThat(v.getValue().submittedByUserid()).isEqualTo("BCEID\\LIC");

    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("APP");
    assertThat(ev.getValue().description()).isEqualTo("Opening has been modified.");

    ArgumentCaptor<AtuDraft> d = ArgumentCaptor.forClass(AtuDraft.class);
    ArgumentCaptor<UserContext> who = ArgumentCaptor.forClass(UserContext.class);
    verify(store).add(d.capture(), who.capture());
    assertThat(d.getValue().value(AtuColumn.RESULTS_IND)).isEqualTo("N");
    assertThat(d.getValue().value(AtuColumn.ORG_UNIT_NO)).isEqualTo(1919L);
    assertThat(d.getValue().value(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE)).isEqualTo("HA");
    assertThat(d.getValue().pa(AtuPa.COMPLETION_DATE)).isEqualTo(LocalDate.of(2026, 11, 30));
    assertThat(d.getValue().pa(AtuPa.TREATMENT_COST)).isEqualTo(new BigDecimal("1000"));
    assertThat(who.getValue().userId()).isEqualTo("BCEID\\LIC");
    verify(mail).decision(eq(OPENING), any(), eq(1919L), any(), eq("Approved"), eq(555L));
    verify(workflow, never()).approveAmendment(anyLong(), anyLong(), any());
  }

  @Test
  void approvesThePendingAmendmentWhenNoOtherApplicationIsSubmitted() {
    when(dao.find(APP_ID)).thenReturn(app("SUB", null, "Y"));
    when(dao.opening(OPENING)).thenReturn(new OpeningFacts("SUB", 1919L, 8L));
    when(dao.currentAmendmentNumber(OPENING)).thenReturn(4L);
    when(dao.regimes(APP_ID)).thenReturn(List.of());
    when(dao.submittedCount(OPENING)).thenReturn(0L);

    approval.approve(APP_ID, USER);

    ArgumentCaptor<AppValues> v = ArgumentCaptor.forClass(AppValues.class);
    verify(dao).update(eq(APP_ID), eq(3L), v.capture(), eq(USER));
    assertThat(v.getValue().openingAmendmentNumber()).isEqualTo(4L);
    assertThat(v.getValue().amendmentOpeningId()).isEqualTo(OPENING);
    verify(workflow).approveAmendment(OPENING, 8L, USER);
  }

  @Test
  void keepsTheAmendmentPendingWhileAnotherApplicationIsSubmitted() {
    when(dao.find(APP_ID)).thenReturn(app("SUB", 4L, "N"));
    when(dao.opening(OPENING)).thenReturn(new OpeningFacts("SUB", 1919L, 8L));
    when(dao.submittedCount(OPENING)).thenReturn(1L);
    approval.approve(APP_ID, USER);
    verify(workflow, never()).approveAmendment(anyLong(), anyLong(), any());
  }

  @Test
  void activityErrorsOfAllRegimesRollTheApprovalBack() {
    when(dao.find(APP_ID)).thenReturn(app("SUB", null, "N"));
    when(dao.regimes(APP_ID)).thenReturn(List.of(regime("PL", "", "U1"), regime("SP", "", "U2")));
    when(validator.validate(any())).thenReturn(List.of(RuleViolation.error("results.web.usr.database.record.BaseFund")));
    assertThatThrownBy(() -> approval.approve(APP_ID, USER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations()).hasSize(2));
    verify(store, never()).add(any(), any());
  }

  @Test
  void onlyASubmittedApplicationCanBeApproved() {
    when(dao.find(APP_ID)).thenReturn(app("DFT", null, "N"));
    assertThatThrownBy(() -> approval.approve(APP_ID, USER))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(e.getViolations().get(0).key()).isEqualTo("results.web.usr.database.record.modified2"));
    verify(dao, never()).update(anyLong(), anyLong(), any(), any());
  }

  @Test
  void aUserWithoutTheApproveActionIsRefused() {
    when(access.mayApprove()).thenReturn(false);
    when(access.can(anyString())).thenReturn(false);
    assertThatThrownBy(() -> approval.approve(APP_ID, USER))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(e.getViolations().get(0).key()).isEqualTo("results.error.forbidden"));
  }

  @Test
  void theScreenApprovalChecksTheRevision() {
    when(dao.find(APP_ID)).thenReturn(app("SUB", null, "N"));
    assertThatThrownBy(() -> approval.approveFromScreen(APP_ID, 2L, USER))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(e.getViolations().get(0).key()).isEqualTo("results.web.usr.database.record.modified"));
  }

  @Test
  void aDuplicateDisturbanceApplicationIsRefused() {
    when(dao.find(APP_ID)).thenReturn(app("SUB", null, "N"));
    when(dao.duplicateApplication(APP_ID, 900L, OPENING)).thenReturn(true);
    assertThatThrownBy(() -> approval.approve(APP_ID, USER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.SilvReliefApp"));
  }

  @Test
  void eMailWarningsTravelAsResolvedMessages() {
    when(dao.find(APP_ID)).thenReturn(app("SUB", null, "N"));
    when(mail.decision(anyLong(), any(), any(), any(), anyString(), any()))
        .thenReturn(List.of(UiMessage.info("The district X does not have an email address defined.")));
    ApprovalOutcome out = approval.approve(APP_ID, USER);
    assertThat(out.messages()).hasSize(2);
    assertThat(out.messages().get(1).key()).isEqualTo("results.relief.message");
    assertThat(out.messages().get(1).args()).containsExactly("The district X does not have an email address defined.");
  }

  @Test
  void inboxRejectReturnsTheOutcome() {
    when(dao.find(APP_ID)).thenReturn(app("SUB", null, "N"));
    ApprovalOutcome out = approval.reject(APP_ID, "No", USER);
    assertThat(out.messages()).extracting(RuleViolation::key).containsExactly("results.web.warning.save.success");
    verify(dao).update(eq(APP_ID), eq(3L), any(), eq(USER));
    assertThatThrownBy(() -> approval.reject(APP_ID, "", USER)).isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void notApproveNeedsACommentAndSavesDraftWithIt() {
    assertThatThrownBy(() -> approval.notApprove(APP_ID, 3L, "", USER)).isInstanceOf(BusinessRuleException.class);
    when(dao.find(APP_ID)).thenReturn(app("SUB", null, "N"));
    approval.notApprove(APP_ID, 3L, "Missing plan", USER);
    ArgumentCaptor<AppValues> v = ArgumentCaptor.forClass(AppValues.class);
    verify(dao).deletePreview(APP_ID);
    verify(dao).update(eq(APP_ID), eq(3L), v.capture(), eq(USER));
    assertThat(v.getValue().statusCode()).isEqualTo("DFT");
    assertThat(v.getValue().rejectComment()).isEqualTo("Missing plan");
    assertThat(v.getValue().submittedByUserid()).isEqualTo("BCEID\\LIC");
    verify(mail).decision(eq(OPENING), any(), eq(1919L), any(), eq("Rejected"), isNull());
    verify(audit, never()).startEvent(any());
  }
}
