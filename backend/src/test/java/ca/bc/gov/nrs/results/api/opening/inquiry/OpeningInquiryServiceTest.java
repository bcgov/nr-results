package ca.bc.gov.nrs.results.api.opening.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.notification.MailOpenings;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.MessageSource;
import org.springframework.security.access.AccessDeniedException;

/** RESULTS_301_OPENING_INQUIRY SAVE/CHANGE and CHANGE_STATUS, the 301 button rules, and GET helpers. */
class OpeningInquiryServiceTest {

  static final UserContext UPDATE = new UserContext("IDIR\\U", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  static final UserContext APPROVAL = new UserContext("IDIR\\A", "RESULTS_APPROVAL", true, 1817L, "D", "", "");
  static final UserContext ADMIN = new UserContext("IDIR\\S", "RESULTS_SYSTEM_ADMIN", true, null, "H", "", "");

  OpeningInquiryDao dao;
  OpeningWriteSupport writes;
  AuditService audit;
  OpeningCategoryMilestones milestones;
  ExhibitAGeometry exhibitA;
  OpeningInquiryService service;

  static OpeningInquiryDao.Header header(String category, String spExempt) {
    return new OpeningInquiryDao.Header(" 92A", "007", "1.2", "  12", "", spExempt, category, "", "", "", "", "",
        "", "", "1817", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "7", "10", "IDIR\\X", "", 3L, "",
        "", "");
  }

  static OpeningInquirySaveRequest request(String gross, String status, String spExempt, String include) {
    TombstoneKeys keys = TombstoneKeys.ofOpeningId(42L);
    return new OpeningInquirySaveRequest(new TombstoneKeyCheck(42L, keys, keys), 3L, " 92A", "007", "1.2", "  12",
        "LIC", spExempt, status, "FTML", "", "", "", "", "", "", "", "", "", "", "7", gross, include);
  }

  @BeforeEach
  void setUp() {
    dao = mock(OpeningInquiryDao.class);
    writes = mock(OpeningWriteSupport.class);
    audit = mock(AuditService.class);
    milestones = mock(OpeningCategoryMilestones.class);
    exhibitA = mock(ExhibitAGeometry.class);
    CodeListService codes = mock(CodeListService.class);
    when(codes.list(anyString())).thenReturn(List.of());
    MessageSource messages = mock(MessageSource.class);
    when(messages.getMessage(anyString(), any(), anyString(), any())).thenAnswer(i -> i.getArgument(0));
    service = new OpeningInquiryService(dao, mock(TombstoneService.class), writes, audit, milestones, exhibitA, codes,
        messages, Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneId.of("UTC")));

    when(dao.header(42L)).thenReturn(header("FTML", ""));
    when(dao.tsb(42L)).thenReturn(new OpeningInquiryDao.Tsb("", null, "Y"));
    when(dao.narArea(42L)).thenReturn(BigDecimal.ZERO);
    when(dao.openingIdFromMapsheet(any())).thenReturn(null);
    when(dao.adminDistrictNo(42L)).thenReturn(null);
    when(dao.maxAuditEventId(42L)).thenReturn(null);
    when(dao.milestoneGroups(42L)).thenReturn(List.of());
    when(dao.maps(42L)).thenReturn(List.of());
    when(writes.begin(eq(42L), any(), any())).thenReturn(new OpeningWriteSupport.OpeningWriteContext(42L, "APP", 3L,
        UPDATE));
    when(writes.lockRow(anyString(), anyString(), any())).thenReturn(Map.of("OPENING_ID", 42L));
  }

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  @Test
  void saveRunsTheWritesInLegacyOrderAndReturnsSaveSuccessful() {
    OpeningInquiry out = service.save(42L, request("10", "APP", "", "N"), UPDATE);

    InOrder o = inOrder(writes, audit, dao, milestones);
    o.verify(writes).begin(eq(42L), any(), eq(UPDATE));
    o.verify(audit).startEvent(any());
    o.verify(dao).updateHeader(eq(42L), eq(3L), any(), eq(UPDATE));
    o.verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    o.verify(milestones).recalculate(42L, UPDATE);
    o.verify(dao).setCboaGrossArea(42L, new BigDecimal("10"));
    o.verify(dao).updateCutBlockSpExempt(eq(42L), any(), eq(UPDATE));
    verify(exhibitA, never()).createOpeningGeometry(anyLong(), any());
    assertThat(out.messages()).extracting(m -> m.text()).containsExactly(OpeningInquiryService.SAVE_SUCCESS);
  }

