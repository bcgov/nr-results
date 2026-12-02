package ca.bc.gov.nrs.results.api.opening.stocking.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.notification.MailOpenings;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.support.StaticMessageSource;

/** RESULTS310 service: GET mapping, the button server steps (Results310StockingStdsAction). */
class Ssu310ServiceTest {

  private final Ssu310Dao dao = mock(Ssu310Dao.class);
  private final ApprovedSuReader approved = mock(ApprovedSuReader.class);
  private final TombstoneService tombstones = mock(TombstoneService.class);
  private final OpeningWriteSupport writes = mock(OpeningWriteSupport.class);
  private final AuditService audit = mock(AuditService.class);
  private final WebadeActions webade = mock(WebadeActions.class);
  private final StaticMessageSource messages = new StaticMessageSource();
  private final Clock clock = Clock.fixed(LocalDateTime.of(2026, 11, 30, 10, 0).atZone(ZoneId.systemDefault())
      .toInstant(), ZoneId.systemDefault());
  private final Ssu310Service service =
      new Ssu310Service(dao, approved, tombstones, writes, audit, webade, messages, clock);

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final Ssu310ActionRequest REQ = new Ssu310ActionRequest(
      new TombstoneKeyCheck(42L, null, null), 7L);

  @BeforeEach
  void setUp() {
    messages.addMessage("results.web.warning.save.success", Locale.CANADA, "Save successful.");
  }

  private static Ssu310Dao.UnitRow unit(long id, String su, Long regime, String addl) {
    return new Ssu310Dao.UnitRow(id, su, new BigDecimal("12.50"), "2030-01-01", new BigDecimal("5"), "ICH", "mw",
        "2", null, "01", null, null, "Y", "Regime", addl, null, null, new BigDecimal("4"), new BigDecimal("12"),
        new BigDecimal("20"), 3L, 9L, 1L, regime, 0, 0, null, 0, null);
  }

  private void opening(String status) {
    when(dao.opening(42L)).thenReturn(Optional.of(new Ssu310Dao.OpeningRow(LocalDateTime.of(2010, 1, 1, 0, 0),
        "2010-01-01", "FTML", 7L, status, 3L)));
  }

  @Test
  void getRunsTheTombstoneViewCheckFirst() {
    when(tombstones.requireViewable(42L, USER)).thenThrow(new BusinessRuleException(
        ca.bc.gov.nrs.results.api.exception.RuleViolation.error("results.error.opening.licensee")));
    assertThatThrownBy(() -> service.get(42L, USER)).isInstanceOf(BusinessRuleException.class);
    verifyNoInteractions(dao);
  }

  @Test
  void getMapsTheCursorAsLegacyShowedIt() {
    opening("APP");
    when(dao.units(42L)).thenReturn(List.of(unit(100L, "A", null, null)));
    Ssu310Screen s = service.get(42L, USER);
    assertThat(s.openingStatusCode()).isEqualTo("APP");
    assertThat(s.openingRevisionCount()).isEqualTo(7L);
    assertThat(s.spatialRequiredInd()).isEqualTo("N");
    Ssu310Unit u = s.units().get(0);
    assertThat(u.netArea()).isEqualTo("12.5");
    assertThat(u.openingAmendmentNumber()).isEqualTo("3");
    assertThat(u.additionalStandardsYn()).isEqualTo("No");
    assertThat(u.attachmentsYn()).isEqualTo("N");
    assertThat(u.commentYn()).isEqualTo("N");
    assertThat(u.stdsRegimeIdDisplayOnly()).isEqualTo("N");
    assertThat(u.standardsRegimeId()).isEmpty();
    assertThat(u.fspLinks()).isEmpty();
    assertThat(u.bgcPhase()).isEmpty();
  }

  @Test
  void getAmendmentNumberIsBlankForAnAmendedOpening() {
    opening("AMD");
    when(dao.units(42L)).thenReturn(List.of(unit(100L, "A", null, null)));
    assertThat(service.get(42L, USER).units().get(0).openingAmendmentNumber()).isEmpty();
  }

  @Test
  void getAdditionalStandardsYesWhenTheRegimeHasThem() {
    opening("APP");
    when(dao.units(42L)).thenReturn(List.of(unit(100L, "A", null, "<b>more</b>")));
    Ssu310Unit u = service.get(42L, USER).units().get(0);
    assertThat(u.additionalStandardsYn()).isEqualTo("Yes");
    assertThat(u.additionalStandards()).isEqualTo("<b>more</b>");
  }

