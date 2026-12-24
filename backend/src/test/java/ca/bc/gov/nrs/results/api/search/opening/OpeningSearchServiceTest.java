package ca.bc.gov.nrs.results.api.search.opening;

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
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class OpeningSearchServiceTest {

  private final OpeningSearchDao dao = mock(OpeningSearchDao.class);
  private final ClientDao clients = mock(ClientDao.class);
  private final OpeningSearchService service =
      new OpeningSearchService(dao, clients, mock(NamedParameterJdbcTemplate.class), new StaticMessageSource());

  private static final UserContext MINISTRY = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final UserContext LICENSEE =
      new UserContext("BCEID\\X", "RESULTS_UPDATE", false, null, "", "00012345", "00");

  private static OpeningSearchRequest req(String p1, String openingId, String dateType, String from, String to,
      String client) {
    return new OpeningSearchRequest("", client, "", p1, "", "", "", "", openingId, "", "", "", "", "", "", "",
        dateType, from, to, "O", false);
  }

  private static List<String> keys(BusinessRuleException e) {
    return e.getViolations().stream().map(RuleViolation::key).toList();
  }

  @Test
  void needsAtLeastOneQualifyingCriterion() {
    assertThatThrownBy(() -> service.search(req("", "", "", "", "", ""), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class,
            e -> assertThat(keys(e)).containsExactly("results.web.error.user.searchCriteriaRequired"));
  }

  @Test
  void allValidatorsReportTogetherInLegacyOrder() {
    assertThatThrownBy(() -> service.search(req("", "1.5", "", "1800-01-01", "", ""), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(keys(e)).containsExactly(
            "sil.error.usr.numeric.int.type", "sil.error.usr.field.range", "sil.error.usr.mandatory"));
  }

  @Test
  void dateTypeNeedsBothDates() {
    assertThatThrownBy(() -> service.search(req("82A", "", "Update", "2024-01-01", "", ""), 0, MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
          assertThat(keys(e)).containsExactly("sil.error.usr.mandatory");
          assertThat(e.getViolations().get(0).args()).containsExactly("Date From / To", "Date Type", "entered");
        });
  }

  @Test
  void licenseeIsAlwaysRestrictedToTheirOwnClient() {
    when(dao.count(any())).thenReturn(0L);
    service.search(req("", "42", "", "", "", "99999999"), 0, LICENSEE);
    ArgumentCaptor<OpeningSearchDao.Criteria> c = ArgumentCaptor.forClass(OpeningSearchDao.Criteria.class);
    verify(dao).count(c.capture());
    assertThat(c.getValue().clientNumber()).isEqualTo("00012345");      // typed client ignored (field is locked)
    assertThat(c.getValue().userClientNumber()).isEqualTo("00012345");  // S3: enforced on Opening ID searches too
  }

  @Test
  void formatsCriteriaBeforeSearching() {
    when(dao.count(any())).thenReturn(0L);
    service.search(new OpeningSearchRequest("", "", "", "82a", "7", "", "12", "a1", "", "", "x", "", "", "", "", "",
        "", "", "", "L", false), 0, MINISTRY);
    ArgumentCaptor<OpeningSearchDao.Criteria> c = ArgumentCaptor.forClass(OpeningSearchDao.Criteria.class);
    verify(dao).count(c.capture());
    assertThat(c.getValue().p1()).isEqualTo(" 82A");
    assertThat(c.getValue().p2()).isEqualTo("007");
    assertThat(c.getValue().p3()).isEqualTo("0.0");
    assertThat(c.getValue().forestFileId()).isEqualTo("A1");
    assertThat(c.getValue().cuttingPermitId()).isEqualTo("X");
    assertThat(c.getValue().sortBy()).isEqualTo("L");
  }

  @Test
  void defaultsFollowTheLegacyFormRules() {
    when(clients.clientName("00012345")).thenReturn("ACME");
    assertThat(service.defaults(LICENSEE)).isEqualTo(new OpeningSearchDefaults("", "00012345", "ACME", "O", true));
    assertThat(service.defaults(MINISTRY)).isEqualTo(new OpeningSearchDefaults("1817", "", "", "O", false));
  }

  @Test
  void clampsPageSizeAndForwardsSortFields() {
    when(dao.count(any())).thenReturn(15L);
    when(dao.page(any(), any(Integer.class), any(Integer.class))).thenReturn(List.of());
    OpeningSearchRequest request = new OpeningSearchRequest(
        "", "", "", "", "", "", "", "", "42", "", "", "", "", "", "", "", "", "", "", "O", false,
        "disturbanceGrossArea", "desc");

    OpeningSearchResponse small = service.search(request, 1, 0, MINISTRY);
    assertThat(small.size()).isEqualTo(1);
    assertThat(small.page()).isEqualTo(1);

    OpeningSearchResponse large = service.search(request, 0, 250, MINISTRY);
    assertThat(large.size()).isEqualTo(100);

    OpeningSearchResponse custom = service.search(request, 1, 20, MINISTRY);
    assertThat(custom.size()).isEqualTo(20);

    ArgumentCaptor<OpeningSearchDao.Criteria> captor = ArgumentCaptor.forClass(OpeningSearchDao.Criteria.class);
    verify(dao).page(captor.capture(), org.mockito.ArgumentMatchers.eq(20), org.mockito.ArgumentMatchers.eq(20));
    assertThat(captor.getValue().sortField()).isEqualTo("disturbanceGrossArea");
    assertThat(captor.getValue().sortDir()).isEqualTo("DESC");
  }
}
