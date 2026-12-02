package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.GEOM;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.act;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.d;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.dist;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.plant;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.texts;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.opening.activity.AtuTolerance;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316Dao;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Dao;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDao.AtuInfo;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDao.Timber;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.PlantRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.TenureRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_ACTIVITY_VALIDATION (+ edit_disturbance, submission mode): one test per rule, numbers and suffixes. */
class XmlActivityValidatorTest {

  private final XmlActivityDao dao = mock(XmlActivityDao.class);
  private final AtuDao atuDao = mock(AtuDao.class);
  private final Dist316Dao distDao = mock(Dist316Dao.class);
  private final Act317Dao plantDao = mock(Act317Dao.class);
  private final AtuTolerance tolerance = mock(AtuTolerance.class);
  private final CboaMaintenance cboa = mock(CboaMaintenance.class);
  private final XmlActivityValidator validator =
      new XmlActivityValidator(dao, atuDao, distDao, plantDao, tolerance, cboa);
  private final List<TenureRow> tenures = new ArrayList<>();
  private boolean definition = true;
  private String category;
  private BigDecimal gross = d("100");

  @BeforeEach
  void validWorld() {
    when(dao.codeEffective(anyString(), anyString())).thenReturn(true);
    when(dao.xrefCount(anyString(), anyString(), anyString())).thenReturn(1L);
    when(dao.atu(anyLong())).thenReturn(Optional.empty());
    when(dao.lotExists(anyString())).thenReturn(true);
    when(dao.lotSpeciesMatch(anyString(), anyString())).thenReturn(true);
    when(dao.treeSpeciesExists(anyString())).thenReturn(true);
    when(dao.openingExists(anyLong())).thenReturn(true);
    when(dao.timber(anyString())).thenReturn(Optional.of(new Timber("TM1", 1801L, "DCK")));
    when(dao.cboaTenures(anyLong())).thenReturn(List.of());
    when(dao.activityMatches(anyLong(), any(), any(), any(), any())).thenReturn(1L);
    when(dao.disturbanceMatches(anyLong(), any(), any(), any())).thenReturn(1L);
    when(atuDao.baseObjectiveCount(anyString(), anyString())).thenReturn(1L);
    when(atuDao.validBaseFund(anyString(), anyString())).thenReturn(true);
    when(tolerance.isTreatedAreaInTolerance(any(), any(), any(), any(), any(), any())).thenReturn(true);
    when(distDao.licenceExists(anyString())).thenReturn(true);
    when(distDao.tenureCount(anyLong(), any(), any(), any())).thenReturn(1L);
    when(distDao.techniqueInXref(anyString(), anyString())).thenReturn(true);
    when(distDao.codeEffective(anyString(), anyString(), anyString())).thenReturn(true);
    when(distDao.silvSystemXrefExists(any(), any(), any())).thenReturn(true);
    when(plantDao.nar(anyLong())).thenReturn(d("10"));
  }

  private List<String> run(List<SilvicRow> rows, List<PlantRow> plants) {
    XmlActivityValidator.Context ctx = new XmlActivityValidator.Context(definition, category, gross, 1801L,
        LocalDate.of(2026, 11, 2), null, tenures, LocalDate.of(2026, 11, 30));
    return texts(validator.validate(rows, plants, ctx));
  }

  private List<String> run(SilvicRow... rows) {
    return run(List.of(rows), List.of());
  }

  @Test
  void validActivityAndDisturbanceHaveNoErrors() {
    assertThat(run(act(100L).build(), dist(101L).build())).isEmpty();
  }

  // ── validate_activity ──

  @Test
  void unresolvedUpdate207And209() {
    when(dao.activityMatches(anyLong(), any(), any(), any(), any())).thenReturn(0L);
    SilvicRow r = act(null).set(x -> {
      x.action = "U";
      x.licensee = "A9";
    }).build();
    assertThat(run(r)).containsExactly(
        "207| Value: Activity ID A9 Base: SP Tech: ME Method: DISC Area: 10 Completion Date: 2025-06-01");
    when(dao.activityMatches(anyLong(), any(), any(), any(), any())).thenReturn(2L);
    assertThat(run(r)).first().asString().startsWith("209| Value: Activity ID A9");
  }

