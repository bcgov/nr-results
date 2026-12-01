package ca.bc.gov.nrs.results.api.projects;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import org.junit.jupiter.api.Test;

/** MaintainProjectsValidationManager and MaintainProjectsButtonManager.getUserPermission. */
class Proj525RulesTest {

  private static Proj525Requests.Save save(String seq, String view, String start, String overhead, String status) {
    return new Proj525Requests.Save("10", "PL", seq, "", "", "", status, view, start, "", "HA", "", overhead, null);
  }

  private static List<String> keys(Violations v) {
    try {
      v.throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations().stream().map(RuleViolation::key).toList();
    }
  }

  @Test
  void goNeedsAFullProjectId() {
    assertThat(Proj525Rules.go("").key()).isEqualTo("sil.error.usr.required");
    assertThat(Proj525Rules.go("PL2004DCR").key()).isEqualTo("results.web.error.usr.field.invalidProjectId");
    assertThat(Proj525Rules.go("PL2004DCR0001")).isNull();
  }

  @Test
  void saveRunsEveryValidator() {
    Proj525Requests.Save r = new Proj525Requests.Save("", "", "", "", "", "", "", "2021-01-01", "2020-01-01", "",
        "", "", "1.234", null);
    assertThat(keys(Proj525Rules.save(r, "-1", List.of()))).containsExactly(
        "sil.web.error.field.client.invalid2", "sil.error.usr.required", "sil.error.usr.required",
        "sil.error.usr.required", "sil.error.usr.field.lessthanequal", "results.web.error.maxDecimalsExceeded",
        "sil.error.usr.required");
    assertThat(keys(Proj525Rules.save(save("0001", "", "2020-01-01", "", "PLN"), "", List.of()))).isEmpty();
  }

  @Test
  void sequenceIsRequiredAndAlphaNumeric() {
    assertThat(Proj525Rules.sequence(" ").args()).containsExactly("Project Number portion of Project ID");
    assertThat(Proj525Rules.sequence("00-1").key()).isEqualTo("sil.error.usr.field.notAlphaNumeric");
    assertThat(Proj525Rules.sequence("0A1")).isNull();
  }

  @Test
  void startDateIsRequiredAndInRange() {
    assertThat(keys(Proj525Rules.save(save("1", "", "", "", ""), "", List.of())))
        .containsExactly("sil.error.usr.required");
    assertThat(keys(Proj525Rules.save(save("1", "", "2051-01-01", "", ""), "", List.of())))
        .containsExactly("sil.error.usr.field.range");
  }

  @Test
  void contractorRequiredOnceAnActivityIsComplete() {
    assertThat(Proj525Rules.contractor("", List.of("", "2020-01-01")).args()).containsExactly("Contractor");
    assertThat(Proj525Rules.contractor("00012345", List.of("2020-01-01"))).isNull();
    assertThat(Proj525Rules.contractor("", List.of(""))).isNull();
  }

  @Test
  void statusCodeValidatorFirstFailureOnly() {
    assertThat(Proj525Rules.status("ACT", List.of()).key())
        .isEqualTo("results.web.error.project.status.notActiveComplete");
    assertThat(Proj525Rules.status("PLN", List.of("2020-01-01")).key())
        .isEqualTo("results.web.error.project.status.notPlannedActive");
    assertThat(Proj525Rules.status("PLN", List.of("2020-01-01", "")).key())
        .isEqualTo("results.web.error.project.status.notPlanned");
    assertThat(Proj525Rules.status("COM", List.of("2020-01-01", "")).key())
        .isEqualTo("results.web.error.project.status.notCompleteCancelled");
    assertThat(Proj525Rules.status("ACT", List.of("2020-01-01", ""))).isNull();
    assertThat(Proj525Rules.status("COM", List.of("2020-01-01"))).isNull();
  }

  @Test
  void unitBidPriceRules() {
    assertThat(keys(Proj525Rules.saveUnit("TRE", "1.00")))
        .containsExactly("results.web.error.project.unitBidPriceInvalid");
    assertThat(keys(Proj525Rules.saveUnit("HA", "x"))).containsExactly("sil.error.usr.numeric.float.type");
    assertThat(keys(Proj525Rules.saveUnit("HA", "1.234"))).containsExactly("results.web.error.maxDecimalsExceeded");
    assertThat(keys(Proj525Rules.saveUnit("HA", "-1"))).containsExactly("sil.error.usr.float.negative");
    assertThat(keys(Proj525Rules.saveUnit("HA", "12.50"))).isEmpty();
    assertThat(keys(Proj525Rules.saveUnit("TRE", ""))).isEmpty();
  }

  @Test
  void userPermissionAdminDistrictOrClient() {
    UserContext district = new UserContext("IDIR\\D", "RESULTS_UPDATE", true, 10L, "D", "", "");
    UserContext region = new UserContext("IDIR\\R", "RESULTS_UPDATE", true, 3L, "R", "", "");
    UserContext licensee = new UserContext("BCEID\\L", "RESULTS_UPDATE", false, null, "", "00012345", "00");
    assertThat(Proj525Rules.userPermission(district, false, "10")).isTrue();
    assertThat(Proj525Rules.userPermission(district, false, "11")).isFalse();
    assertThat(Proj525Rules.userPermission(district, true, "11")).isTrue();
    assertThat(Proj525Rules.userPermission(region, false, "11")).isTrue();
    assertThat(Proj525Rules.userPermission(licensee, false, "11")).isTrue();
  }
}