  @Test
  void theUpdEventPassesApprovedEvenForAnFgOpening() {
    service.save(42L, request("10", "APP", "", "N"), UPDATE);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("UPD");
    assertThat(ev.getValue().description()).isEqualTo("Opening/Tenure Online Entry");
    assertThat(ev.getValue().openingStatus()).isEqualTo("APP");
  }

  @Test
  void formValidationRunsBeforeTheKeyChangedTest() {
    assertThatThrownBy(() -> service.save(42L, request("", "APP", "", "N"), UPDATE))
        .satisfies(e -> assertThat(keys(e)).containsExactly("sil.error.usr.required"));
    verify(writes, never()).begin(anyLong(), any(), any());
  }

  @Test
  void retiredOrAmalgamatedOpeningsCannotBeSaved() {
    when(writes.begin(eq(42L), any(), any())).thenReturn(new OpeningWriteSupport.OpeningWriteContext(42L, "AMG", 3L,
        UPDATE));
    assertThatThrownBy(() -> service.save(42L, request("10", "APP", "", "N"), UPDATE))
        .satisfies(e -> assertThat(keys(e)).containsExactly(OpeningWriteSupport.STATUS_CHANGED));
    verify(dao, never()).updateHeader(anyLong(), anyLong(), any(), any());
  }