  @Test
  void actionCode278RunsBeforeTheSpatialOnlySkip() {
    when(dao.atu(100L)).thenReturn(Optional.of(new AtuInfo("SP", "Y")));
    SilvicRow r = act(100L).set(x -> {
      x.action = "D";
      x.obj1 = null;
      x.fund = null;
      x.geometry = GEOM;
    }).build();
    assertThat(run(r)).containsExactly("278| Value: Activity ID A1 Base SP Action D");
  }

  @Test
  void duplicate183() {
    when(dao.currentDuplicates(eq(OPENING), eq("SP"), eq("ME"), eq("DISC"), any(), any(), eq("Y"))).thenReturn(1L);
    assertThat(run(act(100L).build())).containsExactly("183| Value: Activity ID A1 Opening ID 42 Base: SP Tech: ME"
        + " Method: DISC Area: 10 Completion Date: 2025-06-01");
    // two identical submitted rows are duplicates too
    when(dao.currentDuplicates(anyLong(), any(), any(), any(), any(), any(), any())).thenReturn(0L);
    assertThat(run(act(100L).build(), act(101L).build())).filteredOn(s -> s.startsWith("183")).hasSize(2);
  }

  @Test
  void baseRules317_83_84_85() {
    assertThat(run(act(100L).set(x -> x.base = null).build())).first().isEqualTo("317| Value: Activity ID A1 Base ");
    when(dao.codeEffective("silv_base_code", "ZZ")).thenReturn(false);
    assertThat(run(act(100L).set(x -> x.base = "ZZ").build())).contains("83| Value: Activity ID A1 Base ZZ");
    assertThat(run(act(100L).set(x -> x.base = "DN").build())).contains("84| Value: Activity ID A1 Base DN");
    when(dao.atu(100L)).thenReturn(Optional.of(new AtuInfo("PL", "N")));
    assertThat(run(act(100L).set(x -> x.action = "U").build())).contains("85| Value: Activity ID A1 Base PL");
  }

  @Test
  void techniqueMethodXref86_87_88() {
    when(dao.codeEffective("silv_technique_code", "ME")).thenReturn(false);
    when(dao.codeEffective("silv_method_code", "DISC")).thenReturn(false);
    when(dao.xrefCount("SP", "ME", "DISC")).thenReturn(0L);
    assertThat(run(act(100L).build())).containsExactly("86| Value: Activity ID A1 Technique ME",
        "87| Value: Activity ID A1  Method DISC", "88| Value: Activity ID A1  Base DISC Technique ME Method DISC");
  }

  @Test
  void objectives89to94and189to191() {
    when(dao.codeEffective("silv_objective_code", "X2")).thenReturn(false);
    when(atuDao.baseObjectiveCount("SP", "X2")).thenReturn(0L);
    assertThat(run(act(100L).set(x -> x.obj2 = "X2").build())).containsExactly(
        "90| Value: Activity ID A1 Objective X2", "190| Value: Activity ID A1 Base/Objective SP/X2");
    assertThat(run(act(100L).set(x -> x.obj2 = "FB").build())).containsExactly(
        "92| Value: Activity ID A1 Objective FB");
    assertThat(run(act(100L).set(x -> {
      x.obj2 = "FD";
      x.obj3 = "FD";
    }).build())).containsExactly("93| Value: Activity ID A1 Objective FD");
    assertThat(run(act(100L).set(x -> x.obj3 = "FB").build())).containsExactly(
        "94| Value: Activity ID A1 Objective FB");
  }

