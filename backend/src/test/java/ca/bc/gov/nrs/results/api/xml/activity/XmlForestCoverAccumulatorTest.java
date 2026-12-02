package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.GEOM;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.d;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.item;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcCoreDao;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** ACCUMULATE_POLYGON / _NONMAP_AREA / _LAYER / _SPECIES / _DAMAGE for the XML upload. */
class XmlForestCoverAccumulatorTest {

  private final FcCoreDao fcDao = mock(FcCoreDao.class);
  private final XmlActivityDao dao = mock(XmlActivityDao.class);
  private final XmlGeometryReader reader = mock(XmlGeometryReader.class);
  private final XmlForestCoverAccumulator accumulator = new XmlForestCoverAccumulator(fcDao, dao, reader);

  @BeforeEach
  void setUp() {
    when(fcDao.nextForestCoverId()).thenReturn(900L, 901L);
    when(fcDao.nextLayerId()).thenReturn(500L, 501L);
    when(fcDao.nextForhealthId()).thenReturn(70L);
    when(reader.read(any(), anyString(), any())).thenReturn(Optional.empty());
  }

  private static final String FULL = "<rst:ForestCoverPolygon><rst:standardsUnitID>a</rst:standardsUnitID>"
      + "<rst:licenseeID>p1</rst:licenseeID><rst:area>10.5</rst:area><rst:referenceYear>2020</rst:referenceYear>"
      + "<rst:stockingStatus>imm</rst:stockingStatus><rst:stockingType>art</rst:stockingType>"
      + "<rst:layerList><rst:Layer><rst:layerCode>i</rst:layerCode><rst:totalStems>1000</rst:totalStems>"
      + "<rst:treeSpeciesList><rst:TreeSpecies><rst:speciesCode>fdi</rst:speciesCode>"
      + "<rst:speciesPercent>60</rst:speciesPercent></rst:TreeSpecies><rst:TreeSpecies><rst:speciesCode>pli"
      + "</rst:speciesCode><rst:speciesPercent>40</rst:speciesPercent></rst:TreeSpecies></rst:treeSpeciesList>"
      + "<rst:damageAgentList><rst:DamageAgent><rst:damageAgentCode>ib</rst:damageAgentCode></rst:DamageAgent>"
      + "</rst:damageAgentList></rst:Layer></rst:layerList><rst:nonMappableComponentList><rst:NonMappableComponent>"
      + "<rst:nmcId>n1</rst:nmcId><rst:stockingStatus>np</rst:stockingStatus><rst:nmcArea>1.0</rst:nmcArea>"
      + "</rst:NonMappableComponent></rst:nonMappableComponentList></rst:ForestCoverPolygon>";

  @Test
  void polygonRowsAreNormalisedAndTheSubmittedSuWins() {
    XmlOpeningWork w = work(item(FULL));
    w.ssuIdsByLabel.put("A", 33L);
    XmlActivityState s = new XmlActivityState();
    accumulator.polygons(w, s);
    PolygonRow p = s.polygons.get(0);
    assertThat(p.forestCoverId()).isEqualTo(900L);
    assertThat(p.stockingStandardUnitId()).isEqualTo(33L);
    assertThat(p.standardsUnitId()).isEqualTo("A");
    assertThat(p.silvPolygonNo()).isEqualTo("p1");
    assertThat(p.stockingStatusCode()).isEqualTo("IMM");
    assertThat(p.resultsSubmissionId()).isEqualTo(XmlActivityFixtures.SUBMISSION);
    assertThat(p.geometrySource()).isEqualTo(GeometrySource.NONE);
    assertThat(s.nonMaps.get(0).nonMappedAreaId()).isEqualTo("n1");
    assertThat(s.nonMaps.get(0).stockingStatusCode()).isEqualTo("NP");
    assertThat(s.layers.get(0).forestCoverLayerCode()).isEqualTo("i");
    assertThat(s.species).extracting(x -> x.treeSpeciesCode() + x.speciesOrder()).containsExactly("FDI1", "PLI2");
    assertThat(s.damages.get(0).silvDamageAgentCode()).isEqualTo("IB");
    assertThat(s.damages.get(0).forestCoverLayerId()).isEqualTo(500L);
  }

  @Test
  void suFallsBackToTheTable() {
    when(fcDao.ssuIds(OPENING, "A")).thenReturn(List.of(44L, 45L));
    XmlActivityState s = new XmlActivityState();
    accumulator.polygons(work(item(FULL)), s);
    assertThat(s.polygons.get(0).stockingStandardUnitId()).isEqualTo(44L);
  }

  @Test
  void spatialOnlyPolygonReusesTheExistingIdWithTheSubmittedGeometry() {
    when(reader.read(any(), eq("Forest Cover Polygon"), any())).thenReturn(Optional.of(GEOM));
    when(dao.featureArea1(GEOM)).thenReturn(d("4.0"));
    when(fcDao.existingIds(OPENING, "p1")).thenReturn(List.of(321L));
    XmlActivityState s = new XmlActivityState();
    accumulator.polygons(work(item("<rst:ForestCoverPolygon><rst:licenseeID>p1</rst:licenseeID>"
        + "<mof:spatialMetaData><mof:dataSourceCode>GPS</mof:dataSourceCode></mof:spatialMetaData>"
        + "</rst:ForestCoverPolygon>")), s);
    PolygonRow p = s.polygons.get(0);
    assertThat(p.forestCoverId()).isEqualTo(321L);
    assertThat(p.geometrySource()).isEqualTo(GeometrySource.SUBMITTED);
    assertThat(p.geometryArea()).isEqualByComparingTo("4.0");
    assertThat(s.polygonGeometries.get(321L).wkt()).isEqualTo(GEOM.wkt());
    assertThat(s.polygonGeometries.get(321L).dataSourceCode()).isEqualTo("GPS");
  }

  @Test
  void spatialOnlyPolygonMatchingTwoRowsIsTheFatalOra01422() {
    when(reader.read(any(), eq("Forest Cover Polygon"), any())).thenReturn(Optional.of(GEOM));
    when(fcDao.existingIds(OPENING, "p1")).thenReturn(List.of(1L, 2L));
    XmlOpeningWork w = work(item("<rst:ForestCoverPolygon><rst:licenseeID>p1</rst:licenseeID></rst:ForestCoverPolygon>")
        + item(FULL));
    XmlActivityState s = new XmlActivityState();
    accumulator.polygons(w, s);
    assertThat(texts(w.messages())).containsExactly("L|An -1422,ORA-01422: exact fetch returns more than requested"
        + " number of rows error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON procedure");
    assertThat(s.polygons).isEmpty(); // accumulation stopped
  }
}
