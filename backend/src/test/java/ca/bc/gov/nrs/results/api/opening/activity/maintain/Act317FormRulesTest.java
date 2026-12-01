package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import static ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Fixtures.loaded;
import static ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Fixtures.planned;
import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Results317ValidationManager / Results317MntActRsltsForm (docs/legacy/business-rules-java.md "Results317",
 * S1-S47 and P1-P12) and forceFormats (R317F 656-765).
 */
class Act317FormRulesTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
  private static final Map<String, List<CodeEntry>> LISTS = Map.of(
      "results.lookup.baseCodes", List.of(new CodeEntry("SU", "Survey", "1900-01-01", "9999-12-31")),
      "results.lookup.techniqueCodes", List.of(new CodeEntry("OLD", "Old", "1900-01-01", "2000-01-01")),
      "results.lookup.methodCodes", List.of(),
      "results.lookup.silvObjectiveCodes", List.of(),
      "results.lookup.silvFundSrceCodes", List.of());

  private static List<RuleViolation> run(Act317Fixtures.SaveBuilder b) {
    return run(b.form(), "10.0");
  }

  private static List<RuleViolation> run(Act317Form f, String nar) {
    return Act317FormRules.validate(f, nar, new Act317FormRules.Codes(LISTS::get, null), TODAY);
  }

  private static List<String> keys(List<RuleViolation> v) {
    return v.stream().map(RuleViolation::key).toList();
  }

  @Test
  void validPlannedActivityHasNoErrors() {
    assertThat(run(planned())).isEmpty();
  }

  @Test
  void s1BaseRequiredThenS2NotDnInOneChain() {
    var b = planned();
    b.base = "";
    assertThat(run(b).get(0)).isEqualTo(RuleViolation.fieldError("silvBaseCode", "sil.error.usr.required",
        "Activity Base"));
    b.base = "DN";
    assertThat(run(b).get(0)).isEqualTo(RuleViolation.fieldError("silvBaseCode",
        "results.web.error.user.cannotBeEntered.specific", "Activity Base", "DN"));
  }

  @Test
  void s3ActualCostRequiredOnlyForCostFundsOnCompletedActivities() {
    var b = new Act317Fixtures.SaveBuilder();
    b.base = "SU";
    b.newActivityType = "COMPLETE";
    b.completionDate = "2026-01-01";
    b.treatmentAmount = "1";
    b.fund = "frp";
    assertThat(keys(run(b))).containsExactly("sil.error.usr.required");
    assertThat(run(b).get(0).args()).containsExactly("Actual Cost");
    b.fund = "FIL";
    assertThat(run(b)).isEmpty();
    // A planned activity (no completion date, PLANNED) never needs it.
    var p = planned();
    p.fund = "GFS";
    assertThat(run(p)).isEmpty();
    // newActivityType COMPLETE alone makes it completed.
    p.newActivityType = "COMPLETE";
    assertThat(keys(run(p))).contains("sil.error.usr.required");
  }

  @Test
  void s4OneOfPlannedOrCompletionDateWithLegacyDoubleSpacedLabels() {
    var b = planned();
    b.plannedDate = "";
    b.plannedAmount = "";
    assertThat(run(b)).containsExactly(RuleViolation.fieldError("plannedDate", "sil.error.usr.field.or",
        "Planned Date ", "Completion Date "));
  }

  @Test
  void s5s6s8CompletionDateFormatFutureAndYearRange() {
    var b = new Act317Fixtures.SaveBuilder();
    b.base = "SU";
    b.treatmentAmount = "1";
    b.fund = "FIL";
    b.completionDate = "2026/01/01";
    assertThat(keys(run(b))).containsExactly("sil.error.usr.date.format.general");
    b.completionDate = "2026-12-01";
    assertThat(run(b)).containsExactly(RuleViolation.fieldError("completionDate",
        "sil.error.usr.field.lessthanequal", "Completion Date", "Today's Date"));
    b.completionDate = "1899-12-01";
    assertThat(run(b)).containsExactly(RuleViolation.fieldError("completionDate", "sil.error.usr.field.range",
        "Completion Date Year", "1900", "2050"));
  }

  @Test
  void s10DuplicateObjectivesCaseSensitive() {
    var b = planned();
    b.obj1 = "TI";
    b.obj3 = "TI";
    assertThat(keys(run(b))).containsExactly("sil.error.usr.field.duplicateEntries");
    b.obj3 = "ti";
    assertThat(run(b)).isEmpty();
  }

  @Test
  void s11to16AmountsAreSeparateRegistrations() {
    var b = planned();
    b.plannedAmount = "0.05";
    assertThat(keys(run(b))).containsExactly("results.web.error.maxDecimalsExceeded", "sil.error.usr.field.range");
    b.plannedAmount = "abc";
    assertThat(keys(run(b))).containsExactly("sil.error.usr.numeric.float.type");
  }

  @Test
  void s18to21CostsAfterCommasAreStripped() {
    var b = planned();
    b.plannedCost = "1,234";
    assertThat(run(b)).isEmpty();
    b.plannedCost = "1000000000";
    assertThat(keys(run(b))).containsExactly("sil.error.usr.field.range");
    b.plannedCost = "3000000000";
    assertThat(keys(run(b))).containsExactly("sil.error.usr.field.range", "sil.error.usr.numeric.int.type");
    b.plannedCost = "12.5";
    assertThat(keys(run(b))).containsExactly("sil.error.usr.numeric.int.type");
  }

  @Test
  void s22toS25PairsInLegacyOrder() {
    var b = planned();
    b.plannedAmount = "";
    b.actualCost = "5";
    assertThat(run(b)).extracting(RuleViolation::args).containsExactly(List.of("Planned Date", "Planned Amount"),
        List.of("Completion Date", "Actual Cost($)"));
    var c = new Act317Fixtures.SaveBuilder();
    c.base = "SU";
    c.completionDate = "2026-01-01";
    c.fund = "FIL";
    c.plannedCost = "4";
    assertThat(run(c)).extracting(RuleViolation::args).containsExactly(
        List.of("Completion Date", "Treated Amount"), List.of("Planned Date", "Planned Cost($)"));
  }

  @Test
  void s26ProjectIdIsUpperCasedThenChecked() {
    var b = planned();
    b.projectId = "pl2006dcr0005";
    assertThat(b.form().projectId()).isEqualTo("PL2006DCR0005");
    assertThat(run(b)).isEmpty();
    assertThat(Act317FormRules.projectId("PL20", "Project Id").key())
        .isEqualTo("results.web.error.usr.field.partialProjectId");
    assertThat(Act317FormRules.projectId("P1", "Project Id").args()).containsExactly("Project Id (Base Code)");
    assertThat(Act317FormRules.projectId("PL20X6", "Project Id").args()).containsExactly("Project Id (Year)");
    assertThat(Act317FormRules.projectId("PL20061CR", "Project Id").args()).containsExactly("Project Id (Org Unit)");
    assertThat(Act317FormRules.projectId("PL2006DCR00-5", "Project Id").args())
        .containsExactly("Project Id (Sequence)");
  }

  @Test
  void s27CompletionDateMandatoryForSavedCompletedPlanting() {
    var b = planned();
    b.base = "PL";
    Act317Form f = Act317Form.of(b.build(), loaded(9L, "PL", "Y", "2026-05-01", "10.5", "", ""), true);
    assertThat(keys(run(f, "10"))).contains("sil.error.usr.required");
  }

  @Test
  void s28TotalStemsTiedToBasePsNotPr() {
    var b = planned();
    b.base = "PR";
    b.stemsToPrune = "10";
    assertThat(run(b)).isEmpty();
    b.base = "PS";
    assertThat(keys(run(b))).contains("results.web.error.activity.stemsTotal.required");
  }

  @Test
  void s29s30RequiredPairsForAnyBase() {
    var b = planned();
    b.interTreeMin = "2";
    b.surveyMinPlots = "3";
    assertThat(keys(run(b))).containsExactly("results.web.error.activity.intertreeTarget.required",
        "results.web.error.activity.noOfPlots.required");
  }

  @Test
  void s31s32PlantedTotalsAgainstNarAndDsCap() {
    var b = planned();
    b.base = "PL";
    b.row("PLI", "20000", "", "Y", "", "", "").row("PLI", "15000", "", "Y", "", "", "");
    assertThat(keys(run(b.form(), "10.0"))).containsExactly("results.web.error.activity.total_planted.exceeds.nar");
    assertThat(run(b.form(), "")).isEmpty(); // NAR blank: skipped (R10)
    var d = planned();
    d.base = "DS";
    d.row("PLI", "99999", "", "N", "", "", "").row("PLI", "1", "", "N", "", "", "");
    assertThat(keys(run(d.form(), "10"))).containsExactly("results.web.error.activity.total_planted.exceeds");
    assertThat(run(d.form(), "")).isEmpty(); // legacy parsed the NAR first, for DS too
  }

  @Test
  void s33toS46ChainsStopAtTheFirstError() {
    var b = planned();
    b.interTreeTarget = "-1.55";
    b.maxTreesPerPlot = "x";
    b.pruningMinCrownPct = "101";
    assertThat(run(b)).extracting(RuleViolation::key).containsExactly("sil.error.usr.float.negative",
        "sil.error.usr.numeric.int.type", "sil.error.usr.field.range");
  }

  @Test
  void s36CompletedPlantingNeedsStockUnlessCgSeOrLayot() {
    var b = new Act317Fixtures.SaveBuilder();
    b.base = "PL";
    b.completionDate = "2026-01-01";
    b.treatmentAmount = "1";
    b.fund = "FIL";
    assertThat(keys(run(b))).containsExactly("results.web.error.seedlot.record.required");
    b.technique = "CG";
    assertThat(run(b)).isEmpty();
    b.technique = "PL";
    b.method = "LAYOT";
    assertThat(run(b)).isEmpty();
  }

  @Test
  void s47ExpiredCodesUnlessUnchangedFromLoad() {
    var b = planned();
    b.technique = "OLD";
    assertThat(run(b)).containsExactly(RuleViolation.fieldError("silvTechniqueCode", "sil.web.error.usr.code-expired",
        "Technique Codes", "OLD"));
    Act317Views.Activity l = new Act317Views.Activity(9L, "", "", "SU", "OLD", "", "", "", "", "", "", "2026-05-01",
        "N", "", "", "", "10.5", "HA", "", "", "N", "N", "", "", "", "", "", "", "", "", "", "", "", "", "", 1L,
        List.of());
    assertThat(Act317FormRules.validate(Act317Form.of(b.build(), l, true), "", new Act317FormRules.Codes(LISTS::get,
        l), TODAY)).isEmpty();
  }

  @Test
  void p1toP12RowRulesWithRowLabels() {
    var b = new Act317Fixtures.SaveBuilder();
    b.base = "PL";
    b.completionDate = "2026-01-01";
    b.treatmentAmount = "1";
    b.fund = "FIL";
    b.row("", "0", "5", "Y", "", "", "10");
    List<RuleViolation> v = run(b.form(), "");
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.required",
        "sil.error.usr.field.greaterthan", "sil.error.usr.field.greaterthanOrEqual", "sil.error.usr.field.range",
        "results.web.error.seedlot.required");
    assertThat(v.get(0).args()).containsExactly("Row 1: Species");
    assertThat(v.get(2).args()).containsExactly("Row 1: Number Planted", "Number Beyond Transfer Limit");
    assertThat(v.get(4).args()).containsExactly("1");
  }

  @Test
  void p3NegativeAndP7Mandatory() {
    var b = planned();
    b.base = "DS";
    b.row("PLI", "-3", "", "N", "", "12", "").row("PLI", "", "", "N", "", "12", "");
    List<RuleViolation> v = run(b.form(), "");
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.numeric.negativeNotAllowed",
        "sil.error.usr.required");
    assertThat(v.get(1).args()).containsExactly("Row 2: Number Planted");
  }

  @Test
  void p9LotNumberAfterPadding() {
    var b = planned();
    b.base = "PL";
    b.row("PLI", "10", "", "Y", "", "1a2", "");
    assertThat(keys(run(b.form(), ""))).containsExactly("sil.error.usr.lot_id.general");
  }

  @Test
  void lotNormalisation() {
    assertThat(Act317Form.lot("12")).isEqualTo("00012");
    assertThat(Act317Form.lot("v12")).isEqualTo("V1200");
    assertThat(Act317Form.lot(" 60012 ")).isEqualTo("60012");
    assertThat(Act317Form.lot("")).isEmpty();
  }

  @Test
  void rowsKeptOnlyForPlantingAndBlankRowsDroppedEvenWithCbst() {
    var b = planned();
    b.row("", "", "", "Y", "", "", "").row("PLI", "5", "", "Y", "", "", "").row("", "", "", "N", "2006DCR0001", "",
        "");
    assertThat(b.form().rows()).isEmpty(); // base SU
    b.base = "PL";
    assertThat(b.form().rows()).extracting(Act317Form.Row::silvTreeSpeciesCode).containsExactly("PLI");
  }

  @Test
  void locksBaseProjectAndPlannedFieldsOfASavedCompletedActivity() {
    var b = planned();
    b.base = "JS";
    b.projectId = "PL2006DCR0005";
    b.plannedDate = "2020-01-01";
    Act317Views.Activity l = loaded(9L, "SU", "Y", "2025-01-01", "3", "1,200", "SU2006DCR0001");
    Act317Form f = Act317Form.of(b.build(), l, false);
    assertThat(f.silvBaseCode()).isEqualTo("SU");
    assertThat(f.projectId()).isEqualTo("SU2006DCR0001");
    assertThat(f.plannedDate()).isEqualTo("2025-01-01");
    assertThat(f.plannedTreatmentCost()).isEqualTo("1200");
    assertThat(f.newActivityType()).isEmpty();
    assertThat(f.resultsInd()).isEqualTo("Y");
    // A planned saved activity keeps the typed planned values; project id editable for project roles.
    Act317Form g = Act317Form.of(b.build(), loaded(9L, "SU", "N", "2025-01-01", "3", "", ""), true);
    assertThat(g.plannedDate()).isEqualTo("2020-01-01");
    assertThat(g.projectId()).isEqualTo("PL2006DCR0005");
    // New activity without the project role: no project id.
    assertThat(Act317Form.of(b.build(), null, false).projectId()).isEmpty();
  }
}