  @Test
  void getFspLinksCarryTheLatestApprovedAmendment() {
    opening("APP");
    when(webade.can("RESULTS_FSP_AMD_NUM")).thenReturn(true);
    when(dao.units(42L)).thenReturn(List.of(unit(100L, "A", 55L, null), unit(101L, "B", 55L, null)));
    when(dao.fspIds(55L)).thenReturn(List.of(7L, 9L));
    when(dao.fspAmendmentNumber(7L)).thenReturn(2L);
    when(dao.fspAmendmentNumber(9L)).thenReturn(null);
    Ssu310Unit u = service.get(42L, USER).units().get(0);
    assertThat(u.fspIdList()).isEqualTo("7,9");
    assertThat(u.fspLinks()).containsExactly(new Ssu310FspLink("7", "2"), new Ssu310FspLink("9", "0"));
    verify(dao).fspIds(55L); // once per regime
  }

  @Test
  void getFspLinksWithoutTheDbActionShowZero() {
    opening("APP");
    when(webade.can("RESULTS_FSP_AMD_NUM")).thenReturn(false);
    when(dao.units(42L)).thenReturn(List.of(unit(100L, "A", 55L, null)));
    when(dao.fspIds(55L)).thenReturn(List.of(7L));
    assertThat(service.get(42L, USER).units().get(0).fspLinks()).containsExactly(new Ssu310FspLink("7", "0"));
    verify(dao, never()).fspAmendmentNumber(anyLong());
  }

  @Test
  void getFlagsAnSuWhoseFgDueLateMonthHasStartedMatchedByLabel() {
    opening("APP");
    when(dao.units(42L)).thenReturn(List.of(unit(100L, "A", null, null), unit(101L, "B", null, null)));
    when(dao.fgDueLate(42L)).thenReturn(List.of(new String[] {"A", "2026-11"}, new String[] {"B", "2027-01"}));
    List<Ssu310Unit> u = service.get(42L, USER).units();
    assertThat(u.get(0).fgDueLatePassed()).isTrue();
    assertThat(u.get(1).fgDueLatePassed()).isFalse();
  }

  @Test
  void getSpatialRequiredUsesTheCategoryRule() {
    opening("APP");
    when(dao.spatialRequiredDate("FTML")).thenReturn(LocalDateTime.of(2007, 1, 1, 0, 0));
    when(dao.units(42L)).thenReturn(List.of());
    assertThat(service.get(42L, USER).spatialRequiredInd()).isEqualTo("Y");
  }

  @Test
  void layersAreOrderedByLayerTextDescendingWithSpeciesColumns() {
    when(dao.layers(42L, 100L)).thenReturn(List.of(
        new Ssu310Dao.LayerRow(1L, "1 - Mature", new BigDecimal("400"), null, null, null, null, null, null, null,
            null, null),
        new Ssu310Dao.LayerRow(2L, "I - Inventory Layer", new BigDecimal("1200"), new BigDecimal("700"), null,
            new BigDecimal("2.0"), null, null, null, null, new BigDecimal("150"), "CM"),
        new Ssu310Dao.LayerRow(3L, "4 - Regen", null, null, null, null, null, null, null, null, null, null)));
    when(dao.layerSpecies(100L)).thenReturn(Map.of(2L, List.of(
        new Ssu310Dao.LayerSpeciesRow(2L, "Y", "FD", new BigDecimal("1")),
        new Ssu310Dao.LayerSpeciesRow(2L, "N", "SX", new BigDecimal("0.5")),
        new Ssu310Dao.LayerSpeciesRow(2L, "Y", "PL", null))));
    List<Ssu310Layer> l = service.layers(42L, 100L, USER);
    assertThat(l).extracting(Ssu310Layer::layer).containsExactly("I - Inventory Layer", "4 - Regen", "1 - Mature");
    assertThat(l.get(0).preferredSpecies()).isEqualTo("FD/1,  PL/");
    assertThat(l.get(0).acceptableSpecies()).isEqualTo("SX/.5");
    assertThat(l.get(0).minHorizontalDistance()).isEqualTo("2");
    assertThat(l.get(0).htToComp()).isEqualTo("150CM");
    assertThat(l.get(1).preferredSpecies()).isEmpty();
    verify(tombstones).requireViewable(42L, USER);
  }

  @Test
  void changeModeNeedsAnApprovedOpening() {
    opening("APP");
    service.checkChangeMode(42L, Ssu310ChangeMode.CORRECTION, USER);
    verify(tombstones).requireViewable(42L, USER);
  }

  @ParameterizedTest
  @ValueSource(strings = {"AMD", "SUB", "RET"})
  void changeModeOnAnOpeningNotApprovedIsOpeningInAmdStatus(String status) {
    opening(status);
    assertThatThrownBy(() -> service.checkChangeMode(42L, Ssu310ChangeMode.VARIATION, USER))
        .isInstanceOf(BusinessRuleException.class)
        .extracting(e -> ((BusinessRuleException) e).getViolations().get(0).key())
        .isEqualTo("results.web.usr.database.record.openingInAmdStatus");
  }

