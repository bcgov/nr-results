package ca.bc.gov.nrs.results.api.opening.relief;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Results108FRPAAppForm validators per action (business-rules-java.md "FRPA ... (108)"). */
class Frpa108RulesTest {

  static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

  static Frpa108Views.SaveRequest save(String atu, String pre, String post) {
    return new Frpa108Views.SaveRequest(null, null, atu, pre, post, "N", "N", "N", "N", "N", "N", null);
  }

  static List<RuleViolation> errors(Violations v) {
    try {
      v.throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations();
    }
  }

  static List<String> keys(Violations v) {
    return errors(v).stream().map(RuleViolation::key).toList();
  }

  @Test
  void saveRequiresDisturbanceAndBothDates() {
    List<RuleViolation> e = errors(Frpa108Rules.save(save("", "", "")));
    assertThat(e).extracting(RuleViolation::args).containsExactly(
        List.of("Disturbance Activity"), List.of("Before Event Date"), List.of("After Event Date"));
  }

  @Test
  void beforeMustBeLessThanAfter() {
    assertThat(keys(Frpa108Rules.save(save("1", "2020-01-01", "2020-01-01"))))
        .containsExactly("sil.error.usr.field.lessthan");
    assertThat(keys(Frpa108Rules.save(save("1", "2020-01-01", "2021-01-01")))).isEmpty();
  }

  @Test
  void yearsOutside1900To2050AreRefused() {
    assertThat(keys(Frpa108Rules.save(save("1", "1899-01-01", "2051-01-01"))))
        .containsExactly("sil.error.usr.field.range", "sil.error.usr.field.range");
  }

  @Test
  void submitNeedsAnEligibilityBoxAuthorizationAndTheAmendmentOnAnAmdOpening() {
    Frpa108Views.SaveRequest r = save("1", "2020-01-01", "2021-01-01");
    assertThat(keys(Frpa108Rules.submit(r, "AMD", null))).containsExactly(
        "result.web.error.eligibility.check.required", "sil.error.usr.required", "result.web.error.amendment.required");
    Frpa108Views.SaveRequest ok = new Frpa108Views.SaveRequest(null, null, "1", "2020-01-01", "2021-01-01", "N", "N",
        "Y", "N", "N", "Y", null);
    assertThat(keys(Frpa108Rules.submit(ok, "AMD", 5L))).isEmpty();
    assertThat(keys(Frpa108Rules.submit(ok, "APP", null))).isEmpty();
  }

  static Frpa108Views.RegimeRequest regime(String base, String fund, String area, String cost) {
    return new Frpa108Views.RegimeRequest(null, null, base, "", "", fund, area, cost, "", null);
  }

  static final Map<String, List<CodeEntry>> CODES = Map.of(
      Frpa108Rules.BASE_CODES, List.of(new CodeEntry("PL", "Planting", "1900-01-01", "9999-12-31"),
          new CodeEntry("XX", "Old", "1900-01-01", "2000-01-01")),
      Frpa108Rules.TECHNIQUE_CODES, List.of(), Frpa108Rules.METHOD_CODES, List.of(),
      Frpa108Rules.FUND_CODES, List.of());

  static List<String> activity(Frpa108Views.RegimeRequest r, String nar) {
    return keys(Frpa108Rules.saveActivity(r, nar, k -> CODES.getOrDefault(k, List.of()), TODAY));
  }

  @Test
  void saveActivityRequiredFields() {
    assertThat(activity(regime("", "", "", ""), "10")).containsExactly(
        "sil.error.usr.required", "sil.error.usr.required", "sil.error.usr.required", "sil.error.usr.required");
  }

  @Test
  void areaChainReportsTheFirstFailureOnly() {
    assertThat(activity(regime("PL", "BCT", "1.25", "5"), "10")).containsExactly("results.web.error.user.decimal_places");
    assertThat(activity(regime("PL", "BCT", "abc", "5"), "10")).containsExactly("sil.error.usr.numeric.float.type");
    assertThat(activity(regime("PL", "BCT", "-1", "5"), "10")).containsExactly("sil.error.usr.float.negative");
    assertThat(activity(regime("PL", "BCT", "9999999999", "5"), null))
        .containsExactly("sil.error.usr.field.lessthanequal");
  }

  @Test
  void areaOverNarIsRefused() {
    List<RuleViolation> e = errors(Frpa108Rules.saveActivity(regime("PL", "BCT", "11", "5"), "10.5",
        k -> CODES.getOrDefault(k, List.of()), TODAY));
    assertThat(e).singleElement().satisfies(v -> {
      assertThat(v.key()).isEqualTo("sil.error.usr.field.lessthanequal");
      assertThat(v.args()).containsExactly("Activity Regime Area", "Total NAR");
    });
  }

  @Test
  void costMustBeAnIntegerInRangeAndCodesNotExpired() {
    assertThat(activity(regime("PL", "BCT", "1", "1.5"), "10")).containsExactly("sil.error.usr.numeric.int.type");
    assertThat(activity(regime("PL", "BCT", "1", "0"), "10")).containsExactly("sil.error.usr.field.range");
    assertThat(activity(regime("XX", "BCT", "1", "5"), "10")).containsExactly("sil.web.error.usr.code-expired");
  }

  @Test
  void rejectNeedsAComment() {
    assertThat(keys(Frpa108Rules.reject(""))).containsExactly("sil.error.usr.required");
    assertThat(keys(Frpa108Rules.reject("why"))).isEmpty();
  }

  @Test
  void attachmentRules() {
    assertThat(keys(Frpa108Rules.attachment("", true, 0, 5))).containsExactly(
        "results.relief.attachment.description.required", "results.web.error.emptyFile",
        "results.web.error.maxNumAttachments");
    List<RuleViolation> bad = errors(Frpa108Rules.attachment("a<b>&c", false, 0, 5));
    assertThat(bad).singleElement().satisfies(v -> {
      assertThat(v.key()).isEqualTo("results.web.error.invalidcharacters");
      assertThat(v.args()).containsExactly("<>&");
    });
    assertThat(keys(Frpa108Rules.attachment("x".repeat(121), true, 3, 0)))
        .containsExactly("results.web.error.invalid.length");
    assertThatThrownBy(() -> Frpa108Rules.attachment("ok", true, 0, 0).throwIfAny())
        .isInstanceOf(BusinessRuleException.class);
  }
}
