package ca.bc.gov.nrs.results.api.opening.add;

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
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.inquiry.ExhibitAGeometry;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.opening.tenure.TenureValidation;
import ca.bc.gov.nrs.results.api.opening.tenure.TenureValues;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.MessageSource;

/** RESULTS302: form formats/validators and RESULTS_302_ADD_OPENING.SAVE. */
class AddOpeningServiceTest {

  static final UserContext USER = new UserContext("IDIR\\U", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

  AddOpeningDao dao;
  TenureValidation tenure;
  CboaMaintenance cboa;
  ExhibitAGeometry exhibitA;
  AuditService audit;
  AddOpeningService service;

  static AddOpeningRequest req(String ff, String cb, String gross, String max, String include) {
    return new AddOpeningRequest("1817", "FTML", "92A", "7", "1.2", "12", "Creek", ff, "", cb, max, gross,
        "2020-05-01", "", "", "FDI", "", "", "", "", "", include);
  }

  @BeforeEach
  void setUp() {
    dao = mock(AddOpeningDao.class);
    tenure = mock(TenureValidation.class);
    cboa = mock(CboaMaintenance.class);
    exhibitA = mock(ExhibitAGeometry.class);
    audit = mock(AuditService.class);
    CodeListService codes = mock(CodeListService.class);
    when(codes.list(anyString())).thenReturn(List.of());
    MessageSource messages = mock(MessageSource.class);
    when(messages.getMessage(anyString(), any(), anyString(), any())).thenAnswer(i -> i.getArgument(0));
    service = new AddOpeningService(dao, tenure, cboa, exhibitA, audit, codes, messages,
        Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneId.of("UTC")));
    when(dao.nextOpeningId()).thenReturn(5000L);
    when(dao.openingIdFromMapsheet(any())).thenReturn(null);
    when(tenure.validate(any(), any(), any())).thenAnswer(i -> new TenureValidation.Result(List.of(),
        new TenureValues("A1", " ", "B1", "TM1")));
  }

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  @Test
  void formatsUpperCasesAndDefaultsBeforeValidating() {
    AddOpeningRequest f = AddOpeningForm.forceFormats(req("a1", "b1", "10", "", "N"));
    assertThat(f.forestFileId()).isEqualTo("A1");
    assertThat(f.cutBlockId()).isEqualTo("B1");
    assertThat(f.maxAllowPermntAccessPct()).isEqualTo("7");
    assertThat(f.openingNumber1()).isEqualTo(" 92A");
    assertThat(f.prevTreeSpp1Code()).isEqualTo("FDI");
    assertThat(f.prevTreeSpp2Code()).isEmpty();
  }

  @Test
  void validatorsInRegistrationOrderWithTheGrossChain() {
    AddOpeningRequest r = new AddOpeningRequest("", "", "", "", "", "", "", "", "", "", "abc", "", "", "", "", "",
        "", "", "", "x", "", "N");
    assertThat(AddOpeningForm.validate(r, c -> List.of(), TODAY))
        .satisfies(v -> assertThatThrownBy(v::throwIfAny).satisfies(e -> assertThat(keys(e)).containsExactly(
            "sil.error.usr.required", // Opening
            "sil.error.usr.required", // Org Unit
            "sil.error.usr.required", // Opening Category
            "sil.error.usr.required", // Gross Area (the chain stops there)
            "sil.error.usr.required", // Approval Date
            "sil.error.usr.numeric.float.type", // Max access
            "sil.error.usr.numeric.int.type"))); // Site Index
  }

  @Test
  void saveWritesInLegacyOrderWithTheResolvedTenure() {
    AddOpeningResult out = service.save(req("A1", "B1", "10", "", "N"), USER);
    assertThat(out.openingId()).isEqualTo(5000L);
    InOrder o = inOrder(dao, audit, cboa);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(dao).nextOpeningId();
    o.verify(audit).startEvent(ev.capture());
    o.verify(dao).insertOpening(any(), eq(USER));
    o.verify(audit).record(eq("OPENING"), eq("I"), eq(null), any());
    o.verify(cboa).assignTenure(5000L, new TenureValues("A1", " ", "B1", "TM1"), new BigDecimal("10"), "Y", USER);
    assertThat(ev.getValue().openingStatus()).isEqualTo("APP");
    assertThat(ev.getValue().description()).isEqualTo("Opening/Tenure Online Entry");
    ArgumentCaptor<AddOpeningDao.NewOpening> o2 = ArgumentCaptor.forClass(AddOpeningDao.NewOpening.class);
    verify(dao).insertOpening(o2.capture(), any());
    assertThat(o2.getValue().maxAllowPermntAccessPct()).isEqualByComparingTo("7");
    assertThat(o2.getValue().adminDistrictNo()).isEqualTo(1817L);
    assertThat(o2.getValue().approveDate()).isEqualTo(LocalDate.of(2020, 5, 1));
    verify(exhibitA, never()).createOpeningGeometry(anyLong(), any());
    assertThat(out.messages()).extracting(m -> m.text()).containsExactly("results.web.warning.save.success");
  }

  @Test
  void allSaveRulesAccumulateAndNothingIsWritten() {
    when(dao.openingIdFromMapsheet(any())).thenReturn(1L);
    when(tenure.validate(any(), any(), any())).thenAnswer(i -> new TenureValidation.Result(
        List.of(RuleViolation.error("results.web.usr.database.record.LicenceNotFound")), i.getArgument(2)));
    when(tenure.tenureOnAnyOpening(any())).thenReturn(true);
    when(dao.plannedGrossBlockArea(any())).thenReturn(new BigDecimal("100"));
    when(dao.blockInPlanning("A1", null, "B1")).thenReturn(true);
    assertThatThrownBy(() -> service.save(req("A1", "B1", "5000", "", "N"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.DupOpening",
            "results.web.usr.database.record.LicenceNotFound", "results.web.usr.database.record.tenureOpening",
            "results.web.usr.database.gross.area.tolerance", "results.web.usr.database.record.PlanningStatus"));
    verify(dao, never()).nextOpeningId();
    verify(cboa, never()).assignTenure(anyLong(), any(), any(), any(), any());
  }

  @Test
  void anEarlierErrorKeepsTheRawTenureForTheExhibitALookup() {
    when(dao.openingIdFromMapsheet(any())).thenReturn(1L);
    assertThatThrownBy(() -> service.save(req("A1", "B1", "10", "", "N"), USER))
        .isInstanceOf(BusinessRuleException.class);
    verify(dao).plannedGrossBlockArea(new TenureValues("A1", null, "B1", null));
  }

  @Test
  void exhibitAGeometryAndItsMessage() {
    AddOpeningResult out = service.save(req("A1", "B1", "10", "", "Y"), USER);
    verify(exhibitA).createOpeningGeometry(5000L, USER);
    assertThat(out.messages()).extracting(m -> m.text()).containsExactly("results.web.warning.save.success");
  }
}