  @Test
  void changeRulesAreReportedTogetherAndNothingIsWritten() {
    when(dao.hasBlankCboaRow(42L)).thenReturn(true);
    when(dao.isSitePlanCategory("FTML")).thenReturn(true);
    when(dao.sumSsuNetArea(42L)).thenReturn(new BigDecimal("2000"));
    when(dao.exhibitAArea(42L)).thenReturn(new BigDecimal("1"));
    when(dao.openingIdFromMapsheet(any())).thenReturn(99L);
    assertThatThrownBy(() -> service.save(42L, request("1500", "APP", "", "N"), UPDATE))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.open.category.code",
            "results.web.usr.database.gross.area.lessthan", "results.web.usr.database.gross.area.tolerance",
            "results.web.usr.database.record.DupOpening"));
    verify(dao, never()).updateHeader(anyLong(), anyLong(), any(), any());
  }

  @Test
  void theSameOpeningNumberIsNotADuplicate() {
    when(dao.openingIdFromMapsheet(any())).thenReturn(42L);
    service.save(42L, request("10", "APP", "", "N"), UPDATE);
    verify(dao).updateHeader(eq(42L), eq(3L), any(), any());
  }

  @Test
  void aStaleRevisionRollsBackAsRecordModified() {
    doThrow(new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.modified",
        "results_301_opening_inquiry", "CHANGE", "OPENING")))
        .when(dao).updateHeader(anyLong(), anyLong(), any(), any());
    assertThatThrownBy(() -> service.save(42L, request("10", "APP", "", "N"), UPDATE))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified"));
    verify(milestones, never()).recalculate(anyLong(), any());
  }

  @Test
  void moreThanOneCutBlockUpdatedIsAnError() {
    when(dao.updateCutBlockSpExempt(anyLong(), any(), any())).thenReturn(2);
    assertThatThrownBy(() -> service.save(42L, request("10", "APP", "", "N"), UPDATE))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_301_OPENING_INQUIRY", "CHANGE", "CUT_BLOCK_OPEN_ADMIN"));
  }

  @Test
  void statusChangeNeedsApprovalAndNoNetArea() {
    ArgumentCaptor<OpeningInquiryDao.HeaderUpdate> u = ArgumentCaptor.forClass(OpeningInquiryDao.HeaderUpdate.class);
    service.save(42L, request("10", "FG", "", "N"), UPDATE);
    service.save(42L, request("10", "FG", "", "N"), APPROVAL);
    verify(dao, org.mockito.Mockito.times(2)).updateHeader(anyLong(), anyLong(), u.capture(), any());
    assertThat(u.getAllValues()).extracting(OpeningInquiryDao.HeaderUpdate::openingStatusCode)
        .containsExactly("APP", "FG");
    assertThat(OpeningInquiryService.statusEnabled(APPROVAL, "APP", new BigDecimal("0.04"))).isTrue();
    assertThat(OpeningInquiryService.statusEnabled(APPROVAL, "APP", new BigDecimal("0.05"))).isFalse();
    assertThat(OpeningInquiryService.statusEnabled(ADMIN, "AMD", BigDecimal.ZERO)).isFalse();
  }

  @Test
  void spExemptIsOnlyTakenFromASystemAdmin() {
    when(dao.header(42L)).thenReturn(header("FTML", "N"));
    TombstoneKeys keys = new TombstoneKeys("", "", "", "", "", "", "", "42", "", "", "", "", "B1");
    OpeningInquirySaveRequest base = request("10", "APP", "Y", "N");
    OpeningInquirySaveRequest withBlock = new OpeningInquirySaveRequest(new TombstoneKeyCheck(42L, keys, keys),
        base.revisionCount(), base.openingNumber1(), base.openingNumber2(), base.openingNumber3(),
        base.openingNumber4(), base.licenseeOpeningId(), "Y", "APP", "FTML", "", "", "", "", "", "", "", "", "", "",
        "7", "10", "N");
    service.save(42L, withBlock, UPDATE);
    service.save(42L, withBlock, ADMIN);
    verify(dao).updateCutBlockSpExempt(42L, "N", UPDATE);
    verify(dao).updateCutBlockSpExempt(42L, "Y", ADMIN);
  }

  @Test
  void exhibitAOnlyForAWoodlotCategoryAndThenTheMessage() {
    service.save(42L, request("10", "APP", "", "Y"), UPDATE);
    verify(exhibitA, never()).createOpeningGeometry(anyLong(), any());

    when(dao.header(42L)).thenReturn(header("FTWL", ""));
    OpeningInquirySaveRequest r = request("10", "APP", "", "Y");
    OpeningInquiry out = service.save(42L, new OpeningInquirySaveRequest(r.keyCheck(), r.revisionCount(),
        r.openingNumber1(), r.openingNumber2(), r.openingNumber3(), r.openingNumber4(), r.licenseeOpeningId(), "",
        "APP", "FTWL", "", "", "", "", "", "", "", "", "", "", "7", "10", "Y"), UPDATE);
    verify(exhibitA).createOpeningGeometry(42L, UPDATE);
    assertThat(out.messages()).extracting(m -> m.text())
        .containsExactly(OpeningInquiryService.SAVE_SUCCESS);
  }

  // ---- Retire ----

  @Test
  void retireWritesTheRetEventThenTheLockedStatus() {
    when(dao.adminDistrictNo(42L)).thenReturn(1817L);
    service.retire(42L, new RetireRequest(null, 3L), APPROVAL);
    InOrder o = inOrder(audit, dao);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(ev.capture());
    o.verify(dao).maxAuditEventId(42L);
    o.verify(dao).updateStatus(42L, 3L, "RET", APPROVAL);
    o.verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    assertThat(ev.getValue().actionCode()).isEqualTo("RET");
    assertThat(ev.getValue().description()).isEqualTo("Opening status is set to Retired.");
    assertThat(ev.getValue().openingStatus()).isNull(); // read from OPENING
  }

  @Test
  void retireQueuesTheHqThenTheUserEmailAfterSaveSuccessful() {
    MailNotifier mail = mock(MailNotifier.class);
    MessageSource messages = mock(MessageSource.class);
    when(messages.getMessage(anyString(), any(), anyString(), any())).thenAnswer(i -> i.getArgument(0));
    OpeningInquiryService withMail = new OpeningInquiryService(dao, mock(TombstoneService.class), writes, audit,
        milestones, exhibitA, mock(CodeListService.class), messages, Clock.systemUTC(), mail);
    when(dao.adminDistrictNo(42L)).thenReturn(1817L);
    when(dao.maxAuditEventId(42L)).thenReturn(777L);
    when(mail.openingFacts(42L)).thenReturn(new MailOpenings.OpeningMailFacts(42L, 1817L, "A12345", "1", "B7"));
    when(mail.today()).thenReturn("2026-11-30");
    when(mail.toHq(eq("hqOpeningRemovalEmail"), any())).thenReturn(List.of(UiMessage.info("no hq")));
    when(mail.toUser(eq(APPROVAL.userId()), eq("licenseeOpeningRemovalEmail"), any(), eq(777L)))
        .thenReturn(List.of(UiMessage.info("no user")));

    OpeningInquiry out = withMail.retire(42L, new RetireRequest(null, 3L), APPROVAL);

    assertThat(out.messages()).extracting(UiMessage::text)
        .containsExactly("results.web.warning.save.success", "no hq", "no user");
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, String>> v = ArgumentCaptor.forClass(Map.class);
    InOrder o = inOrder(dao, mail);
    o.verify(dao).updateStatus(42L, 3L, "RET", APPROVAL);
    o.verify(mail).toHq(eq("hqOpeningRemovalEmail"), v.capture());
    o.verify(mail).toUser(eq(APPROVAL.userId()), eq("licenseeOpeningRemovalEmail"), eq(v.getValue()), eq(777L));
    assertThat(v.getValue()).containsEntry("OPENING_ID", "42").containsEntry("SUBMITTER", APPROVAL.userId())
        .containsEntry("DATE", "2026-11-30").containsEntry("LICENSE", "A12345")
        .containsEntry("CUTTING-PERMIT", "1").containsEntry("BLOCK", "B7");
  }

  @Test
  void retireButtonRules() {
    assertThat(OpeningInquiryService.retireAllowed(ADMIN, 9L)).isTrue();
    assertThat(OpeningInquiryService.retireAllowed(APPROVAL, 1817L)).isTrue();
    assertThat(OpeningInquiryService.retireAllowed(APPROVAL, 9L)).isFalse();
    assertThat(OpeningInquiryService.retireAllowed(UPDATE, 1817L)).isFalse();

    when(dao.adminDistrictNo(42L)).thenReturn(9L);
    assertThatThrownBy(() -> service.retire(42L, new RetireRequest(null, 3L), APPROVAL))
        .isInstanceOf(AccessDeniedException.class);
    for (String s : List.of("RMD", "RET", "SUB", "AMG")) {
      when(writes.begin(eq(42L), any(), any())).thenReturn(new OpeningWriteSupport.OpeningWriteContext(42L, s, 3L,
          ADMIN));
      assertThatThrownBy(() -> service.retire(42L, new RetireRequest(null, 3L), ADMIN))
          .satisfies(e -> assertThat(keys(e)).containsExactly(OpeningWriteSupport.STATUS_CHANGED));
    }
    verify(dao, never()).updateStatus(anyLong(), anyLong(), anyString(), any());
  }

  // ---- GET helpers ----

  @Test
  void milestoneInformationDeclaresOnlyWhenEverySuIsDeclared() {
    OpeningInquiry.Milestones m = OpeningInquiryService.milestoneInformation(List.of(
        new OpeningInquiryDao.MilestoneGroup("PH", 2, 2, "2020-01-01", null, null, null),
        new OpeningInquiryDao.MilestoneGroup("RG", 1, 2, "2021-01-01", "2025-06", "5", null),
        new OpeningInquiryDao.MilestoneGroup("FG", 2, 2, "2022-01-01", "2030-06", "15", "Y")));
    assertThat(m).isEqualTo(new OpeningInquiry.Milestones("Y", "2020-01-01", "2025-06", "N", "", "5", "2030-06", "Y",
        "2022-01-01", "15", "Y"));
    assertThat(OpeningInquiryService.milestoneInformation(List.of()).extentFeasibleDeclaredInd()).isEqualTo("N");
  }

  @Test
  void bcTimberSalesNeedsFtsbfAndAnFtaHit() {
    assertThat(OpeningInquiryDao.bcTimberSales(true, List.of(), List.of("TCH"), List.of("TBA"))).isEqualTo("TCH");
    assertThat(OpeningInquiryDao.bcTimberSales(false, List.of("TCH"), List.of(), List.of())).isNull();
    assertThat(OpeningInquiryDao.bcTimberSales(true, List.of(), List.of(), List.of())).isNull();
  }

  @Test
  void summaryReportCarriesOpeningAndDistrict() {
    when(dao.adminDistrictNo(42L)).thenReturn(1817L);
    assertThat(service.summaryReportParameters(42L, UPDATE))
        .containsExactly(java.util.Map.entry("p_opening_id", "42"), java.util.Map.entry("p_dist_num", "1817"));
  }
}
