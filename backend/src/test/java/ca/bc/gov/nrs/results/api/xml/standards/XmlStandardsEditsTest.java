package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.SUBMITTED;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.bec;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.layer;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.rationale;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.spatial;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.spp;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.su;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311Dao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311MilestoneDao;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.OpeningFacts;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** RESULTS_STANDARDS edit_standard / edit_standard_amd / edit_standard_obligation / edit_ssid, regen_no_regen_edit. */
class XmlStandardsEditsTest {

  private final XmlStandardsDao dao = mock(XmlStandardsDao.class);
  private final XmlStandardsRules rules = mock(XmlStandardsRules.class);
  private final Su311Dao su311 = mock(Su311Dao.class);
  private final Su311MilestoneDao milestones = mock(Su311MilestoneDao.class);
  private final ValidateBgc bgc = mock(ValidateBgc.class);
  private final AuditService audit = mock(AuditService.class);
  private final XmlStandardsEdits edits = new XmlStandardsEdits(dao, rules, su311, milestones, bgc, audit);
  private final XmlStandardsState state = new XmlStandardsState();
  private String action = "U";

  @BeforeEach
  void setUp() {
    when(dao.openingFacts(any())).thenReturn(new OpeningFacts(44L, "FTML", new BigDecimal("100"), "N",
        LocalDate.of(2020, 1, 1)));
    when(rules.trueActionCode(any(), any(), any())).thenAnswer(i -> i.getArgument(1));
    when(bgc.validate(any())).thenAnswer(i -> i.getArgument(0));
    when(su311.regimeFacts(any())).thenReturn(new Su311Dao.RegimeFacts("APP", false, 0));
    when(su311.regimeCoversDistrict(any(), any())).thenReturn(true);
    when(milestones.derive(any())).thenReturn(
        new Su311MilestoneDao.Derived("Y", null, null, null, null, null, null, null, null));
  }

  private XmlStandardsEdits.Context ctx() {
    return new XmlStandardsEdits.Context(OPENING, action, 44L, null, "N", null, "00012345", SUBMITTED, 77L,
        "BCEID\\LICENSEE", state);
  }

