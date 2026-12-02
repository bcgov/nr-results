package ca.bc.gov.nrs.results.api.search.stdunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** RESULTS110: Results110StdUnitSrchForm validators (in initValidators order) and criteria handling. */
class StandardsUnitSearchServiceTest {

  private final StandardsUnitSearchDao dao = mock(StandardsUnitSearchDao.class);
  private final ClientDao clients = mock(ClientDao.class);
  private final StaticMessageSource messages = new StaticMessageSource();
  private final NamedParameterJdbcTemplate jdbc = clientsOnFile();
  private final StandardsUnitSearchService service =
      new StandardsUnitSearchService(dao, clients, jdbc, messages);

  /** Shared ClientField resolution looks the client up; here every number is on file. */
  private static NamedParameterJdbcTemplate clientsOnFile() {
    NamedParameterJdbcTemplate j = mock(NamedParameterJdbcTemplate.class);
    org.mockito.Mockito.when(j.queryForList(org.mockito.ArgumentMatchers.contains("SELECT client_number FROM"),
            org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.namedparam.MapSqlParameterSource.class),
            org.mockito.ArgumentMatchers.eq(String.class)))
        .thenAnswer(inv -> {
          var p = (org.springframework.jdbc.core.namedparam.MapSqlParameterSource) inv.getArgument(1);
          Object n = p.getValue("number");
          return n == null ? java.util.List.of() : java.util.List.of(n.toString());
        });
    return j;
  }

  private static final UserContext MINISTRY = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final UserContext LICENSEE =
      new UserContext("BCEID\\X", "RESULTS_UPDATE", false, 1817L, "", "00012345", "00");

  /** Mutable request builder; every value blank by default. */
  private static final class R {
    String orgUnitNo = "";
    String client = "";
    String locn = "";
    String p1 = "";
    String p2 = "";
    String p3 = "";
    String p4 = "";
    String licence = "";
    String openingId = "";
    String licenseeOpeningId = "";
    String cp = "";
    String timberMark = "";
    String block = "";
    String category = "";
    String standardsId = "";
    String[] bec = {"", "", "", "", "", "", ""};
    String dateType = "";
    String from = "";
    String to = "";
    String sort = "O";

    StandardsUnitSearchRequest build() {
      return new StandardsUnitSearchRequest(orgUnitNo, client, locn, p1, p2, p3, p4, licence, openingId,
          licenseeOpeningId, cp, timberMark, block, category, standardsId, bec[0], bec[1], bec[2], bec[3], bec[4],
          bec[5], bec[6], dateType, from, to, sort, false);
    }
  }

  private static List<String> keys(BusinessRuleException e) {
    return e.getViolations().stream().map(RuleViolation::key).toList();
  }

  private BusinessRuleException fail(R r, UserContext user) {
    try {
      service.search(r.build(), 0, user);
    } catch (BusinessRuleException e) {
      return e;
    }
    throw new AssertionError("expected a BusinessRuleException");
  }

  @Test
  void searchCriteriaRequired() {
    R r = new R();
    r.bec[0] = "IDF";
    r.cp = "01";
    r.dateType = "D";
    r.from = "2024-01-01";
    r.to = "2024-02-01";
    BusinessRuleException e = fail(r, MINISTRY);
    assertThat(keys(e)).containsExactly("results.web.error.user.searchCriteriaRequired");
    assertThat(e.getViolations().get(0).args())
        .containsExactly("Opening, Licence No, Opening ID, Standards ID, Timber Mark or Licensee Opening ID");
  }

  @Test
  void validatorsReportTogetherInInitValidatorsOrder() {
    R r = new R();
    r.locn = "01"; // location without client
    r.p1 = "99A"; // invalid grid
    r.from = "2024-02-01";
    r.to = "1800-01-01"; // from > to, year out of range, and no date type for either
    r.openingId = "x";
    r.standardsId = "1.5";
    r.bec[1] = "d-k"; // not alphanumeric, and subzone without zone
    assertThat(keys(fail(r, MINISTRY))).containsExactly(
        "sil.web.error.client_number_mandatory_when_location",
        "sil.error.usr.invalid.value",
        "sil.error.usr.field.lessthanequal",
        "sil.error.usr.field.range",
        "sil.error.usr.date.compare.required",
        "sil.error.usr.date.compare.required",
        "sil.error.usr.numeric.int.type",
        "sil.error.usr.numeric.int.type",
        "sil.error.usr.field.notAlphaNumeric",
        "results.error.usr.bgc.partial.entry");
  }

  @Test
  void dateFormatAndYearMessages() {
    R r = new R();
    r.p1 = "93A";
    r.dateType = "D";
    r.from = "2024-13-01";
    r.to = "2099-01-01";
    BusinessRuleException e = fail(r, MINISTRY);
    assertThat(keys(e)).containsExactly("sil.error.usr.date.invalid.month", "sil.error.usr.field.range");
    assertThat(e.getViolations().get(0).args()).containsExactly("Date From");
    assertThat(e.getViolations().get(1).args()).containsExactly("Date To Year", "1900", "2050");
  }

  @Test
  void dateTypeRequiredWhenADateIsEntered() {
    R r = new R();
    r.p1 = "93A";
    r.to = "2024-01-01";
    BusinessRuleException e = fail(r, MINISTRY);
    assertThat(keys(e)).containsExactly("sil.error.usr.date.compare.required");
    assertThat(e.getViolations().get(0).args()).containsExactly("Date Type", "Date To", "");
  }

  @Test
  void openingAndStandardsIdMustBeIntegers() {
    R r = new R();
    r.openingId = "3000000000"; // IntegerFieldValidator without allowLongs
    r.standardsId = "abc";
    BusinessRuleException e = fail(r, MINISTRY);
    assertThat(e.getViolations()).extracting(v -> v.args().get(0)).containsExactly("Opening ID", "Standards ID");
  }

  @Test
  void dateTypeWithoutDatesIsAllowed() {
    // No rule requires dates for a chosen type; the SQL then matches nothing.
    when(dao.count(any())).thenReturn(0L);
    R r = new R();
    r.p1 = "93A";
    r.dateType = "FG";
    service.search(r.build(), 0, MINISTRY);
    ArgumentCaptor<StandardsUnitSearchDao.Criteria> c = ArgumentCaptor.forClass(StandardsUnitSearchDao.Criteria.class);
    verify(dao).count(c.capture());
    assertThat(c.getValue().dateType()).isEqualTo("FG");
    assertThat(c.getValue().from()).isNull();
  }

  @Test
  void forceFormatsBeforeSearching() {
    when(dao.count(any())).thenReturn(0L);
    R r = new R();
    r.p1 = "93a";
    r.p2 = "12";
    r.p4 = "0012";
    r.licence = "a12";
    r.cp = "x";
    r.timberMark = "tm";
    r.block = "b1";
    r.licenseeOpeningId = "lc";
    r.bec = new String[] {"idf", "DK", "", "", "", "", ""};
    service.search(r.build(), 0, MINISTRY);
    ArgumentCaptor<StandardsUnitSearchDao.Criteria> cap = ArgumentCaptor.forClass(StandardsUnitSearchDao.Criteria.class);
    verify(dao).count(cap.capture());
    StandardsUnitSearchDao.Criteria c = cap.getValue();
    // part 1 padded then trimmed by the bean setter; part 3 defaulted to 0.0; part 4 zeros dropped
    assertThat(List.of(c.p1(), c.p2(), c.p3(), c.p4())).containsExactly("93A", "012", "0.0", "12");
    assertThat(List.of(c.forestFileId(), c.cuttingPermitId(), c.timberMark(), c.cutBlockId()))
        .containsExactly("A12", "X", "TM", "B1");
    assertThat(c.licenseeOpeningId()).isEqualTo("lc");
    assertThat(c.bec().bgcZoneCode()).isEqualTo("IDF");
    assertThat(c.bec().bgcSubzoneCode()).isEqualTo("dk");
  }

  @Test
  void licenseeIsLockedToTheirClientAndAlwaysPassesIt() {
    when(dao.count(any())).thenReturn(0L);
    R r = new R();
    r.standardsId = "77";
    r.client = "99999999";
    service.search(r.build(), 0, LICENSEE);
    ArgumentCaptor<StandardsUnitSearchDao.Criteria> cap = ArgumentCaptor.forClass(StandardsUnitSearchDao.Criteria.class);
    verify(dao).count(cap.capture());
    assertThat(cap.getValue().clientNumber()).isEqualTo("00012345");
    assertThat(cap.getValue().userClientNumber()).isEqualTo("00012345");
    assertThat(cap.getValue().standardsId()).isEqualTo(77L);
  }

  @Test
  void ministryClientIsTakenFromTheRequest() {
    when(dao.count(any())).thenReturn(0L);
    when(clients.clientName("00054321")).thenReturn("ACME");
    R r = new R();
    r.p1 = "93A";
    r.client = "00054321";
    var result = service.search(r.build(), 0, MINISTRY);
    ArgumentCaptor<StandardsUnitSearchDao.Criteria> cap = ArgumentCaptor.forClass(StandardsUnitSearchDao.Criteria.class);
    verify(dao).count(cap.capture());
    assertThat(cap.getValue().clientNumber()).isEqualTo("00054321");
    assertThat(cap.getValue().userClientNumber()).isEmpty();
    assertThat(result.clientName()).isEqualTo("ACME");
  }

  @Test
  void standardsIdShowsTheIgnoredCriteriaConfirmationThenNoRecords() {
    messages.addMessage("sil.web.warning.search.criteria.ignored.standards_id", Locale.CANADA,
        "Standards ID was entered, all other criteria have been ignored.");
    messages.addMessage("results.web.error.usr.noRecord", Locale.CANADA, "No records found.");
    when(dao.count(any())).thenReturn(0L);
    R r = new R();
    r.standardsId = "77";
    var result = service.search(r.build(), 0, MINISTRY);
    assertThat(result.messages()).containsExactly(
        UiMessage.info("Standards ID was entered, all other criteria have been ignored."),
        UiMessage.info("No records found."));
  }

  @Test
  void defaultsGiveEveryUserTheirOrgUnitAndClient() {
    when(clients.clientName("00012345")).thenReturn("ACME");
    assertThat(service.defaults(LICENSEE))
        .isEqualTo(new StandardsUnitSearchDefaults("1817", "00012345", "ACME", "O", true));
    assertThat(service.defaults(MINISTRY))
        .isEqualTo(new StandardsUnitSearchDefaults("1817", "", "", "O", false));
  }

  @Test
  void pagesAreFiftyRows() {
    when(dao.count(any())).thenReturn(120L);
    when(dao.page(any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
        .thenReturn(List.of());
    R r = new R();
    r.p1 = "93A";
    var result = service.search(r.build(), 2, MINISTRY);
    verify(dao).page(any(), org.mockito.ArgumentMatchers.eq(100), org.mockito.ArgumentMatchers.eq(50));
    assertThat(result.messages()).isEmpty();
    assertThat(result.totalElements()).isEqualTo(120);
  }
}
