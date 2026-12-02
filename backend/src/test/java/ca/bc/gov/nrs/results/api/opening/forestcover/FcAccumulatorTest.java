package ca.bc.gov.nrs.results.api.opening.forestcover;

import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.d;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The accumulate step: ids, upper-casing, SU resolution, species order, geometry source, errors. */
class FcAccumulatorTest {

  private final FcCoreDao dao = mock(FcCoreDao.class);
  private final FcAccumulator accumulator = new FcAccumulator(dao);
  private long fc = 1000;
  private long layer = 2000;
  private long fr = 3000;

  @BeforeEach
  void setUp() {
    when(dao.currentForestCoverIds(42L)).thenReturn(List.of(11L, 12L));
    when(dao.nextForestCoverId()).thenAnswer(i -> ++fc);
    when(dao.nextLayerId()).thenAnswer(i -> ++layer);
    when(dao.nextForhealthId()).thenAnswer(i -> ++fr);
    when(dao.ssuIds(42L, "A")).thenReturn(List.of(7L, 8L));
  }

  private static ForestCoverDraft.Polygon polygon(Long original, boolean exhibitA, List<ForestCoverDraft.Layer> layers) {
    return new ForestCoverDraft.Polygon(original, "a", "1", d("10.04"), null, 2000, null, d("20.5"), "", "",
        "e", "pl", null, "imm", "art", exhibitA,
        List.of(new ForestCoverDraft.NonMappedArea("x1", d("1.25"), "np", "unn")), layers);
  }

  private static ForestCoverDraft.Layer layer(String code, int species) {
    List<ForestCoverDraft.Species> sp = new java.util.ArrayList<>();
    for (int i = 0; i < species; i++) sp.add(new ForestCoverDraft.Species("pl" + i, d("50"), d("20"), d("5.25")));
    return new ForestCoverDraft.Layer(code, null, null, d("1000"), null, null, null, sp,
        List.of(new ForestCoverDraft.DamageAgent("db", d("5"), null)));
  }

  @Test
  void assignsIdsUppercasesAndOrdersSpecies() {
    ForestCoverDraft draft = new ForestCoverDraft(42L, List.of(
        polygon(null, false, List.of(layer("i", 2), layer("S", 1)))));
    FcAccumulation acc = accumulator.accumulate(draft, FcContext.online("U"));

    verify(dao).lockOpening(42L);
    PolygonRow p = acc.polygons().get(0);
    assertThat(p.forestCoverId()).isEqualTo(1001L);
    assertThat(p.standardsUnitId()).isEqualTo("A");
    assertThat(p.stockingStandardUnitId()).isEqualTo(7L);
    assertThat(p.silvPolygonArea()).isEqualByComparingTo("10.0");
    assertThat(p.siteIndex()).isEqualByComparingTo("21");
    assertThat(p.silvReserveCode()).isNull();
    assertThat(p.siteIndexSourceCode()).isEqualTo("E");
    assertThat(p.treeSpeciesCode()).isEqualTo("pl"); // online tree species kept as entered (321 UPDATE)
    assertThat(p.stockingStatusCode()).isEqualTo("IMM");
    assertThat(p.geometrySource()).isEqualTo(GeometrySource.NONE);
    assertThat(acc.nonMaps().get(0).nonMappedAreaId()).isEqualTo("x1");
    assertThat(acc.nonMaps().get(0).nonMappedArea()).isEqualByComparingTo("1.3");
    assertThat(acc.nonMaps().get(0).stockingStatusCode()).isEqualTo("NP");
    assertThat(acc.layers()).extracting(l -> l.forestCoverLayerId() + ":" + l.forestCoverLayerCode())
        .containsExactly("2001:i", "2002:S");
    assertThat(acc.species()).extracting(s -> s.forestCoverLayerId() + ":" + s.speciesOrder() + ":"
        + s.treeSpeciesCode()).containsExactly("2001:1:PL0", "2001:2:PL1", "2002:1:PL0");
    assertThat(acc.species().get(0).avgHeight()).isEqualByComparingTo("5.3");
    assertThat(acc.damages()).extracting(dm -> dm.forhealthRsltId() + ":" + dm.silvDamageAgentCode())
        .containsExactly("3001:DB", "3002:DB");
  }

