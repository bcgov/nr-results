package ca.bc.gov.nrs.results.api.projects;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS_SILVICULTURE_PROJECT.validate and the add / change defaults. */
class SilvProjectRulesTest {

  private static final SilvProjectRules.ActivityCounts NONE = new SilvProjectRules.ActivityCounts(0, 0);
  private static final SilvProjectRules.ActivityCounts HALF = new SilvProjectRules.ActivityCounts(2, 1);
  private static final SilvProjectRules.ActivityCounts ALL = new SilvProjectRules.ActivityCounts(2, 2);

  private static SilvProjectRules.Values values(String client, String status) {
    return new SilvProjectRules.Values("PL", null, 10L, "0001", null, status, client, LocalDate.of(2020, 5, 1), null,
        null, null, null, null, "HA");
  }

  private static List<String> keys(List<RuleViolation> v) {
    return v.stream().map(RuleViolation::key).toList();
  }

  @Test
  void derivedFiscalYearEndsInMarch() {
    assertThat(SilvProjectRules.derivedFiscalYear(null, LocalDate.of(2020, 4, 1))).isEqualTo(BigDecimal.valueOf(2021));
    assertThat(SilvProjectRules.derivedFiscalYear(null, LocalDate.of(2020, 3, 31))).isEqualTo(BigDecimal.valueOf(2020));
    assertThat(SilvProjectRules.derivedFiscalYear(BigDecimal.ONE, LocalDate.of(2020, 5, 1))).isEqualTo(BigDecimal.ONE);
    assertThat(SilvProjectRules.derivedFiscalYear(null, null)).isNull();
  }

  @Test
  void mandatoriesInLegacyOrderThenContractor() {
    List<RuleViolation> out = new ArrayList<>();
    SilvProjectRules.mandatories(new SilvProjectRules.Values(null, null, null, null, null, null, null, null, null,
        null, null, null, null, null), HALF, out);
    assertThat(out).extracting(v -> v.args().isEmpty() ? v.key() : v.args().get(0))
        .containsExactly("Project Type", "Org Unit", "Project Sequence", "Start Date", "Unit Bid Code",
            "results.web.usr.database.record.Proj.Cntrctr");
    List<RuleViolation> ok = new ArrayList<>();
    SilvProjectRules.mandatories(values(null, "PLN"), NONE, ok);
    assertThat(ok).isEmpty();
  }

  @Test
  void duplicateIgnoresTheProjectItself() {
    assertThat(SilvProjectRules.duplicate(5L, 5L)).isNull();
    assertThat(SilvProjectRules.duplicate(5L, null)).isNull();
    assertThat(SilvProjectRules.duplicate(null, 7L).key()).isEqualTo("results.web.usr.database.record.ProjDup");
    assertThat(SilvProjectRules.duplicate(5L, 7L).key()).isEqualTo("results.web.usr.database.record.ProjDup");
  }

  @Test
  void statusRulesOnlyWhenTheStatusChanged() {
    List<RuleViolation> unchanged = new ArrayList<>();
    SilvProjectRules.status("COM", "COM", HALF, unchanged);
    assertThat(unchanged).isEmpty();
    List<RuleViolation> a = new ArrayList<>();
    SilvProjectRules.status("CAN", "PLN", HALF, a);
    assertThat(keys(a)).containsExactly("results.web.error.project.status.notCompleteCancelled");
    List<RuleViolation> b = new ArrayList<>();
    SilvProjectRules.status("ACT", "PLN", ALL, b);
    assertThat(keys(b)).containsExactly("results.web.error.project.status.notPlannedActive");
    List<RuleViolation> c = new ArrayList<>();
    SilvProjectRules.status("COM", null, NONE, c);
    assertThat(keys(c)).containsExactly("results.web.error.project.status.notActiveComplete");
  }

  @Test
  void adminZoneAndStartDateNeedOrgAndZone() {
    assertThat(SilvProjectRules.adminZone(10L, "A", false).key())
        .isEqualTo("results.web.usr.database.record.AdmZnOrg");
    assertThat(SilvProjectRules.adminZone(10L, null, false)).isNull();
    assertThat(SilvProjectRules.startDate(10L, "A", 1).key())
        .isEqualTo("results.web.usr.database.record.Proj.StartDt");
    // Legacy's copy/paste condition: no start-date check without an admin zone.
    assertThat(SilvProjectRules.startDate(10L, null, 3)).isNull();
  }

  @Test
  void addDefaultsDeriveTheYearAndPlanned() {
    SilvProjectRules.Values v = SilvProjectRules.addDefaults(values(null, null));
    assertThat(v.fiscalYear()).isEqualTo(BigDecimal.valueOf(2021));
    assertThat(v.projectStatusCode()).isEqualTo("PLN");
  }

  @Test
  void changeDefaultsCompleteAProjectWhoseActivitiesAreAllDone() {
    assertThat(SilvProjectRules.changeStatus("ACT", "ACT", ALL)).isEqualTo("COM");
    assertThat(SilvProjectRules.changeStatus("PLN", "PLN", HALF)).isEqualTo("PLN");
    assertThat(SilvProjectRules.changeStatus("CAN", "CAN", ALL)).isEqualTo("CAN");
    // The user changed it: kept (validate_status judged it).
    assertThat(SilvProjectRules.changeStatus("ACT", "PLN", ALL)).isEqualTo("ACT");
    assertThat(SilvProjectRules.changeStatus(null, "PLN", NONE)).isEqualTo("PLN");
  }

  @Test
  void removeNeedsNoActivitiesAndNotActiveOrComplete() {
    List<RuleViolation> out = new ArrayList<>();
    SilvProjectRules.remove(2, "ACT", out);
    assertThat(keys(out)).containsExactly("results.web.usr.database.record.childrenExist",
        "results.web.usr.database.record.ProjDelStatus");
    assertThat(out.get(0).args()).containsExactly("Project", "Activities");
    List<RuleViolation> ok = new ArrayList<>();
    SilvProjectRules.remove(0, "PLN", ok);
    assertThat(ok).isEmpty();
  }
}