  @Test
  void funding95_285_280_andThe317Quirk() {
    when(dao.codeEffective("silv_fund_srce_code", "XX")).thenReturn(false);
    assertThat(run(act(100L).set(x -> x.fund = "XX").build())).containsExactly(
        "95| Value: Activity ID A1 Funding Source XX");
    when(atuDao.validBaseFund("SP", "BCT")).thenReturn(false);
    assertThat(run(act(100L).build())).containsExactly("285| Value: Activity ID A1 Funding Source BCT Base SP");
    // base NULL: 317 was the last error, so the funding check does not repeat it
    List<String> nullBase = run(act(100L).set(x -> {
      x.base = null;
      x.method = null;
      x.obj1 = null;
    }).build());
    assertThat(nullBase).containsExactly("317| Value: Activity ID A1 Base ");
    assertThat(run(act(100L).set(x -> x.fund = null).build())).containsExactly("280| Value: Activity ID A1");
  }

  @Test
  void quirk317RepeatsWhenAnotherErrorCameBetween() {
    // 88 and 191 (base NULL never matches an xref) come between the 317 and the funding check
    List<String> out = run(act(100L).set(x -> x.base = null).build());
    assertThat(out).filteredOn(s -> s.startsWith("317")).containsExactly("317| Value: Activity ID A1 Base ",
        "317| Value: Activity ID A1 Funding Source BCT Base ");
  }

  @Test
  void completedToPlanned281_dates276_284_96_194_327_249() {
    when(dao.atu(100L)).thenReturn(Optional.of(new AtuInfo("SP", "Y")));
    assertThat(run(act(100L).set(x -> {
      x.action = "U";
      x.resultsInd = "N";
    }).build())).containsExactly("281| Value: Activity ID A1");
    assertThat(run(act(101L).set(x -> x.completion = null).build())).containsExactly("276| Value: Activity ID A1");
    assertThat(run(act(101L).set(x -> {
      x.completion = null;
      x.resultsInd = "N";
    }).build())).containsExactly("284| Value: Activity ID A1");
    assertThat(run(act(101L).set(x -> x.completion = LocalDate.of(1900, 1, 1)).build())).containsExactly(
        "96| Value: Activity ID A1 Completion Date 1900-01-01");
    assertThat(run(act(101L).set(x -> x.completion = LocalDate.of(2026, 12, 1)).build())).containsExactly(
        "194| Value: Activity ID A1 Completion Date 2026-12-01");
    assertThat(run(act(101L).set(x -> x.fund = "FTL").build())).containsExactly(
        "327| Value: Activity ID A1 Funding Source FTL");
    assertThat(run(act(101L).set(x -> x.start = LocalDate.of(2025, 7, 1)).build())).containsExactly(
        "249| Value: Activity ID A1 Start Date 2025-07-01 Completion Date 2025-06-01");
  }

  @Test
  void area97And257WithTheAlwaysNullCategory() {
    assertThat(run(act(100L).set(x -> x.amount = null).build())).containsExactly("97| Value: Activity ID A1 Area ");
    when(tolerance.isTreatedAreaInTolerance(eq("SP"), eq("ME"), eq("DISC"), any(), eq(d("100")), isNull()))
        .thenReturn(false);
    assertThat(run(act(100L).build())).containsExactly("257| Value: Activity ID A1 Area 10");
  }

  @Test
  void grossAreaFallsBackToThePrimeCboa() {
    gross = null;
    when(cboa.openingGrossArea(OPENING)).thenReturn(d("5"));
    when(tolerance.isTreatedAreaInTolerance(any(), any(), any(), any(), eq(d("5")), isNull())).thenReturn(false);
    assertThat(run(act(100L).build())).containsExactly("257| Value: Activity ID A1 Area 10");
  }

  @Test
  void plantingPresence111And184() {
    SilvicRow pl = act(100L).set(x -> {
      x.base = "PL";
      x.tech = "CA";
      x.method = "HAND";
    }).build();
    assertThat(run(pl)).containsExactly("111| Value: Activity ID A1 Base PL");
    assertThat(run(List.of(act(100L).build()), List.of(plant(100L, "60123", "FDI", "100"))))
        .containsExactly("184| Value: Activity ID A1 Base SP");
  }

