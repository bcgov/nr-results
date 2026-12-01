package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import org.junit.jupiter.api.Test;

/** TRLVM TL1-TL3 / BecValidatorSet B1-B4, RESULTS_TREATMENT_REGIME.validate and the button-manager user checks. */
class Trt530RulesTest {

  private static final BecFields IDF = new BecFields("IDF", "dk", "1", "", "", "", "");
  private static final BecFields NONE = new BecFields("", "", "", "", "", "", "");

  private static List<String> keys(Violations v) {
    try {
      v.throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations().stream().map(RuleViolation::key).toList();
    }
  }

  @Test
  void tl1GoNeedsAnOrgUnit() {
    assertThat(Trt530Rules.orgUnitRequired(null).args()).containsExactly("Org Unit");
    assertThat(Trt530Rules.orgUnitRequired(1817L)).isNull();
  }

  @Test
  void tl2AndB1NameAndZoneMandatory() {
    Violations v = new Violations();
    Trt530Rules.formRules(v, "", NONE, b -> b);
    assertThatThrownBy(v::throwIfAny).satisfies(e -> {
      List<RuleViolation> l = ((BusinessRuleException) e).getViolations();
      assertThat(l).extracting(RuleViolation::args).containsExactly(List.of("Name"), List.of("Bgc Zone"));
    });
  }

  @Test
  void b3LeftToRightAndB4InvalidCombination() {
    Violations v = new Violations();
    Trt530Rules.formRules(v, "R1", new BecFields("", "dk", "", "", "", "", ""), b -> null);
    assertThat(keys(v)).containsExactly("sil.error.usr.required", "results.error.usr.bgc.partial.entry");

    Violations v2 = new Violations();
    Trt530Rules.formRules(v2, "R1", IDF, b -> null);
    assertThat(keys(v2)).containsExactly("results.web.error.invalid.value");
  }

  @Test
  void b2AlphanumericChain() {
    Violations v = new Violations();
    Trt530Rules.formRules(v, "R1", new BecFields("ID-F", "", "", "", "", "", ""), b -> b);
    assertThat(keys(v)).containsExactly("sil.error.usr.field.notAlphaNumeric");
  }

  @Test
  void packageRulesStoreTheCanonicalBec() {
    BecFields canonical = new BecFields("IDF", "dk", "1", "", "", "", "");
    Violations v = new Violations();
    BecFields stored = Trt530Rules.packageRules(v, "R1", 1817L, new BecFields("idf", "DK", "1", "", "", "", ""),
        b -> canonical);
    assertThat(keys(v)).isEmpty();
    assertThat(stored).isEqualTo(canonical);
  }

  @Test
  void packageRulesMandatoriesAndBadBec() {
    Violations v = new Violations();
    Trt530Rules.packageRules(v, "R1", null, IDF, b -> null);
    assertThat(keys(v)).containsExactly("sil.error.usr.required", "results.web.usr.database.record.badBEC");
    Violations v2 = new Violations();
    Trt530Rules.packageRules(v2, "R1", 1L, new BecFields("IDF", "dk", "", "", "01", "", ""), b -> null);
    assertThat(keys(v2)).containsExactly("results.web.usr.database.record.badBECSiteSeries");
  }

  @Test
  void validateRemoveRefusesWhileActivitiesExist() {
    assertThat(Trt530Rules.noChildren(2).key()).isEqualTo("results.web.usr.database.record.treatmentRegimeChildrenExist");
    assertThat(Trt530Rules.noChildren(0)).isNull();
  }

  @Test
  void userPermissionIsSystemAdminOrDistrictJurisdictionAndMinistryOnly() {
    UserContext district = new UserContext("IDIR\\D", "RESULTS_UPDATE", true, 10L, "D", "", "");
    UserContext region = new UserContext("IDIR\\R", "RESULTS_UPDATE", true, 99L, "R", "", "");
    UserContext licensee = new UserContext("BCEID\\L", "RESULTS_UPDATE", false, null, "", "00010001", "00");
    assertThat(Trt530Access.canMaintain(district, false, 10L)).isTrue();
    assertThat(Trt530Access.canMaintain(district, false, 11L)).isFalse();
    assertThat(Trt530Access.canMaintain(district, true, 11L)).isTrue();
    assertThat(Trt530Access.canMaintain(region, false, 11L)).isTrue();
    assertThat(Trt530Access.canMaintain(licensee, true, 11L)).isFalse();
    assertThatThrownBy(() -> Trt530Access.requireMaintain(district, false, 11L))
        .isInstanceOf(BusinessRuleException.class);
  }
}
