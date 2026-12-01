package ca.bc.gov.nrs.results.api.search.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** RESULTS105 form rules (Results105ActivitySearchForm) and the client rules of the package. */
class ActivitySearchServiceTest {

  private final ActivitySearchDao dao = mock(ActivitySearchDao.class);
  private final ClientDao clients = mock(ClientDao.class);
  private final NamedParameterJdbcTemplate jdbc = clientsOnFile();
  private final ActivitySearchService service =
      new ActivitySearchService(dao, clients, jdbc, new StaticMessageSource());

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
  private static final UserContext REGION = new UserContext("IDIR\\Y", "RESULTS_UPDATE", true, 9L, "R", "", "");
  private static final UserContext LICENSEE =
      new UserContext("BCEID\\X", "RESULTS_UPDATE", false, null, "", "00012345", "00");

  /** Builder over the 28 request fields. */
  private static final class R {
    String orgUnit = "", client = "", p1 = "", p2 = "", p3 = "", p4 = "", licence = "", openingId = "",
        licenseeOpeningId = "", cp = "", timberMark = "", block = "", fia = "", projectId = "", from = "", to = "",
        resultsInd = "R", status = "B", sort = "O", project = "";

    ActivitySearchRequest build() {
      return new ActivitySearchRequest(orgUnit, "", client, "", "", "", "", projectId, from, to, status, resultsInd,
          p1, p2, p3, p4, licence, openingId, licenseeOpeningId, cp, timberMark, "", block, fia, "", false, sort,
          project);
    }
  }

  private static List<String> keys(BusinessRuleException e) {
    return e.getViolations().stream().map(RuleViolation::key).toList();
  }

  private ActivitySearchDao.Criteria searched(ActivitySearchRequest r, UserContext u) {
    when(dao.count(any())).thenReturn(0L);
    service.search(r, 0, u);
    ArgumentCaptor<ActivitySearchDao.Criteria> c = ArgumentCaptor.forClass(ActivitySearchDao.Criteria.class);
    verify(dao).count(c.capture());
    return c.getValue();
  }

  // ── searchCriteria (Results105ActivitySearchForm.java:56-100) ─────────

  @Test
  void searchCriteria_normalModeNeedsOpeningLicenceMarkOpeningIdOrProject() {
    R r = new R();
    r.orgUnit = "1817";   // org unit does not count in normal mode
    assertThatThrownBy(() -> service.search(r.build(), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
          assertThat(keys(e)).containsExactly("results.web.error.user.searchCriteriaRequired");
          assertThat(e.getViolations().get(0).args())
              .containsExactly("Opening, Licence No, Timber Mark, Opening Id or Project ID");
        });
  }