  private void begin(String status) {
    when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, status, 7L, USER));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RET", "AMG", "FG", "DFT"})
  void amendmentInAnotherStatusIsStatusChanged(String status) {
    begin(status);
    assertThatThrownBy(() -> service.createAmendment(42L, REQ, USER))
        .extracting(e -> ((BusinessRuleException) e).getViolations().get(0).key())
        .isEqualTo("results.web.usr.database.opening.status.changed");
    verify(dao, never()).insertAmendmentHistory(anyLong(), any(Integer.class), anyString());
  }

  @ParameterizedTest
  @ValueSource(strings = {"AMD", "SUB"})
  void amendmentOfAnAmendedOpeningWritesNothing(String status) {
    begin(status);
    Ssu310ActionResult r = service.createAmendment(42L, REQ, USER);
    assertThat(r.written()).isFalse();
    assertThat(r.messages()).isEmpty();
    verifyNoInteractions(audit);
    verify(dao, never()).nextAmendmentNumber(anyLong());
  }

  @Test
  void amendmentOfAnApprovedOpeningCopiesTheStandardsInLegacyOrder() {
    begin("APP");
    when(dao.nextAmendmentNumber(42L)).thenReturn(4);
    when(dao.ssuIds(42L)).thenReturn(List.of(100L, 101L));
    ApprovedSu.Obligations nr = new ApprovedSu.Obligations("N", null, null, null, null, null, BigDecimal.ONE,
        BigDecimal.TEN, null);
    when(approved.obligations(42L)).thenReturn(Map.of(100L, nr));
    Ssu310ActionResult r = service.createAmendment(42L, REQ, USER);

    assertThat(r.written()).isTrue();
    assertThat(r.messages()).extracting(m -> m.text()).containsExactly("Save successful.");
    InOrder o = inOrder(dao, audit, writes);
    o.verify(writes).begin(eq(42L), eq(REQ.keyCheck()), eq(USER));
    o.verify(dao).nextAmendmentNumber(42L);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(ev.capture());
    o.verify(dao).insertAmendmentHistory(42L, 4, "IDIR\\JSMITH");
    o.verify(dao).insertSsuAmd(100L, nr);
    o.verify(dao).insertSsuAmd(eq(101L), any());
    o.verify(dao).copyEcologyLayersSpeciesToAmd(42L);
    o.verify(dao).openingToAmd(42L, "IDIR\\JSMITH");
    o.verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    assertThat(ev.getValue().actionCode()).isEqualTo("AMD");
    assertThat(ev.getValue().description()).isEqualTo("Opening Amended.");
    assertThat(ev.getValue().openingStatus()).isEqualTo("APP");
    assertThat(ev.getValue().amendmentNumber()).isEqualTo(4);
  }

  @Test
  void amendmentSuWithoutMilestonesGetsIndicatorY() {
    begin("APP");
    when(dao.nextAmendmentNumber(42L)).thenReturn(1);
    when(dao.ssuIds(42L)).thenReturn(List.of(100L));
    when(approved.obligations(42L)).thenReturn(Map.of());
    service.createAmendment(42L, REQ, USER);
    ArgumentCaptor<ApprovedSu.Obligations> ob = ArgumentCaptor.forClass(ApprovedSu.Obligations.class);
    verify(dao).insertSsuAmd(eq(100L), ob.capture());
    assertThat(ob.getValue().regenObligationInd()).isEqualTo("Y");
  }

  @ParameterizedTest
  @ValueSource(strings = {"APP", "SUB", "DFT", "RET", "AMG"})
  void submitNeedsAnAmendedOpening(String status) {
    begin(status);
    assertThatThrownBy(() -> service.submitAmendment(42L, REQ, USER))
        .extracting(e -> ((BusinessRuleException) e).getViolations().get(0).key())
        .isEqualTo("results.web.usr.database.opening.status.changed");
    verifyNoInteractions(audit);
  }

  @Test
  void submitStampsTheAmendmentThenTheOpening() {
    begin("AMD");
    when(dao.currentAmendmentNumber(42L)).thenReturn(4);
    when(dao.submitAmendmentHistory(42L, 4, "IDIR\\JSMITH")).thenReturn(1);
    when(dao.submitOpening(42L, 7L, "IDIR\\JSMITH")).thenReturn(1);
    Ssu310ActionResult r = service.submitAmendment(42L, REQ, USER);
    assertThat(r.written()).isTrue();
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    InOrder o = inOrder(dao, audit);
    o.verify(audit).startEvent(ev.capture());
    o.verify(dao).submitAmendmentHistory(42L, 4, "IDIR\\JSMITH");
    o.verify(dao).submitOpening(42L, 7L, "IDIR\\JSMITH");
    o.verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    assertThat(ev.getValue().actionCode()).isEqualTo("SUB");
    assertThat(ev.getValue().description()).isEqualTo("Opening is submitted for review.");
    assertThat(ev.getValue().amendmentNumber()).isEqualTo(4);
    assertThat(ev.getValue().openingStatus()).isNull();
  }

  @Test
  void submitWithoutAnAmendmentRowIsRecordModifiedOnTheHistoryTable() {
    begin("AMD");
    when(dao.currentAmendmentNumber(42L)).thenReturn(null);
    when(dao.submitAmendmentHistory(42L, null, "IDIR\\JSMITH")).thenReturn(0);
    assertThatThrownBy(() -> service.submitAmendment(42L, REQ, USER))
        .extracting(e -> ((BusinessRuleException) e).getViolations().get(0).args())
        .isEqualTo(List.of("RESULTS_201_INBOX_SRCH", "SUBMIT_AMENDMENT", "OPENING_AMENDMENT_HISTORY"));
    verify(dao, never()).submitOpening(anyLong(), anyLong(), anyString());
  }

  @Test
  void submitWithAStaleRevisionIsRecordModifiedOnOpening() {
    begin("AMD");
    when(dao.currentAmendmentNumber(42L)).thenReturn(4);
    when(dao.submitAmendmentHistory(42L, 4, "IDIR\\JSMITH")).thenReturn(1);
    when(dao.submitOpening(42L, 7L, "IDIR\\JSMITH")).thenReturn(0);
    assertThatThrownBy(() -> service.submitAmendment(42L, REQ, USER))
        .extracting(e -> ((BusinessRuleException) e).getViolations().get(0).args())
        .isEqualTo(List.of("RESULTS_201_INBOX_SRCH", "SUBMIT_AMENDMENT", "OPENING"));
  }

  @Test
  void submitQueuesTheDistrictThenTheUserEmailBeforeSaveSuccessful() {
    MailNotifier mail = mock(MailNotifier.class);
    Ssu310Service withMail = new Ssu310Service(dao, approved, tombstones, writes, audit, webade, messages, clock, mail);
    begin("AMD");
    when(dao.currentAmendmentNumber(42L)).thenReturn(4);
    when(dao.submitAmendmentHistory(42L, 4, "IDIR\\JSMITH")).thenReturn(1);
    when(dao.submitOpening(42L, 7L, "IDIR\\JSMITH")).thenReturn(1);
    when(audit.startEvent(any())).thenReturn(new AuditContext(555L, 42L, null, 4, "AMD", null, "IDIR\\JSMITH"));
    when(mail.openingFacts(42L)).thenReturn(new MailOpenings.OpeningMailFacts(42L, 1817L, "A12345", "", "7"));
    when(mail.today()).thenReturn("2026-11-30");
    when(mail.openingHistoryLink(42L)).thenReturn("https://r/event-tracking/history?type=O&openingId=42");
    when(mail.toDistrict(eq(1817L), eq("districtAmendSubmitEmail"), any()))
        .thenReturn(List.of(UiMessage.info("no district")));
    when(mail.toUser(eq("IDIR\\JSMITH"), eq("licenseeAmendSubmitEmail"), any(), eq(555L))).thenReturn(List.of());

    Ssu310ActionResult r = withMail.submitAmendment(42L, REQ, USER);

    assertThat(r.messages()).extracting(UiMessage::text)
        .containsExactly("no district", "Save successful.");
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, String>> v = ArgumentCaptor.forClass(Map.class);
    InOrder o = inOrder(mail);
    o.verify(mail).toDistrict(eq(1817L), eq("districtAmendSubmitEmail"), v.capture());
    o.verify(mail).toUser(eq("IDIR\\JSMITH"), eq("licenseeAmendSubmitEmail"), eq(v.getValue()), eq(555L));
    assertThat(v.getValue()).containsEntry("OPENING_ID", "42").containsEntry("OPENING_STATUS", "SUB")
        .containsEntry("SUBMITTER", "IDIR\\JSMITH").containsEntry("SUBMISSION_DATE", "2026-11-30")
        .containsEntry("LICENSE", "A12345").containsEntry("CUTTING-PERMIT", "").containsEntry("BLOCK", "7")
        .containsEntry("LINK", "https://r/event-tracking/history?type=O&openingId=42");
  }

  @Test
  void aFailedSubmitSendsNoEmail() {
    MailNotifier mail = mock(MailNotifier.class);
    Ssu310Service withMail = new Ssu310Service(dao, approved, tombstones, writes, audit, webade, messages, clock, mail);
    begin("AMD");
    when(dao.currentAmendmentNumber(42L)).thenReturn(4);
    when(dao.submitAmendmentHistory(42L, 4, "IDIR\\JSMITH")).thenReturn(0);
    assertThatThrownBy(() -> withMail.submitAmendment(42L, REQ, USER)).isInstanceOf(BusinessRuleException.class);
    verifyNoInteractions(mail);
  }
}