  @Test
  void maximumActivities185() {
    when(dao.atuCount(OPENING)).thenReturn(100L);
    assertThat(run(act(100L).build())).containsExactly("185| Value: 101");
  }

  @Test
  void spatialOnlyActivitySkipsTheRules() {
    when(dao.atu(100L)).thenReturn(Optional.of(new AtuInfo("SP", "Y")));
    SilvicRow r = act(100L).set(x -> {
      x.action = "U";
      x.obj1 = null;
      x.fund = null;
      x.base = "DN"; // would be 84
      x.geometry = GEOM;
    }).build();
    assertThat(run(r)).isEmpty();
  }

  // ── validate_disturbance / edit_disturbance ──

  @Test
  void unresolvedDisturbanceUpdate208And210() {
    when(dao.disturbanceMatches(anyLong(), any(), any(), any())).thenReturn(0L);
    SilvicRow r = dist(null).set(x -> x.action = "U").build();
    assertThat(run(r)).first().isEqualTo("208| Activity ID: D1 Opening ID: 42 Area: 10 Completion Date: 2025-06-01");
    when(dao.disturbanceMatches(anyLong(), any(), any(), any())).thenReturn(3L);
    assertThat(run(r)).first().asString().startsWith("210|");
  }

  @Test
  void disturbanceAction278() {
    assertThat(run(dist(101L).set(x -> x.action = "X").build())).first().isEqualTo("278| Value: X");
  }

  @Test
  void openingAndLicence29_30() {
    when(dao.openingExists(OPENING)).thenReturn(false);
    when(distDao.licenceExists("A12345")).thenReturn(false);
    assertThat(run(dist(101L).set(x -> x.action = "U").build())).containsExactly(
        "29| Value: Activity ID D1 Opening ID 42", "30| Value: Activity ID D1 File A12345");
  }

  @Test
  void timberMark31AndDistrict66() {
    tenures.add(new TenureRow(OPENING, "A12345", " ", "1", "TM9"));
    when(dao.timber("A12345")).thenReturn(Optional.empty());
    assertThat(run(dist(101L).build())).containsExactly("31| Value: Activity ID D1 File A12345");
    when(dao.timber("A12345")).thenReturn(Optional.of(new Timber("TM1", 1802L, "DND")));
    assertThat(run(dist(101L).build())).containsExactly("66| Value: Activity ID D1 Org DND");
  }

  @Test
  void withoutADefinitionSubCurFindsNothingSo66AndTheCategoryAreNull() {
    definition = false;
    when(dao.timber("A12345")).thenReturn(Optional.of(new Timber("TM1", 1802L, "DND")));
    assertThat(run(dist(101L).build())).isEmpty();
  }

  @Test
  void tenure27FallsBackToTheSubmittedTenures() {
    when(distDao.tenureCount(anyLong(), any(), any(), any())).thenReturn(0L);
    assertThat(run(dist(101L).build())).containsExactly(
        "27| Value: Activity ID D1 File A12345 Cut Block 1 Cutting Permit  ");
    tenures.add(new TenureRow(OPENING, "A12345", " ", "1", null));
    assertThat(run(dist(101L).build())).isEmpty();
  }

  @Test
  void disturbanceDuplicate183UsesNoMethodAndShowsTheSystem() {
    when(dao.currentDuplicates(eq(OPENING), eq("DN"), isNull(), isNull(), any(), any(), eq("Y"))).thenReturn(1L);
    assertThat(run(dist(101L).build())).containsExactly(
        "183| Value: Activity ID D1 Opening ID 42 Base: DN Tech:  System: CLEAR Area: 10 Completion Date: 2025-06-01");
  }