  @Test
  void searchCriteria_selectModeAlsoAcceptsOrgUnit() {
    R r = new R();
    r.project = "77";
    assertThatThrownBy(() -> service.search(r.build(), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).args())
            .containsExactly("Org Unit, Opening, Licence No, Timber Mark, Opening Id or Project ID"));
    r.orgUnit = "1817";
    ActivitySearchDao.Criteria c = searched(r.build(), MINISTRY);
    assertThat(c.silvicultureProjectId()).isEqualTo(77L);
  }

  @Test
  void searchCriteria_cpAndBlockAloneAreNotEnough() {
    R r = new R();
    r.cp = "1";
    r.block = "2";
    assertThatThrownBy(() -> service.search(r.build(), 0, MINISTRY)).isInstanceOf(BusinessRuleException.class);
  }

  // ── validators run together, in initValidators order ─────────────────

  @Test
  void validatorsReportTogetherInLegacyOrder() {
    R r = new R();
    r.licence = "A1";
    r.from = "2024-02-01";
    r.to = "1800-01-01";
    r.openingId = "x";
    r.fia = "1.5";
    r.projectId = "P";
    assertThatThrownBy(() -> service.search(r.build(), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(keys(e)).containsExactly(
            "sil.error.usr.field.lessthanequal",          // range compare
            "sil.error.usr.field.range",                  // Date To Year
            "sil.error.usr.numeric.int.type",             // Opening ID
            "sil.error.usr.numeric.int.type",             // Intra-agency No
            "results.web.error.usr.field.partialProjectId"));
  }

  @Test
  void dateRangeMessageHasTheLabelsInTheRightOrder_registerM2() {
    R r = new R();
    r.licence = "A1";
    r.from = "2024-02-01";
    r.to = "2024-01-01";
    assertThatThrownBy(() -> service.search(r.build(), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(e.getViolations().get(0).args()).containsExactly("Date From", "Date To", "<="));
  }

  @Test
  void dateFormatAndYearLabels() {
    R r = new R();
    r.licence = "A1";
    r.to = "2024-13-01";
    r.from = "2051-01-01";
    assertThatThrownBy(() -> service.search(r.build(), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
          assertThat(keys(e)).containsExactly("sil.error.usr.date.invalid.month", "sil.error.usr.field.range");
          assertThat(e.getViolations().get(0).args()).containsExactly("Date To");
          assertThat(e.getViolations().get(1).args()).containsExactly("Date From Year", "1900", "2050");
        });
  }

  @Test
  void openingValidatorRunsOnFormattedParts() {
    R r = new R();
    r.p2 = "7";   // part 2 without part 1
    assertThatThrownBy(() -> service.search(r.build(), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(keys(e)).containsExactly("sil.error.usr.opening.partial.entry"));
  }

  // ── ProjectIdValidator ────────────────────────────────────────────────

  @Test
  void projectIdValidator() {
    String l = "Project Id - Search Field";
    assertThat(ActivitySearchService.projectId("", l)).isNull();
    assertThat(ActivitySearchService.projectId("PL2006DAB0004", l)).isNull();
    assertThat(ActivitySearchService.projectId("PL2006", l)).isNull();          // org missing: allowed
    assertThat(ActivitySearchService.projectId("PL200", l).key()).isEqualTo("results.web.error.usr.field.partialProjectId");
    assertThat(ActivitySearchService.projectId("P1", l).args()).containsExactly(l + " (Base Code)");
    assertThat(ActivitySearchService.projectId("PL20X6", l).args()).containsExactly(l + " (Year)");
    assertThat(ActivitySearchService.projectId("PL2006DA", l).key()).isEqualTo("results.web.error.usr.field.partialProjectId");
    assertThat(ActivitySearchService.projectId("PL2006D1B", l).args()).containsExactly(l + " (Org Unit)");
    assertThat(ActivitySearchService.projectId("PL2006DAB00-4", l).key()).isEqualTo("sil.error.usr.field.notAlphaNumeric");
  }

  @Test
  void projectIdIsUpperCasedAndSplit() {
    R r = new R();
    r.projectId = "pl2006dab0004";
    ActivitySearchDao.Criteria c = searched(r.build(), MINISTRY);
    assertThat(c.projectId()).isEqualTo("PL2006DAB0004");
    assertThat(c.projectFiscalYear()).isEqualTo(2006L);
  }

  @Test
  void projectIdWithoutYearFindsNothingInsteadOfFailing() {
    R r = new R();
    r.projectId = "PL";
    assertThat(searched(r.build(), MINISTRY).projectFiscalYear()).isNull();
  }

  // ── forceFormats ──────────────────────────────────────────────────────

  @Test
  void formatsCriteriaBeforeSearching() {
    R r = new R();
    r.p1 = "82a";
    r.p2 = "7";
    r.p4 = "12";
    r.licence = "a1";
    r.cp = "x";
    r.timberMark = "tm";
    r.block = "b";
    r.licenseeOpeningId = "abc";
    ActivitySearchDao.Criteria c = searched(r.build(), MINISTRY);
    assertThat(c.p1()).isEqualTo(" 82A");
    assertThat(c.p2()).isEqualTo("007");
    assertThat(c.p3()).isEqualTo("0.0");
    assertThat(c.p4()).isEqualTo("  12");
    assertThat(c.licenseNo()).isEqualTo("A1");
    assertThat(c.cuttingPermit()).isEqualTo("X");
    assertThat(c.timberMark()).isEqualTo("TM");
    assertThat(c.cutBlockId()).isEqualTo("B");
    assertThat(c.licenseeOpeningId()).isEqualTo("ABC");   // upper-cased, then matched case-sensitively
  }

  // ── client rules ──────────────────────────────────────────────────────

  @Test
  void licenseeIsLockedToTheirClient() {
    R r = new R();
    r.licence = "A1";
    r.client = "99999999";
    ActivitySearchDao.Criteria c = searched(r.build(), LICENSEE);
    assertThat(c.clientNumber()).isEqualTo("00012345");
    assertThat(c.userClient()).isTrue();
  }

  @Test
  void ministryClientIsPaddedAndOptional() {
    R r = new R();
    r.licence = "A1";
    r.client = "12345";
    ActivitySearchDao.Criteria c = searched(r.build(), MINISTRY);
    assertThat(c.clientNumber()).isEqualTo("00012345");
    assertThat(c.userClient()).isFalse();
  }

  @Test
  void bctsMinistryUserWithClientDefaultsToIt() {
    UserContext bcts = new UserContext("IDIR\\Z", "RESULTS_UPDATE", true, 5L, "T", "00099999", "00");
    R r = new R();
    r.licence = "A1";
    ActivitySearchDao.Criteria c = searched(r.build(), bcts);
    assertThat(c.clientNumber()).isEqualTo("00099999");   // NVL(p_client_number, p_user_client_number)
    r.client = "00011111";
    service.search(r.build(), 0, bcts);
    ArgumentCaptor<ActivitySearchDao.Criteria> all = ArgumentCaptor.forClass(ActivitySearchDao.Criteria.class);
    verify(dao, times(2)).count(all.capture());
    assertThat(all.getAllValues().get(1).clientNumber()).isEqualTo("00011111");   // the field is enabled for them
  }

  @Test
  void locationWithoutClientIsRejected() {
    ActivitySearchRequest req = new ActivitySearchRequest("", "", "", "01", "", "", "", "", "", "", "B", "R", "",
        "", "", "", "A1", "", "", "", "", "", "", "", "", false, "O", "");
    assertThatThrownBy(() -> service.search(req, 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(keys(e))
            .containsExactly("sil.web.error.client_number_mandatory_when_location"));
  }

  // ── defaults (setDefaults / Results105FieldManager) ──────────────────

  @Test
  void defaultsUseTheDistrictOnly() {
    assertThat(service.defaults(MINISTRY)).isEqualTo(new ActivitySearchDefaults("1817", "", "", "B", "R", "O", false));
    assertThat(service.defaults(REGION).orgUnit()).isEmpty();
  }

  @Test
  void licenseeDefaultsToTheirClientAndName() {
    when(clients.clientName("00012345")).thenReturn("ACME");
    assertThat(service.defaults(LICENSEE))
        .isEqualTo(new ActivitySearchDefaults("", "00012345", "ACME", "B", "R", "O", true));
  }

  // ── results ───────────────────────────────────────────────────────────

  @Test
  void zeroRowsIsAConfirmation() {
    R r = new R();
    r.licence = "A1";
    when(dao.count(any())).thenReturn(0L);
    ActivitySearchResponse res = service.search(r.build(), 0, MINISTRY);
    assertThat(res.messages()).extracting(UiMessage::kind).containsExactly(UiMessage.Kind.INFO);
    assertThat(res.size()).isEqualTo(50);
  }

  @Test
  void datesAreParsed() {
    R r = new R();
    r.licence = "A1";
    r.from = "2024-01-01";
    ActivitySearchDao.Criteria c = searched(r.build(), MINISTRY);
    assertThat(c.dateFrom()).isEqualTo(LocalDate.of(2024, 1, 1));
    assertThat(c.dateTo()).isNull();
  }

  @Test
  void tamperedOrgUnitIsRejected() {
    R r = new R();
    r.licence = "A1";
    r.orgUnit = "1 OR 1=1";
    assertThatThrownBy(() -> service.search(r.build(), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(keys(e)).containsExactly("sil.error.usr.invalid.value"));
  }
}
