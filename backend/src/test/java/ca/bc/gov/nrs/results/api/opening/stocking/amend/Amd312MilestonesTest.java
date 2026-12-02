package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Milestones.Row;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS_MILESTONES derive / CALCULATE_OBLIGATION_IND / REGEN_NO_REGEN_EDIT and the declared functions. */
class Amd312MilestonesTest {

  private static final LocalDate D = LocalDate.of(2015, 6, 1);

  @Test
  void deriveReadsEachMilestoneType() {
    Amd312Milestones.Derived d = Amd312Milestones.derive(List.of(
        new Row("RG", null, new BigDecimal(3), "Y", D, "IDIR\\X"),
        new Row("FG", new BigDecimal(5), new BigDecimal(15), null, null, null),
        new Row("PH", new BigDecimal(9), new BigDecimal(9), null, null, null)));
    assertThat(d.obligationInd()).isEqualTo("Y");
    assertThat(d.regenDelay()).isEqualByComparingTo("3");
    assertThat(d.regenDeclared()).isEqualTo(D);
    assertThat(d.fgLate()).isEqualByComparingTo("15");
    assertThat(d.nrEarly()).isNull();
  }

  @Test
  void obligationIsNoOnlyWithAnNrMilestone() {
    assertThat(Amd312Milestones.obligationInd(List.of())).isEqualTo("Y");
    assertThat(Amd312Milestones.obligationInd(List.of(new Row("NR", null, null, null, null, null)))).isEqualTo("N");
  }

  @Test
  void declaredFunctionsLookAtTheIndicatorOnly() {
    List<Row> rows = List.of(new Row("FG", null, null, "Y", null, null), new Row("RG", null, null, "N", D, "U"));
    assertThat(Amd312Milestones.freeGrowingDeclared(rows)).isTrue();
    assertThat(Amd312Milestones.regenerationDeclared(rows)).isFalse();
  }

  @Test
  void regenNoRegenEditTreatsAnyIndicatorWithDateAndUserAsDeclared() {
    List<Row> rg = List.of(new Row("RG", null, null, "N", D, "U"));
    assertThat(Amd312Milestones.regenNoRegenEdit(rg, "Y", "N"))
        .isEqualTo(RuleViolation.error("results.web.usr.database.record.MilestoneNR"));
    assertThat(Amd312Milestones.regenNoRegenEdit(rg, "Y", "Y")).isNull();
    List<Row> nr = List.of(new Row("NR", null, null, "Y", D, "U"));
    assertThat(Amd312Milestones.regenNoRegenEdit(nr, "N", "Y"))
        .isEqualTo(RuleViolation.error("results.web.usr.database.record.MilestoneRG"));
    assertThat(Amd312Milestones.regenNoRegenEdit(List.of(new Row("NR", null, null, "Y", D, null)), "N", "Y")).isNull();
  }
}