  @Test
  void disturbanceCode33And250() {
    when(distDao.codeEffective("disturbance_code", "disturbance_code", "L")).thenReturn(false);
    assertThat(run(dist(101L).build())).containsExactly("33| Value: Activity ID D1 Disturbance L");
    assertThat(run(dist(101L).set(x -> {
      x.dcode = null;
      x.system = null;
      x.phase = null;
    }).build())).containsExactly("250| Value: Activity ID D1 Disturbance ");
  }

  @Test
  void technique212() {
    when(distDao.techniqueInXref("DN", "XX")).thenReturn(false);
    assertThat(run(dist(101L).set(x -> x.tech = "XX").build())).containsExactly(
        "212| Value: Activity ID D1 Technique XX");
  }

  @Test
  void silvicultureSystem37_34_287_35_36() {
    assertThat(run(dist(101L).set(x -> x.dcode = "B").build())).containsExactly("37| Value: Activity ID D1");
    when(distDao.codeEffective("silv_system_code", "silv_system_code", "CLEAR")).thenReturn(false);
    assertThat(run(dist(101L).build())).containsExactly("34| Value: Activity ID D1 Method CLEAR");
    assertThat(run(dist(101L).set(x -> {
      x.system = null;
      x.phase = null;
    }).build())).containsExactly("287| Value: Activity ID D1 Method ");
    when(distDao.codeEffective("silv_system_code", "silv_system_code", "CLEAR")).thenReturn(true);
    when(distDao.codeEffective("silv_system_variant_code", "silv_system_variant_code", "V")).thenReturn(false);
    when(distDao.codeEffective("silv_cut_phase_code", "silv_cut_phase_code", "F")).thenReturn(false);
    when(distDao.silvSystemXrefExists("CLEAR", "V", "F")).thenReturn(false);
    assertThat(run(dist(101L).set(x -> x.variant = "V").build())).containsExactly(
        "35| Value: Activity ID D1 Variant V", "36| Value: Activity ID D1 Cut Phase F",
        "37| Value: Activity ID D1 System CLEAR Variant V Phase F");
  }

  @Test
  void dates282_38_39_248_195_288() {
    assertThat(run(dist(101L).set(x -> x.start = null).build())).containsExactly(
        "282| Value: Activity ID D1 Start Date ");
    assertThat(run(dist(101L).set(x -> x.start = LocalDate.of(1850, 1, 1)).build())).containsExactly(
        "38| Value: Activity ID D1 Start Date 1850-01-01");
    assertThat(run(dist(101L).set(x -> {
      x.start = LocalDate.of(2051, 1, 1);
      x.completion = LocalDate.of(2051, 2, 1);
    }).build())).containsExactly("38| Value: Activity ID D1 Start Date 2051-01-01",
        "39| Value: Activity ID D1 Completion Date 2051-02-01",
        "195| Value: Activity ID D1 Completion Date 2051-02-01");
    assertThat(run(dist(101L).set(x -> x.start = LocalDate.of(2025, 7, 1)).build())).containsExactly(
        "248| Value: Activity ID D1 Start Date 2025-07-01 Completion Date 2025-06-01");
    assertThat(run(dist(101L).set(x -> {
      x.completion = null;
      x.completed = "Y";
    }).build())).containsExactly("288| Value: Activity ID D1 Completion Date : NULL");
  }

  @Test
  void grossArea40And256WithTheSubmittedCategory() {
    assertThat(run(dist(101L).set(x -> x.amount = d("0")).build())).containsExactly(
        "40| Value: Activity ID D1 Gross Area 0");
    category = "FTML";
    when(tolerance.isTreatedAreaInTolerance(eq("DN"), isNull(), eq("CLEAR"), eq(d("10.0")), eq(d("100")),
        eq("FTML"))).thenReturn(false);
    assertThat(run(dist(101L).build())).containsExactly("256| Value: Activity ID D1 Gross Area 10");
  }

