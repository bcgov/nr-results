package ca.bc.gov.nrs.results.api.opening.annualsilv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Dao.FileFacts;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Dao.StoredRow;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.Row;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.SaveRequest;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.View;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.security.access.AccessDeniedException;

/** RESULTS341 service flows: GET, SAVE (insert / update), REMOVE. */
class Annual341ServiceTest {

  static final UserContext MINISTRY = new UserContext("IDIR\\M", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  static final UserContext LICENSEE = new UserContext("BCEID\\L", "RESULTS_UPDATE", false, null, "", "00012345", "00");
  static final FileFacts FILE = new FileFacts("00012345", "00", "1817", "ACME", "1", "Y");
  static final Row ROW = new Row(5, "PL", "", "", "FTL", "PL - Planting", "", "", "FTL - Forest", "12.5", 2);

  Annual341Dao dao;
  ClientDao clients;
  CodeListService codes;
  Annual341Access access;
  Annual341Service service;

  @BeforeEach
  void setUp() {
    dao = mock(Annual341Dao.class);
    clients = mock(ClientDao.class);
    codes = mock(CodeListService.class);
    access = mock(Annual341Access.class);
    ResourceBundleMessageSource ms = new ResourceBundleMessageSource();
    ms.setBasenames("messages/legacy", "messages/results");
    ms.setDefaultEncoding("UTF-8");
    service = new Annual341Service(dao, clients, codes, access, ms,
        Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneId.of("UTC")));
    when(codes.list(anyString())).thenReturn(List.of());
    when(access.can(anyString())).thenReturn(true);
    when(dao.file("A12345")).thenReturn(FILE);
    when(dao.activityXrefExists(any(), any(), any())).thenReturn(true);
    when(dao.baseFundValid(any(), any())).thenReturn(true);
    when(clients.clientName("00012345")).thenReturn("ACME LTD");
  }

  static SaveRequest req(Long rc) {
    return new SaveRequest("1817", "a12345", "2026", "PL", "", "", "FTL", "12.5", rc);
  }

  @Test
  void goShowsHeaderRowsAndButtons() {
    when(dao.rows(1817, "A12345", 2026)).thenReturn(List.of(ROW));
    View v = service.get("1817", "a12345", "2026", MINISTRY);
    assertThat(v.header().forestFileId()).isEqualTo("A12345");
    assertThat(v.header().clientName()).isEqualTo("ACME LTD");
    assertThat(v.header().sbFundInd()).isEqualTo("Y");
    assertThat(v.rows()).containsExactly(ROW);
    assertThat(v.buttons().save()).isTrue();
    assertThat(v.messages()).isEmpty();
  }

  @Test
  void goWithNoRowsSaysNoRecordsFound() {
    when(dao.rows(1817, "A12345", 2026)).thenReturn(List.of());
    assertThat(service.get("1817", "A12345", "2026", MINISTRY).messages())
        .extracting(m -> m.text()).containsExactly("No records found.");
  }

  @Test
  void goOnALicenceTheUserCannotSeeIsLicenceNotFound() {
    UserContext other = new UserContext("BCEID\\O", null, false, null, "", "00099999", "00");
    assertThatThrownBy(() -> service.get("1817", "A12345", "2026", other))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly("results.web.usr.database.record.LicenceNotFound"));
  }

  @Test
  void saveInsertsAndRegetsWithSaveSuccessful() {
    when(dao.rows(1817, "A12345", 2026)).thenReturn(List.of(ROW));
    View v = service.save(null, req(null), MINISTRY);
    verify(dao).insert(eq(1817L), eq("A12345"), eq(2026L), any(), eq("IDIR\\M"));
    assertThat(v.messages()).extracting(m -> m.text()).containsExactly("Save successful.");
  }

  @Test
  void saveReportsBothDuplicates() {
    when(dao.summaryDuplicate(any(), anyLong(), any(), any())).thenReturn(true);
    when(dao.atuDuplicate(any(), anyLong(), any())).thenReturn(true);
    assertThatThrownBy(() -> service.save(null, req(null), MINISTRY))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly("results.web.usr.database.record.summDup",
                "results.web.usr.database.record.summDupATU"));
    verify(dao, never()).insert(anyLong(), any(), anyLong(), any(), any());
  }

  @Test
  void bctsUserOutsideTheSaleOrgUnitCannotSaveTheLicence() {
    UserContext bcts = new UserContext("IDIR\\B", null, true, 1817L, "T", "00012345", "00");
    when(dao.file("A12345")).thenReturn(new FileFacts("00012345", "00", "1999", "ACME", "1", "Y"));
    assertThatThrownBy(() -> service.save(null, req(null), bcts))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly("results.web.usr.database.record.cannotSaveLicence"));
  }

  @Test
  void disabledButtonIsForbiddenOnTheServer() {
    UserContext other = new UserContext("BCEID\\O", null, false, null, "", "00099999", "00");
    assertThatThrownBy(() -> service.save(null, req(null), other)).isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void staleUpdateIsRecordModified() {
    when(dao.row(5)).thenReturn(new StoredRow(5, 1817, "A12345", 2026, "PL", "", "", "FTL", 3));
    when(dao.update(eq(5L), eq(2L), anyLong(), any(), anyLong(), any(), any())).thenReturn(0);
    assertThatThrownBy(() -> service.save(5L, req(2L), MINISTRY))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly("sil.web.usr.database.record.modified.no.params"));
  }

  @Test
  void deleteRemovesAndRegetsWithoutAMessage() {
    when(dao.row(5)).thenReturn(new StoredRow(5, 1817, "A12345", 2026, "PL", "", "", "FTL", 2));
    when(dao.delete(5, 2)).thenReturn(1);
    when(dao.rows(1817, "A12345", 2026)).thenReturn(List.of(ROW));
    assertThat(service.delete(5, 2, LICENSEE).messages()).isEmpty();
  }

  @Test
  void deleteOfAMissingRowIsTheKeyedUnexpectedMessage() {
    assertThatThrownBy(() -> service.delete(5, 2, MINISTRY))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .contains("ROWCOUNT=0"));
  }

  @Test
  void deleteChecksTheButtonRuleOnTheStoredRowsLicence() {
    UserContext other = new UserContext("BCEID\\O", null, false, null, "", "00099999", "00");
    when(dao.row(5)).thenReturn(new StoredRow(5, 1817, "A12345", 2026, "PL", "", "", "FTL", 2));
    assertThatThrownBy(() -> service.delete(5, 2, other)).isInstanceOf(AccessDeniedException.class);
    verify(dao, never()).delete(anyLong(), anyLong());
  }

  @Test
  void areaOracleWouldRefuseIsAFloatError() {
    assertThatThrownBy(() -> Annual341Service.area("2f")).isInstanceOf(BusinessRuleException.class);
    assertThat(Annual341Service.area(" 12.5 ")).isEqualByComparingTo("12.5");
  }
}
