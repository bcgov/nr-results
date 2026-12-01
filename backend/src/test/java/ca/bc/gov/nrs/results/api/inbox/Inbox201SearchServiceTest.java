package ca.bc.gov.nrs.results.api.inbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class Inbox201SearchServiceTest {

  private final Inbox201Dao dao = mock(Inbox201Dao.class);
  private final ClientDao clients = mock(ClientDao.class);
  private final Inbox201SearchService service = new Inbox201SearchService(dao, clients,
      mock(NamedParameterJdbcTemplate.class), mock(WebadeActions.class), new StaticMessageSource());

  static final UserContext MINISTRY = new UserContext("IDIR\\X", "RESULTS_APPROVAL", true, 1817L, "D", "", "");
  static final UserContext LICENSEE = new UserContext("BCEID\\X", "RESULTS_UPDATE", false, null, "", "00012345", "");

  static Inbox201SearchRequest req(String org, String openingId, String standardsId, String status, String client,
      String p1) {
    return new Inbox201SearchRequest(org, p1, "", "", "", openingId, "", client, "", "a1", "x", "", "b", status, "",
        standardsId, null, false);
  }

  static List<String> keys(BusinessRuleException e) {
    return e.getViolations().stream().map(RuleViolation::key).toList();
  }

  @Test
  void defaultsFollowSetDefaultValues() {
    when(clients.clientName("00012345")).thenReturn("ACME");
    assertThat(service.defaults(MINISTRY)).isEqualTo(new Inbox201Defaults("1817", "", "", "T", false));
    assertThat(service.defaults(LICENSEE)).isEqualTo(new Inbox201Defaults("", "00012345", "ACME", "T", true));
  }

  @Test
  void searchValidatorsInLegacyOrder() {
    assertThatThrownBy(() -> service.search(req("", "x1", "y", "APP", "", ""), MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(keys(e)).containsExactly(
            "sil.error.usr.numeric.int.type", "sil.error.usr.numeric.int.type",
            "results.web.error.usr.entry.not.allowed"));
    assertThatThrownBy(() -> service.search(req("", "", "", "", "", ""), MINISTRY))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(keys(e))
            .containsExactly("results.web.error.user.searchCriteriaRequired"));
  }

  @Test
  void licenseeIsAlwaysLimitedToTheirClient() {
    when(dao.search(any())).thenReturn(List.of());
    service.search(req("", "", "", "", "99999999", ""), LICENSEE);
    ArgumentCaptor<Inbox201Dao.Criteria> c = ArgumentCaptor.forClass(Inbox201Dao.Criteria.class);
    verify(dao).search(c.capture());
    assertThat(c.getValue().clientNumber()).isEqualTo("00012345");
    assertThat(c.getValue().userType()).isEqualTo("L");
    assertThat(c.getValue().licenceNo()).isEqualTo("A1");
    assertThat(c.getValue().cuttingPermitId()).isEqualTo("X");
    assertThat(c.getValue().cutBlockId()).isEqualTo("B");
  }

  @Test
  void licenseeWithoutClientSeesNothing() {
    UserContext noClient = new UserContext("BCEID\\Y", "RESULTS_UPDATE", false, 1L, "", "", "");
    var r = service.search(req("1", "", "", "", "", ""), noClient);
    assertThat(r.rows()).isEmpty();
    verify(dao, never()).search(any());
  }

  @Test
  void openingNumberIsSplitAsTheDynamicSql() {
    var c = Inbox201SearchService.criteria(
        new Inbox201SearchRequest("", "92k", "7", "1.2", "12", "", "", "", "", "", "", "", "", "", "", "", "S", true),
        ca.bc.gov.nrs.results.api.validation.OpeningNumber.format("92k", "7", "1.2", "12"), null, "", MINISTRY);
    assertThat(c.grid()).isEqualTo(" 92");
    assertThat(c.letter()).isEqualTo("K");
    assertThat(c.square()).isEqualTo("007");
    assertThat(c.quad()).isEqualTo("1");
    assertThat(c.subQuad()).isEqualTo("2");
    assertThat(c.number4()).isEqualTo("  12");
    assertThat(c.sortBy()).isEqualTo("S");
    assertThat(c.preapproved()).isTrue();
    assertThat(c.userRole()).isEqualTo("RESULTS_APPROVAL");
  }
}