  @Test
  void disturbanceAreaFallsBackToTheGeometryForHaUnits() {
    when(dao.unitOfMeasure("DN", null, null)).thenReturn("HA");
    when(tolerance.isTreatedAreaInTolerance(eq("DN"), any(), any(), eq(d("3.5")), any(), any())).thenReturn(false);
    assertThat(run(dist(101L).set(x -> {
      x.amount = null;
      x.geometry = GEOM;
      x.geometryArea = d("3.5");
    }).build())).containsExactly("256| Value: Activity ID D1 Gross Area 3.5");
  }

  @Test
  void multiTenure277() {
    tenures.add(new TenureRow(OPENING, "A12345", " ", "1", "TM1"));
    when(dao.cboaTenures(OPENING)).thenReturn(List.of(java.util.Arrays.asList("A12345", " ", "2")));
    assertThat(run(dist(101L).set(x -> x.block = null).build())).contains("277| Value: Activity ID D1");
  }

  @Test
  void disturbance185ShowsOnlyTheExistingCount() {
    when(dao.atuCount(OPENING)).thenReturn(100L);
    assertThat(run(dist(101L).build())).containsExactly("185| Value: 100");
  }

  @Test
  void spatialOnlyDisturbanceSkipsEditDisturbance() {
    when(dao.atu(101L)).thenReturn(Optional.of(new AtuInfo("DN", "Y")));
    when(dao.openingExists(OPENING)).thenReturn(false); // 29 would fire
    SilvicRow r = dist(101L).set(x -> {
      x.action = "U";
      x.file = null;
      x.cp = null;
      x.block = null;
      x.dcode = null;
      x.phase = null;
      x.start = null;
      x.geometry = GEOM;
    }).build();
    assertThat(run(r)).isEmpty();
  }

  // ── validate_planting_stock ──

  private SilvicRow planting() {
    return act(100L).set(x -> {
      x.base = "PL";
      x.tech = "CA";
      x.method = "HAND";
    }).build();
  }

  @Test
  void plantingTolerance258() {
    when(plantDao.nar(OPENING)).thenReturn(d("1"));
    assertThat(run(List.of(planting()), List.of(plant(100L, "60123", "FDI", "2000"),
        plant(100L, "60124", "PLI", "1001")))).containsExactly("258| Value: Activity ID A1 Number Planted 3001");
  }

  @Test
  void plantingRows100_98_102_103_112_105() {
    when(dao.lotExists("60123")).thenReturn(false);
    when(dao.treeSpeciesExists("XX")).thenReturn(false);
    when(dao.lotSpeciesMatch("XX", "60123")).thenReturn(false);
    assertThat(run(List.of(planting()), List.of(plant(100L, "60123", "XX", "10")))).containsExactly(
        "98| Value: Activity ID A1 Lot 60123", "102| Value: Activity ID A1 Species XX",
        "112| Value: Activity ID A1 Species XX");
    assertThat(run(List.of(planting()), List.of(plant(100L, null, null, "0")))).containsExactly(
        "100| Value: Activity ID A1 Lot ", "103| Value: Activity ID A1 Species ",
        "105| Value: Activity ID A1 Number Planted 0");
  }

  @Test
  void identicalPlantingRowsCollapse() {
    when(dao.lotExists("60123")).thenReturn(false);
    assertThat(run(List.of(planting()), List.of(plant(100L, "60123", "FDI", "10"), plant(100L, "60123", "FDI", "10"))))
        .containsExactly("98| Value: Activity ID A1 Lot 60123");
  }

  @Test
  void orderIsActivityThenDisturbanceThenPlanting() {
    when(dao.lotExists("60123")).thenReturn(false);
    List<String> out = run(List.of(dist(101L).set(x -> x.dcode = "B").build(), planting()),
        List.of(plant(100L, "60123", "FDI", "10")));
    assertThat(out).containsExactly("37| Value: Activity ID D1", "98| Value: Activity ID A1 Lot 60123");
  }
}
