package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.GEOM;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.d;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.item;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDao.AtuKey;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.PlantRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** ACCUMULATE_DISTURBANCE / _SILVICULTURE / _PLANT: id resolution, normalisation, PROD CBST. */
class XmlActivityAccumulatorTest {

  private final XmlActivityDao dao = mock(XmlActivityDao.class);
  private final XmlGeometryReader reader = mock(XmlGeometryReader.class);
  private final XmlActivityAccumulator accumulator = new XmlActivityAccumulator(dao, reader);

  @BeforeEach
  void setUp() {
    when(dao.nextAtuId()).thenReturn(5000L, 5001L, 5002L);
    when(reader.read(any(), anyString(), any())).thenReturn(Optional.empty());
  }

  private static String disturbance(String body) {
    return item("<rst:Disturbance>" + body + "</rst:Disturbance>");
  }

  private SilvicRow oneDisturbance(String body) {
    XmlOpeningWork w = work(disturbance(body));
    XmlActivityState s = new XmlActivityState();
    accumulator.disturbances(w, s);
    return s.silvic.get(0);
  }

  @Test
  void disturbanceInsertGetsANewIdAndNormalisedValues() {
    SilvicRow r = oneDisturbance("<rst:tenureKey><rst:licenceNumber>a123</rst:licenceNumber><rst:cutblock>b1"
        + "</rst:cutblock></rst:tenureKey><rst:disturbanceCode>l</rst:disturbanceCode>"
        + "<rst:silviculturalSystem>clear</rst:silviculturalSystem><rst:disturbanceStartDate>2025-01-02Z"
        + "</rst:disturbanceStartDate><rst:grossArea>12.5</rst:grossArea><rst:licenseeID>Dx</rst:licenseeID>"
        + "<rst:actionCode>I</rst:actionCode>");
    assertThat(r.activityTreatmentUnitId()).isEqualTo(5000L);
    assertThat(r.revisionCount()).isEqualTo(1L);
    assertThat(r.silvBaseCode()).isEqualTo("DN");
    assertThat(r.silvTechniqueCode()).isNull();
    assertThat(r.resultsInd()).isEqualTo("Y");
    assertThat(r.silvInd()).isEqualTo("N");
    assertThat(r.forestFileId()).isEqualTo("A123");
    assertThat(r.cuttingPermitId()).isEqualTo(" ");
    assertThat(r.cutBlockId()).isEqualTo("B1");
    assertThat(r.disturbanceCode()).isEqualTo("L");
    assertThat(r.silvSystemCode()).isEqualTo("CLEAR");
    assertThat(r.atuStartDate()).isEqualTo(LocalDate.of(2025, 1, 2));
    assertThat(r.treatmentAmount()).isEqualByComparingTo("12.5");
    assertThat(r.disturbanceCompletedInd()).isEqualTo("N");
    assertThat(r.activityLicenseeId()).isEqualTo("Dx");
    assertThat(r.adminDistrictNo()).isEqualTo(1801L);
    assertThat(r.resultsSubmissionId()).isEqualTo(XmlActivityFixtures.SUBMISSION);
  }

  @Test
  void disturbanceUpdateByLicenseeTakesTheLastRow() {
    when(dao.atusByLicensee(OPENING, "D1", true)).thenReturn(List.of(new AtuKey(10, 3L, "D1"), new AtuKey(11, 4L, "D1")));
    SilvicRow r = oneDisturbance("<rst:licenseeID>D1</rst:licenseeID><rst:actionCode>U</rst:actionCode>");
    assertThat(r.activityTreatmentUnitId()).isEqualTo(11L);
    assertThat(r.revisionCount()).isEqualTo(4L);
  }

  @Test
  void numericLicenseeIsTriedAsTheAtuIdAndReplacedByTheRealLicensee() {
    when(dao.atusByLicensee(OPENING, "12345", true)).thenReturn(List.of());
    when(dao.atuInOpening(OPENING, new BigDecimal("12345"))).thenReturn(List.of(new AtuKey(12345, 2L, "REAL")));
    SilvicRow r = oneDisturbance("<rst:licenseeID>12345</rst:licenseeID><rst:actionCode>U</rst:actionCode>");
    assertThat(r.activityTreatmentUnitId()).isEqualTo(12345L);
    assertThat(r.activityLicenseeId()).isEqualTo("REAL");
  }

  @Test
  void disturbanceFallbackNeedsExactlyOneMatch() {
    when(dao.disturbanceFallback(eq(OPENING), any(), any())).thenReturn(List.of(new AtuKey(7, 1L, null)));
    String body = "<rst:disturbanceCompleteDate>2025-02-01</rst:disturbanceCompleteDate><rst:grossArea>3"
        + "</rst:grossArea><rst:licenseeID>ABC</rst:licenseeID><rst:actionCode>U</rst:actionCode>";
    assertThat(oneDisturbance(body).activityTreatmentUnitId()).isEqualTo(7L);
    when(dao.disturbanceFallback(eq(OPENING), any(), any()))
        .thenReturn(List.of(new AtuKey(7, 1L, null), new AtuKey(8, 1L, null)));
    assertThat(oneDisturbance(body).activityTreatmentUnitId()).isNull();
  }