  /** A valid existing SU with regime 100. */
  private SuRow existing() {
    SuRow s = with(su(1L, "A"), 100L, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
    state.sus.add(s);
    when(dao.suRegime(eq(1L), eq(false))).thenReturn(Optional.of(Optional.of(100L)));
    when(dao.existingMaxSoil(1L)).thenReturn(Optional.of(new BigDecimal("5")));
    return s;
  }

  private List<String> std(SuRow s, Long callSsu) {
    return texts(edits.editStandard(ctx(), s, callSsu));
  }

  @Nested
  class EditStandard {

    @Test
    void validExistingSuHasNoErrors() {
      assertThat(std(existing(), 1L)).isEmpty();
    }

    @Test
    void rationaleOver2000Is304() {
      SuRow s = rationale(existing(), "x".repeat(2001));
      assertThat(std(s, 1L)).containsExactly("304| Value: A");
    }

    @Test
    void zoneAndSubzoneMandatory() {
      SuRow s = bec(existing(), null, " ", null, null, null, null, null);
      assertThat(std(s, 1L)).contains("306| Value: ", "307| Value:  ");
    }

    @Test
    void frpa197AuditWhenMovingToAn197RegimeOutsideSpa() {
      action = "M";
      SuRow s = with(existing(), 200L, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      when(su311.isElection197(new BigDecimal("200"))).thenReturn(true);
      std(s, 1L);
      verify(audit).auditFrpa197RegimeChange(OPENING, 200L, 100L, "197", 77L, "N", "BCEID\\LICENSEE", false);
    }

    @Test
    void sitePlanAmendmentToARegimeOfAnotherFspIs318() {
      action = "A";
      when(rules.isSitePlanAmendment(OPENING, "A")).thenReturn(true);
      SuRow s = with(existing(), 200L, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      when(su311.fspIds(new BigDecimal("200"))).thenReturn(List.of("9"));
      assertThat(std(s, 1L)).containsExactly("318| Value: 200");
      verify(audit, never()).auditRegimeChange(anyLong(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void sitePlanAmendmentFromAnFspRegimeIsAuditedSpa() {
      action = "A";
      when(rules.isSitePlanAmendment(OPENING, "A")).thenReturn(true);
      SuRow s = with(existing(), 200L, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      when(su311.fspIds(new BigDecimal("100"))).thenReturn(List.of("9"));
      assertThat(std(s, 1L)).isEmpty();
      verify(audit).auditRegimeChange(OPENING, 200L, 100L, "SPA", 77L, "N", "BCEID\\LICENSEE", false);
    }

    @Test
    void regimeChangeOnFreeGrowingSuIs320EvenWhenOmitted() {
      SuRow s = with(existing(), null, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      when(su311.freeGrowingDeclared(1L)).thenReturn(true);
      assertThat(std(s, 1L)).containsExactly("320| SU: A");
    }

    @Test
    void newSuWithoutSoilIs310AndUnderVariationIs271() {
      action = "V";
      SuRow s = with(su(2L, "B"), 100L, new BigDecimal("10"), null, null, null, null, null);
      state.sus.add(s);
      assertThat(std(s, null)).containsExactly("310| Value: ", "271| SU: B Regime: 100");
    }

    @Test
    void duplicateLabelIs72() {
      SuRow s = existing();
      state.sus.add(with(su(2L, "A"), 100L, BigDecimal.ONE, BigDecimal.ONE, null, null, null, null));
      assertThat(std(s, 1L)).containsExactly("72| Value: A");
    }

    @Test
    void amendmentWithoutRegimeAndCompleteLayersIs247() {
      action = "A";
      SuRow s = with(existing(), null, new BigDecimal("10"), new BigDecimal("5"), null, null, null, 3);
      assertThat(std(s, 1L)).contains("247| SU: A");
      // A complete layer/species on the SU satisfies it.
      state.sus.set(0, s);
      state.layers.add(layer(1L, "A", "I", 9L));
      state.species.add(spp(1L, "A", "I", 9L, "FDC", "Y", "1.5"));
      assertThat(std(s, 1L)).doesNotContain("247| SU: A");
    }

    @Test
    void newSuInAnAmendmentIs234() {
      SuRow s = with(su(2L, "B"), 100L, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      state.sus.add(s);
      when(su311.amendmentHasLabel(OPENING, "B")).thenReturn(true);
      assertThat(std(s, null)).containsExactly("234| SU: B");
    }

    @Test
    void spatialRequiredIs205() {
      SuRow s = existing();
      when(dao.spatialRequiredDate("FTML")).thenReturn(LocalDate.of(2008, 1, 1));
      assertThat(std(s, 1L)).containsExactly("205| Value: Category FTML Spatial Required As Of 2008-01-01");
      assertThat(std(spatial(s), 1L)).isEmpty();
    }

    @Test
    void oldOpeningWithOldMapImageIsNotSpatialRequired() {
      when(dao.openingFacts(any())).thenReturn(new OpeningFacts(44L, "FTML", new BigDecimal("100"), "N",
          LocalDate.of(2003, 1, 1)));
      when(dao.spatialRequiredDate("FTML")).thenReturn(LocalDate.of(2008, 1, 1));
      assertThat(std(existing(), 1L)).isEmpty();
    }

    @Test
    void variationRegimeChangeIs262() {
      action = "V";
      SuRow s = with(existing(), 200L, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      assertThat(std(s, 1L)).containsExactly("262| SU: A Regime: 200");
    }

    @Test
    void sitePlanAmendmentWithoutRegimeIs267() {
      action = "A";
      when(rules.isSitePlanAmendment(OPENING, "A")).thenReturn(true);
      SuRow s = with(existing(), null, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      assertThat(std(s, 1L)).contains("267| SU: A Regime: ");
    }

    @Test
    void minorAmendmentRegimeChangeOnFreeGrowingIs75() {
      action = "M";
      SuRow s = with(existing(), 200L, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      when(su311.freeGrowingDeclared(1L)).thenReturn(true);
      assertThat(std(s, 1L)).containsExactly("320| SU: A", "75| SU: A Regime: 200");
    }

    @Test
    void netAreaRules() {
      SuRow neg = with(existing(), 100L, new BigDecimal("-1"), new BigDecimal("5"), null, null, null, null);
      assertThat(std(neg, 1L)).containsExactly("76| SU: A Net Area: -1");
      SuRow missing = with(neg, 100L, null, new BigDecimal("5"), null, null, null, null);
      assertThat(std(missing, 1L)).containsExactly("76| SU: A Net Area: not submitted");
      when(rules.intentionIsUpdateOnly(any(), any())).thenReturn(true);
      assertThat(std(missing, 1L)).isEmpty();
    }

    @Test
    void netAreaOverGrossIs77And196() {
      SuRow s = with(existing(), 100L, new BigDecimal("100.5"), new BigDecimal("5"), null, null, null, null);
      state.sus.set(0, s);
      assertThat(std(s, 1L)).containsExactly("77| SU: A Net Area: 100.5",
          "196| SU: A Total Net Area: 100.5 Opening Gross Area: 100");
    }

    @Test
    void unknownGrossAreaFailsTheTotal() {
      when(dao.openingFacts(any())).thenReturn(new OpeningFacts(44L, "FTML", null, "N", LocalDate.of(2020, 1, 1)));
      assertThat(std(existing(), 1L)).containsExactly("196| SU: A Total Net Area: 10 Opening Gross Area: ");
    }

    @Test
    void badBecIs78Or134() {
      SuRow s = bec(existing(), "CWH", "zz", null, null, null, null, null);
      when(bgc.validate(any())).thenReturn(null);
      assertThat(std(s, 1L)).containsExactly("78| SU: A Zone: CWH Subzone: zz Variant:  Phase: ");
      SuRow series = bec(s, "CWH", "vm", "1", null, "01", null, null);
      assertThat(std(series, 1L)).containsExactly(
          "134| SU: A Zone: CWH Subzone: vm Variant: 1 Phase:  Site Series: 01 Series Phase:  Seral:");
    }

    @Test
    void variationWithoutBecIs286() {
      action = "V";
      SuRow s = bec(existing(), null, null, null, null, null, null, null);
      assertThat(std(s, 1L)).contains("286| SU: A");
    }

    @Test
    void subzoneWithoutZoneIs79AndSitePlanCategoryNeedsBoth113() {
      SuRow s = with(bec(su(2L, "B"), null, "vm", null, null, null, null, null), 100L, BigDecimal.ONE,
          BigDecimal.ONE, null, null, null, null);
      state.sus.add(s);
      when(su311.sitePlanCategory("FTML")).thenReturn(true);
      assertThat(std(s, null)).contains("79| SU: B Subzone: vm", "113| SU: B Category: FTML");
    }

    @Test
    void soilRules80And199And311() {
      SuRow over = with(existing(), 100L, new BigDecimal("10"), new BigDecimal("100.5"), null, null, null, null);
      assertThat(std(over, 1L)).containsExactly("80| SU: A Soil Dist %: 100.5", "199| SU: A Soil Dist %: 100.5");
      SuRow zero = with(over, 100L, new BigDecimal("10"), null, null, null, null, null);
      assertThat(std(zero, 1L)).containsExactly("311| SU: A Max Soil Dist %: ");
      action = "M";
      assertThat(std(over, 1L)).isEmpty();
    }

    @Test
    void newSuWithoutRegimeOnNonExemptOpeningIs81() {
      SuRow s = with(su(2L, "B"), null, BigDecimal.ONE, BigDecimal.ONE, null, null, null, null);
      state.sus.add(s);
      assertThat(std(s, null)).containsExactly("81| SU: B");
    }

    @Test
    void editSsidErrorsCarryTheNumericSsuId() {
      SuRow s = existing();
      when(su311.regimeFacts(any())).thenReturn(new Su311Dao.RegimeFacts("DFT", true, 2));
      when(su311.regimeCoversDistrict(any(), any())).thenReturn(false);
      // An existing SU under 'U' with the same regime is not "changed": no 110 / 172.
      assertThat(std(s, 1L)).containsExactly("109| SU: 1 Regime: 100", "174| SU: 1 Regime: 100");
      when(su311.regimeFacts(any())).thenReturn(null);
      assertThat(std(s, 1L)).containsExactly("82| SU: 1 Regime: 100");
    }

    @Test
    void insertActionChecksExpiryAndClient() {
      action = "I";
      SuRow s = with(su(2L, "B"), 100L, BigDecimal.ONE, BigDecimal.ONE, null, null, null, null);
      state.sus.add(s);
      when(su311.regimeFacts(any())).thenReturn(new Su311Dao.RegimeFacts("APP", true, 1));
      assertThat(std(s, null)).containsExactly("110| SU:  Regime: 100", "172| SU:  Regime: 100");
    }
  }

  @Nested
  class EditStandardAmd {

    private List<String> amd(SuRow s, Long callSsu) {
      return texts(edits.editStandardAmd(ctx(), s, OPENING, callSsu));
    }

    @Test
    void firstAmendmentTreatsEverySuAsNew() {
      action = "A";
      SuRow s = with(su(1L, "A"), null, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      state.sus.add(s);
      assertThat(amd(s, null)).containsExactly("81| SU: A");
    }

    @Test
    void amendmentRules() {
      action = "A";
      SuRow s = with(bec(su(1L, "A"), null, null, null, null, null, null, null), null, null,
          new BigDecimal("150"), null, null, null, null);
      state.sus.add(s);
      when(dao.suRegime(eq(1L), eq(true))).thenReturn(Optional.of(Optional.of(100L)));
      when(dao.spatialRequiredDate("FTML")).thenReturn(LocalDate.of(2008, 1, 1));
      assertThat(amd(s, 1L)).containsExactly("247| SU: A",
          "205| Value: Category FTML Spatial Required As Of 2008-01-01", "76| SU: A Net Area: not submitted",
          "306| Value: ", "307| Value: ", "80| SU: A Soil Dist %: 150");
    }

    @Test
    void regenDueDatePassedIs198AndFreeGrowingIs75() {
      action = "A";
      SuRow s = with(su(1L, "A"), 200L, new BigDecimal("10"), new BigDecimal("5"), null, null, null, null);
      state.sus.add(s);
      when(dao.suRegime(eq(1L), eq(true))).thenReturn(Optional.of(Optional.of(100L)));
      when(dao.rgDueLateDate(1L)).thenReturn(LocalDate.of(2010, 6, 30));
      when(su311.freeGrowingDeclared(1L)).thenReturn(true);
      assertThat(amd(s, 1L)).containsExactly("75| SU: A Regime: 200", "198| SU: A Regen Date: 2010-06-30");
    }

    @Test
    void becOnlyValidatedWithAZone() {
      action = "A";
      SuRow s = bec(with(su(1L, "A"), 100L, BigDecimal.ONE, BigDecimal.ONE, null, null, null, null), null, "vm",
          null, null, null, null, null);
      state.sus.add(s);
      when(dao.suRegime(eq(1L), eq(true))).thenReturn(Optional.of(Optional.of(100L)));
      when(bgc.validate(any())).thenReturn(null);
      assertThat(amd(s, 1L)).containsExactly("306| Value: ", "79| SU: A Subzone: vm");
    }
  }

  @Nested
  class Obligation {

    @Test
    void obligationRules() {
      SuRow s = with(su(1L, "A"), null, null, null, "Y", null, 20, null);
      assertThat(texts(edits.editStandardObligation(s))).containsExactly("314| Value: ", "315| Value: ");
      SuRow early = with(su(1L, "A"), null, null, null, "N", 3, 20, 15);
      assertThat(texts(edits.editStandardObligation(early))).containsExactly(
          "224| Value: SU A Early Offset Years 20 Late Offset Years 15",
          "225| Value: SU A Regen Obligation N Regen Offset Years 3");
    }

    @Test
    void declaredMilestonesLockTheirOffsets() {
      SuRow s = with(su(1L, "A"), 100L, null, null, "Y", 4, 10, 18);
      when(milestones.derive(1L)).thenReturn(new Su311MilestoneDao.Derived("Y", 3, "2020-01-01", 11, 18,
          "2021-01-01", 5, 6, "2019-01-01"));
      assertThat(texts(edits.editStandardObligation(s))).containsExactly(
          "268| Value: SU A No Regen Offset Years 10/18 Current No Regen Offsets 5/6",
          "269| Value: SU A Regen Offset Years 4 Current Regen Offset 3",
          "270| Value: SU A FG Offset Years 10/18 Current FG Offsets 11/18");
      when(su311.isElection197(new BigDecimal("100"))).thenReturn(true);
      assertThat(texts(edits.editStandardObligation(s))).hasSize(2);
    }

    @Test
    void regenNoRegenMapsTo240() {
      SuRow s = with(su(1L, "A"), null, null, null, "N", null, null, null);
      when(milestones.regenNoRegenEdit(1L, "N", "Y"))
          .thenReturn(RuleViolation.error("results.web.usr.database.record.MilestoneRG"));
      assertThat(texts(edits.regenNoRegenEdit(s, "Y"))).containsExactly("240| Value: Regen Obligation=true");
      assertThat(edits.regenNoRegenEdit(s, null)).isEmpty();
    }
  }

  @Test
  void openingValuesPreferTheTempRow() {
    XmlStandardsEdits.Context c = new XmlStandardsEdits.Context(OPENING, "U", 55L, "FTSBF", "Y",
        new BigDecimal("7.5"), null, SUBMITTED, 77L, "X", state);
    XmlStandardsEdits.OpeningValues v = edits.openingValues(OPENING, c);
    assertThat(v).isEqualTo(new XmlStandardsEdits.OpeningValues(55L, "FTSBF", "Y", new BigDecimal("7.5"),
        LocalDate.of(2020, 1, 1).atStartOfDay()));
    when(dao.openingFacts(any())).thenReturn(OpeningFacts.NONE);
    assertThat(edits.openingValues(OPENING, c).approve()).isEqualTo(SUBMITTED);
  }

  @Test
  void becFieldsAreValidatedAsStored() {
    edits.editStandard(ctx(), existing(), 1L);
    verify(bgc).validate(new BecFields("CWH", "vm", "1", null, null, null, null));
  }
}
