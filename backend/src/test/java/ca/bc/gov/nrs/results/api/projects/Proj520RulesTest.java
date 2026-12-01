package ca.bc.gov.nrs.results.api.projects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS520 Search validators (ProjectSearchValidationManager). */
class Proj520RulesTest {

  private static Proj520Request req(String id, String client, String org, String zone, String from, String to,
      String status, String bidFrom, String bidTo) {
    return new Proj520Request(id, client, org, zone, "START", from, to, status, "", bidFrom, bidTo);
  }

  private static List<String> keys(Proj520Request r) {
    try {
      Proj520Rules.validate(r).throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations().stream().map(RuleViolation::key).toList();
    }
  }

  @Test
  void requiredSearchFieldsNeedIdClientOrOrgPlusOne() {
    assertThat(keys(req("", "", "", "", "", "", "", "", ""))).containsExactly("sil.error.usr.required");
    assertThat(keys(req("", "", "10", "", "", "", "", "", ""))).containsExactly("sil.error.usr.required");
    assertThat(keys(req("", "", "10", "", "", "", "PLN", "", ""))).isEmpty();
    assertThat(keys(req("PL", "", "", "", "", "", "", "", ""))).isEmpty();
    assertThat(keys(req("", "00012345", "", "", "", "", "", "", ""))).isEmpty();
    assertThat(Proj520Rules.requiredSearchFields(req("", "", "", "", "", "", "", "", "")).args())
        .containsExactly("Project ID, Client Number or Org Unit and one other search criteria");
  }

  @Test
  void unknownClientIsInvalid() {
    assertThat(keys(req("", "-1", "", "", "", "", "", "", "")))
        .containsExactly("sil.web.error.field.client.invalid2");
  }

  @Test
  void datesFormatRangeAndOrder() {
    assertThat(keys(req("PL", "", "", "", "2020-13-01", "", "", "", "")))
        .containsExactly("sil.error.usr.date.invalid.month");
    assertThat(keys(req("PL", "", "", "", "1800-01-01", "", "", "", "")))
        .containsExactly("sil.error.usr.field.range");
    assertThat(keys(req("PL", "", "", "", "2020-02-01", "2020-01-01", "", "", "")))
        .containsExactly("sil.error.usr.field.lessthanequal");
  }

  @Test
  void totalBidChainStopsAtTheFirstFailure() {
    assertThat(Proj520Rules.totalBidChain("abc", "x").key()).isEqualTo("sil.error.usr.numeric.float.type");
    assertThat(Proj520Rules.totalBidChain("1.234", "").key()).isEqualTo("results.web.error.maxDecimalsExceeded");
    assertThat(Proj520Rules.totalBidChain("", "10000000").key()).isEqualTo("sil.error.usr.field.range");
    RuleViolation order = Proj520Rules.totalBidChain("20", "10");
    assertThat(order.key()).isEqualTo("sil.error.usr.field.greaterthanOrEqual");
    assertThat(order.args()).containsExactly("Total Bid Range To", "Total Bid Range From");
    assertThat(Proj520Rules.totalBidChain("10", "20")).isNull();
  }

  @Test
  void partialProjectIdIsRejected() {
    assertThat(keys(req("PL20", "", "", "", "", "", "", "", "")))
        .containsExactly("results.web.error.usr.field.partialProjectId");
  }

  @Test
  void queryIgnoresOtherCriteriaForAFullId() {
    Proj520Query.Query q = Proj520Query.build(req("pl2004dcr0001", "00012345", "10", "A", "", "", "PLN", "", ""));
    assertThat(q.sql()).contains("p.silv_base_code = UPPER(:base)").contains("p.fiscal_year = :fy")
        .contains("o.org_unit_code = UPPER(:orgCode)").contains("p.project_sequence = UPPER(:seq)")
        .doesNotContain(":client").doesNotContain(":status").endsWith(Proj520Query.ORDER);
    assertThat(q.params().getValue("base")).isEqualTo("PL");
  }

  @Test
  void queryAppliesEachOtherCriterion() {
    Proj520Request r = new Proj520Request("PL", "00012345", "10", "A", "COMPLETE", "2020-01-01", "", "ACT", "SU",
        "1", "");
    Proj520Query.Query q = Proj520Query.build(r);
    assertThat(q.sql()).contains("p.org_unit_no = :orgUnitNo").contains("p.client_number = :client")
        .contains(SilvProjectSql.COMPLETION_DATE + " BETWEEN").contains("p.silv_project_status_code = :status")
        .contains("p.silv_base_code = :type").contains("p.dist_admin_zone = :zone")
        .contains(SilvProjectSql.TOTAL_BID_PRICE + " BETWEEN NVL(:bidFrom, 0)");
    assertThat(q.params().getValue("dateTo")).isNull();
  }

  @Test
  void anUnknownDateTypeIsASystemError() {
    Proj520Request r = new Proj520Request("", "", "10", "", "OTHER", "2020-01-01", "", "", "", "", "");
    assertThatThrownBy(() -> Proj520Query.build(r)).isInstanceOf(IllegalArgumentException.class);
  }
}