  @Test
  void originalGeometryIsTheSpatialSource() {
    when(dao.originalGeometry(11L)).thenReturn(Optional.of(new FcCoreDao.GeometryInfo(d("9.9"))));
    FcAccumulation acc = accumulator.accumulate(new ForestCoverDraft(42L, List.of(polygon(11L, false, List.of()))),
        FcContext.online("U"));
    assertThat(acc.polygons().get(0).geometrySource()).isEqualTo(GeometrySource.ORIGINAL);
    assertThat(acc.polygons().get(0).geometryForestCoverId()).isEqualTo(11L);
    assertThat(acc.polygons().get(0).geometryArea()).isEqualByComparingTo("9.9");
  }

  @Test
  void staleOriginalIdIsRecordModified() {
    assertThatThrownBy(() -> accumulator.accumulate(
        new ForestCoverDraft(42L, List.of(polygon(99L, false, List.of()))), FcContext.online("U")))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.modified2"));
  }

  @Test
  void exhibitAErrorsStopTheSave() {
    when(dao.exhibitAGeometries(42L)).thenReturn(List.of());
    assertThatThrownBy(() -> accumulator.accumulate(new ForestCoverDraft(42L, List.of(polygon(11L, true, List.of()))),
        FcContext.online("U"))).satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
        .isEqualTo("results.web.usr.database.record.ExhibitA.NoGeometry"));
    when(dao.exhibitAGeometries(42L)).thenReturn(List.of(new FcCoreDao.GeometryInfo(null),
        new FcCoreDao.GeometryInfo(null)));
    assertThatThrownBy(() -> accumulator.accumulate(new ForestCoverDraft(42L, List.of(polygon(11L, true, List.of()))),
        FcContext.online("U"))).satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
        .isEqualTo("results.web.usr.database.record.ExhibitA.TooManyRecords"));
    verify(dao, never()).originalGeometry(anyLong());
  }

  @Test
  void exhibitAPolygonUsesTheCutBlock() {
    when(dao.exhibitAGeometries(42L)).thenReturn(List.of(new FcCoreDao.GeometryInfo(d("4.2"))));
    FcAccumulation acc = accumulator.accumulate(new ForestCoverDraft(42L, List.of(polygon(null, true, List.of()))),
        FcContext.online("U"));
    assertThat(acc.polygons().get(0).geometrySource()).isEqualTo(GeometrySource.EXHIBIT_A);
    assertThat(acc.polygons().get(0).includeExhibitA()).isTrue();
  }

  @Test
  void spatialOnlyPolygonReusesTheExistingId() {
    when(dao.originalGeometry(11L)).thenReturn(Optional.of(new FcCoreDao.GeometryInfo(d("9.9"))));
    when(dao.existingIds(42L, "1")).thenReturn(List.of(11L));
    ForestCoverDraft.Polygon blank = new ForestCoverDraft.Polygon(11L, null, "1", null, null, null, null, null, null,
        null, null, null, null, null, null, false, List.of(), List.of());
    FcAccumulation acc = accumulator.accumulate(new ForestCoverDraft(42L, List.of(blank)), FcContext.online("U"));
    assertThat(acc.polygons().get(0).forestCoverId()).isEqualTo(11L);
    verify(dao, never()).nextForestCoverId();

    when(dao.existingIds(42L, "1")).thenReturn(List.of(11L, 12L));
    assertThatThrownBy(() -> accumulator.accumulate(new ForestCoverDraft(42L, List.of(blank)),
        FcContext.online("U"))).satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
        .containsExactly("An -1422,ORA-01422: exact fetch returns more than requested number of rows error has "
            + "occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON procedure"));
  }

  @Test
  void submittedStandardsWinAndTooLargeValuesFail() {
    FcContext ctx = new FcContext("U", 5L, null, null, null, null, Map.of("A", 77L));
    FcAccumulation acc = accumulator.accumulate(new ForestCoverDraft(42L, List.of(polygon(null, false, List.of()))),
        ctx);
    assertThat(acc.polygons().get(0).stockingStandardUnitId()).isEqualTo(77L);
    assertThat(acc.polygons().get(0).resultsSubmissionId()).isEqualTo(5L);

    assertThatThrownBy(() -> FcAccumulator.fit(new BigDecimal("1000000"), 7, 1, "P"))
        .isInstanceOf(BusinessRuleException.class);
    assertThat(FcAccumulator.fit(new BigDecimal("999999.94"), 7, 1, "P")).isEqualByComparingTo("999999.9");
  }
}