  @Test
  void disturbanceWithAnotherActionGetsNoId() {
    SilvicRow r = oneDisturbance("<rst:actionCode>u</rst:actionCode>");
    assertThat(r.activityTreatmentUnitId()).isNull();
    assertThat(r.actionCode()).isEqualTo("U");
    verify(dao, never()).nextAtuId();
  }

  @Test
  void activityAnyActionButUpdateGetsANewIdAndPlantingFollows() {
    String a = "<rst:SilviculturalActivity><rst:activityBase>pl</rst:activityBase><rst:activityTechnique>ca"
        + "</rst:activityTechnique><rst:objective1>fb</rst:objective1><rst:fundingProject>proj1</rst:fundingProject>"
        + "<rst:activityDate>2025-05-01</rst:activityDate><rst:netAreaTreated>4.5</rst:netAreaTreated>"
        + "<rst:activityCost>900</rst:activityCost><rst:actionCode>X</rst:actionCode>"
        + "<rst:plantingStockProperty><rst:PlantingStock><rst:seedlot-Veglot>123</rst:seedlot-Veglot>"
        + "<rst:species>fdi</rst:species><rst:numberPlanted>500</rst:numberPlanted></rst:PlantingStock>"
        + "</rst:plantingStockProperty><rst:plantingStockProperty><rst:PlantingStock><rst:seedlot-Veglot>v12345x"
        + "</rst:seedlot-Veglot><rst:species>pli</rst:species><rst:numberPlanted>5</rst:numberPlanted>"
        + "<rst:climateBasedSeedTransferInd>false</rst:climateBasedSeedTransferInd></rst:PlantingStock>"
        + "</rst:plantingStockProperty></rst:SilviculturalActivity>";
    XmlOpeningWork w = work(item(a));
    XmlActivityState s = new XmlActivityState();
    accumulator.activities(w, s);
    SilvicRow r = s.silvic.get(0);
    assertThat(r.activityTreatmentUnitId()).isEqualTo(5000L);
    assertThat(r.silvBaseCode()).isEqualTo("PL");
    assertThat(r.silvTechniqueCode()).isEqualTo("CA");
    assertThat(r.silvObjectiveCode1()).isEqualTo("FB");
    assertThat(r.fiaProjectId()).isEqualTo("proj1");
    assertThat(r.resultsInd()).isEqualTo("Y");
    assertThat(r.plannedTreatmentCost()).isEqualByComparingTo("900");
    assertThat(r.actionCode()).isEqualTo("X");
    assertThat(s.plants).extracting(PlantRow::seedlotNumber).containsExactly("00123", "V1234");
    assertThat(s.plants).extracting(PlantRow::climateBasedSeedXferInd).containsExactly("Y", "N");
    assertThat(s.plants).extracting(PlantRow::activityTreatmentUnitId).containsExactly(5000L, 5000L);
    assertThat(s.plants.get(0).silvTreeSpeciesCode()).isEqualTo("FDI");
  }

  @Test
  void activityUpdateFallbackAndUnresolvedPlantingKey() {
    when(dao.silvicultureFallback(OPENING, "SP", null, null)).thenReturn(List.of());
    String a = "<rst:SilviculturalActivity><rst:activityBase>SP</rst:activityBase>"
        + "<rst:actualDateIndicator>0</rst:actualDateIndicator><rst:actionCode>U</rst:actionCode>"
        + "<rst:plantingStockProperty><rst:PlantingStock><rst:seedlot-Veglot>12345</rst:seedlot-Veglot>"
        + "<rst:species>FDI</rst:species><rst:numberPlanted>1</rst:numberPlanted></rst:PlantingStock>"
        + "</rst:plantingStockProperty></rst:SilviculturalActivity>";
    XmlActivityState s = new XmlActivityState();
    accumulator.activities(work(item(a)), s);
    assertThat(s.silvic.get(0).activityTreatmentUnitId()).isNull();
    assertThat(s.silvic.get(0).resultsInd()).isEqualTo("N");
    assertThat(s.plants.get(0).activityTreatmentUnitId()).isZero();
    verify(dao, never()).atusByLicensee(anyLong(), any(), eq(false));
  }

  @Test
  void geometryIsReadWithTheLegacyPrefixAndItsAreaKept() {
    when(reader.read(any(), eq("Disturbance"), any())).thenReturn(Optional.of(GEOM));
    when(dao.featureArea1(GEOM)).thenReturn(d("2.3"));
    SilvicRow r = oneDisturbance("<rst:actionCode>I</rst:actionCode>");
    assertThat(r.spatialPresent()).isTrue();
    assertThat(r.geometryArea()).isEqualByComparingTo("2.3");
  }

  @Test
  void helpers() {
    assertThat(XmlActivityAccumulator.lpad5("1")).isEqualTo("00001");
    assertThat(XmlActivityAccumulator.lpad5("abcdefg")).isEqualTo("ABCDE");
    assertThat(XmlActivityAccumulator.allDigits("0123")).isTrue();
    assertThat(XmlActivityAccumulator.allDigits(null)).isTrue();
    assertThat(XmlActivityAccumulator.allDigits("12 3")).isFalse();
    assertThat(XmlActivityAccumulator.allDigits("A1")).isFalse();
  }
}
