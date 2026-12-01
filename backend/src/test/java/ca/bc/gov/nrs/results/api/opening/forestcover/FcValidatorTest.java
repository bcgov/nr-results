package ca.bc.gov.nrs.results.api.opening.forestcover;

import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.acc;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.d;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.damage;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.layer;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.nonMap;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.polygon;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.species;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SpeciesRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.FakeLookups;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** RESULTS_FOR_COVER_VALIDATION: one test per rule (or group), legacy suffixes and order. */
class FcValidatorTest {

  private final FakeLookups lookups = new FakeLookups();
  private final FcValidator validator = new FcValidator(lookups);

  private List<String> run(FcAccumulation a) {
    return validator.validate(a).stream().map(e -> e.number() + "|" + (e.suffix() == null ? "" : e.suffix()))
        .toList();
  }

  private FcAccumulation one(PolygonRow p) {
    return acc(List.of(p), List.of(), List.of(layer(p.forestCoverId(), 500, "I")),
        List.of(species(p.forestCoverId(), 500, "PL", "100", "20", "5.0", 1)), List.of());
  }

  @Test
  void validSubmissionHasNoErrors() {
    assertThat(run(FcFixtures.valid())).isEmpty();
  }

  @Test
  void maximum300Polygons() {
    List<PolygonRow> ps = new ArrayList<>();
    for (int i = 0; i < 301; i++) ps.add(with(polygon(1000 + i, "P" + i), Map.of("status", "NP", "type", "UNN")));
    lookups.grossArea = d("100000");
    assertThat(run(acc(ps, List.of(), List.of(), List.of(), List.of()))).first().isEqualTo("151| Value: 301");
  }

  @Test
  void spatialOnlyChecksOnlyChildren() {
    PolygonRow p = new PolygonRow(0, 42, 100, null, null, "1", null, null, null, null, null, null, null, null, null,
        null, null, "U", null, GeometrySource.ORIGINAL, 100L, d("3.0"), false);
    lookups.existingPolygons.put("1", 1L);
    assertThat(validator.isSpatialOnly(acc(List.of(p), List.of(), List.of(), List.of(), List.of()))).isTrue();
    assertThat(run(acc(List.of(p), List.of(), List.of(), List.of(), List.of()))).isEmpty();
    assertThat(run(acc(List.of(p), List.of(), List.of(layer(100, 1, "I")), List.of(), List.of())))
        .containsExactly("206|", "159| Polygon 1 Layer I");
  }

  @Test
  void rule274SkipsTheFirstPolygonAsLegacy() {
    lookups.disturbances = 0;
    assertThat(run(FcFixtures.valid())).isEmpty();
    PolygonRow a = polygon(100, "1");
    PolygonRow b = polygon(101, "2");
    FcAccumulation two = acc(List.of(a, b), List.of(), List.of(layer(100, 1, "I"), layer(101, 2, "I")),
        List.of(species(100, 1, "PL", "100", "20", "5.0", 1), species(101, 2, "PL", "100", "20", "5.0", 1)),
        List.of());
    assertThat(run(two)).containsExactly("274|Opening Id: 42");
  }

  @Test
  void uniquenessAndPolygonNumber() {
    PolygonRow a = polygon(100, "1");
    PolygonRow b = polygon(101, "1");
    FcAccumulation dup = acc(List.of(a, b), List.of(), List.of(layer(100, 1, "I"), layer(101, 2, "I")),
        List.of(species(100, 1, "PL", "100", "20", "5.0", 1), species(101, 2, "PL", "100", "20", "5.0", 1)),
        List.of());
    assertThat(run(dup)).startsWith("182| Value: 1", "114| Value: 1", "182| Value: 1", "114| Value: 1");
    assertThat(run(one(polygon(100, null)))).containsExactly("153| Value: ");
  }

  @Test
  void standardsUnitMustExist() {
    lookups.ssus.clear();
    PolygonRow p = with(polygon(100, "1"), Map.of("su", "Z"));
    PolygonRow noSsu = new PolygonRow(0, 42, 100, null, "Z", "1", d("10.0"), 2000, null, null, d("20"), "E", null,
        null, "IMM", "ART", null, "U", null, GeometrySource.NONE, null, null, false);
    assertThat(run(one(noSsu))).containsExactly("193| Value: SU: Z (Polygon: 1)");
    assertThat(run(one(p))).isEmpty(); // pre-resolved id kept when the lookup finds nothing
  }

  @Test
  void rule283WhenNoSuForImmOnSitePlanCategory() {
    PolygonRow p = new PolygonRow(0, 42, 100, null, null, "1", d("10.0"), 2000, null, null, d("20"), "E", null,
        null, "IMM", "ART", null, "U", null, GeometrySource.NONE, null, null, false);
    assertThat(run(one(p))).containsExactly("283| Value:  (Polygon: 1)");
    lookups.categoryPlan = false;
    assertThat(run(one(p))).isEmpty();
  }

  @Test
  void areaRules() {
    assertThat(run(one(with(polygon(100, "1"), Map.of("area", d("0.0")))))).containsExactly(
        "115| Value: 0 (Polygon: 1)");
    PolygonRow noArea = new PolygonRow(0, 42, 100, 7L, "A", "1", null, 2000, null, null, d("20"), "E", null, null,
        "IMM", "ART", null, "U", null, GeometrySource.NONE, null, null, false);
    assertThat(run(one(noArea))).containsExactly("116| Value:  (Polygon: 1)");
    // NVL with the geometry area
    PolygonRow geom = with(noArea, Map.of("source", GeometrySource.ORIGINAL, "geomArea", d("0.5")));
    assertThat(run(one(geom))).isEmpty();
  }

  @Test
  void referenceAndReentryYears() {
    assertThat(run(one(with(polygon(100, "1"), Map.of("refYear", 1900))))).containsExactly(
        "117| Value: 1900 (Polygon: 1)");
    assertThat(run(one(with(polygon(100, "1"), Map.of("refYear", 2027))))).containsExactly(
        "118| Value: 2027 (Polygon: 1)");
    assertThat(run(one(with(polygon(100, "1"), Map.of("reentry", 1999))))).containsExactly(
        "302| Value: re-entry year(1999) must be greater than reference year(1999) (Polygon: 1)");
    lookups.referenceYears.put("1", List.of(2001, 2005, 1990));
    assertThat(run(FcFixtures.valid())).containsExactly("152| Value: 2000 (Polygon: 1)",
        "152| Value: 2000 (Polygon: 1)");
    lookups.referenceYears.clear();
    assertThat(run(one(with(polygon(100, "1"), Map.of("reentry", 10000 - 1, "refYear", 2000)))))
        .containsExactly("127| Value: 9999 (Polygon: 1)");
  }

  @Test
  void reserveRules() {
    PolygonRow noRefYear = new PolygonRow(0, 42, 100, 7L, "A", "1", d("10.0"), null, "R", "BIO", d("20"), "E", null,
        null, "IMM", "ART", null, "U", null, GeometrySource.NONE, null, null, false);
    assertThat(run(one(noRefYear))).containsExactly("204| Value:  (Polygon: 1)");
    lookups.invalidCodes.add("R");
    assertThat(run(one(with(polygon(100, "1"), Map.of("reserve", "R", "objective", "BIO")))))
        .containsExactly("119| Value: R (Polygon: 1)", "324| Value:  (Polygon: 1)");
    lookups.invalidCodes.clear();
    lookups.invalidCodes.add("BAD");
    assertThat(run(one(with(polygon(100, "1"), Map.of("reserve", "R", "objective", "BAD")))))
        .containsExactly("120| Value: BAD (Polygon: 1)", "324| Value:  (Polygon: 1)");
    // reserve N needs no objective
    assertThat(run(one(with(polygon(100, "1"), Map.of("reserve", "N"))))).isEmpty();
  }

  @Test
  void siteIndexRules() {
    PolygonRow noSi = new PolygonRow(0, 42, 100, 7L, "A", "1", d("10.0"), 2000, null, null, null, "E", null, null,
        "IMM", "ART", null, "U", null, GeometrySource.NONE, null, null, false);
    assertThat(run(one(noSi))).containsExactly("121| Value: IMM (Polygon: 1)", "125| Value: E (Polygon: 1)");
    PolygonRow noSource = new PolygonRow(0, 42, 100, 7L, "A", "1", d("10.0"), 2000, null, null, d("20"), null, null,
        null, "IMM", "ART", null, "U", null, GeometrySource.NONE, null, null, false);
    assertThat(run(one(noSource))).containsExactly("124| Value: 20 (Polygon: 1)");
    lookups.invalidCodes.addAll(List.of("E", "X"));
    assertThat(run(one(with(polygon(100, "1"), Map.of("pattern", "X")))))
        .containsExactly("123| Value: E (Polygon: 1)", "126| Value: X (Polygon: 1)");
  }

  @Test
  void stockingStatusTypeAndSpecies() {
    PolygonRow noStatus = new PolygonRow(0, 42, 100, 7L, "A", "1", d("10.0"), 2000, null, null, d("20"), "E", null,
        null, null, null, null, "U", null, GeometrySource.NONE, null, null, false);
    assertThat(run(one(noStatus))).containsExactly("128| Value: Not submitted (Polygon: 1)", "131| Value:  (Polygon: 1)");
    lookups.invalidCodes.add("ZZZ");
    assertThat(run(one(with(polygon(100, "1"), Map.of("type", "ZZZ"))))).containsExactly(
        "130| Value: ZZZ (Polygon: 1)");
    lookups.invalidCodes.clear();
    lookups.missingXref.add("IMM/ART");
    assertThat(run(FcFixtures.valid())).containsExactly("131| Value: ART (Polygon: 1)");
    lookups.missingXref.clear();
    FcAccumulation noSpecies = acc(List.of(polygon(100, "1")), List.of(), List.of(), List.of(), List.of());
    assertThat(run(noSpecies)).containsExactly("158| Value: IMM  (Polygon: 1)");
  }

  @Test
  void spatialRequiredByCategory() {
    lookups.spatialRequired = LocalDate.of(2008, 4, 1);
    assertThat(run(FcFixtures.valid())).containsExactly(
        "205| Value: Category FTML Spatial Required As Of 2008-04-01 (Polygon: 1)");
    PolygonRow spatial = with(polygon(100, "1"), Map.of("source", GeometrySource.ORIGINAL, "geomArea", d("10.0")));
    assertThat(run(one(spatial))).isEmpty();
  }

  @Test
  void grossAreaTolerance() {
    lookups.grossArea = d("7.9");
    assertThat(run(FcFixtures.valid())).containsExactly("255| Value: 10 (Polygon: 1)");
    lookups.grossArea = d("8.0");
    assertThat(run(FcFixtures.valid())).isEmpty();
  }

  @Test
  void amalgamationNeedsForestCover() {
    FcAccumulation empty = new FcAccumulation(new FcContext("U", 1L, null, "O", null, null, Map.of()),
        List.of(), List.of(), List.of(), List.of(), List.of());
    assertThat(run(empty)).containsExactly("232|");
  }

  @Test
  void nonMappedAreas() {
    FcAccumulation a = acc(List.of(with(polygon(100, "1"), Map.of())),
        List.of(nonMap(100, null, "0", "MAT", "ZZZ"), nonMap(100, "A", "1.0", "NP", "UNN"),
            nonMap(100, "A", "2.0", "NP", "UNN")),
        List.of(layer(100, 500, "I")), List.of(species(100, 500, "PL", "100", "20", "5.0", 1)), List.of());
    lookups.invalidCodes.add("ZZZ");
    lookups.missingXref.add("MAT/ZZZ");
    assertThat(run(a)).containsExactly(
        "200| Value: A (Polygon: 1 NMC ID: A)",
        "200| Value: A (Polygon: 1 NMC ID: A)",
        "202| (Polygon: 1 NMC ID: Not present)",
        "201| Value: 0 (Polygon: 1 NMC ID: Not present)",
        "203| Value: MAT (Polygon: 1 NMC ID: Not present)",
        "130| Value: ZZZ (Polygon: 1 NMC ID: Not present)",
        "131| Value: MAT/ZZZ (Polygon: 1 NMC ID: Not present)");
  }

  @Test
  void layerCountersRepeatAsLegacy() {
    // Even and uneven layers mixed, plus a silviculture layer without its inventory layer: 3 layers -> x3.
    List<LayerRow> layers = List.of(layer(100, 1, "I"), layer(100, 2, "1"), layer(100, 3, "2S"));
    List<SpeciesRow> sp = List.of(species(100, 1, "PL", "100", "20", "5.0", 1),
        species(100, 2, "PL", "100", "20", "5.0", 1), species(100, 3, "PL", "100", "20", "5.0", 1));
    List<String> e = run(acc(List.of(polygon(100, "1")), List.of(), layers, sp, List.of()));
    assertThat(e.stream().filter(s -> s.startsWith("135|"))).hasSize(3);
    assertThat(e.stream().filter(s -> s.startsWith("129|"))).containsExactly(
        "129| Value: I Polygon No: 1", "129| Value: 1 Polygon No: 1", "129| Value: 2S Polygon No: 1");
  }

  @Test
  void rule332OnlyOnTheFirstLayer() {
    List<LayerRow> layers = List.of(layer(100, 1, "1"), layer(100, 2, "1S"));
    List<SpeciesRow> sp = List.of(species(100, 1, "PL", "100", "20", "5.0", 1),
        species(100, 2, "PL", "100", "20", "5.0", 1));
    assertThat(run(acc(List.of(polygon(100, "1")), List.of(), layers, sp, List.of())))
        .containsExactly("332| Value: 1 Polygon No: 1");
  }

  @Test
  void rule301RepeatsPerLayerAndSpeciesRequired() {
    List<LayerRow> layers = List.of(layer(100, 1, null), layer(100, 2, "V"));
    assertThat(run(acc(List.of(with(polygon(100, "1"), Map.of("status", "NP", "type", "UNN"))), List.of(), layers,
        List.of(), List.of()))).containsExactly(
            "301|", "159| Polygon 1 Layer ",
            "301|", "159| Polygon 1 Layer V");
  }

  @Test
  void layerValueRules() {
    LayerRow bad = new LayerRow(100, 1, "3", d("101"), d("0"), d("20000"), d("20000"), d("20000"), d("0"), "U");
    List<String> e = run(acc(List.of(with(polygon(100, "1"), Map.of("status", "MAT"))), List.of(),
        List.of(bad, layer(100, 2, "4")),
        List.of(species(100, 1, "PL", "100", "20", "5.0", 1), species(100, 2, "PL", "100", "20", "5.0", 1)),
        List.of()));
    assertThat(e).contains(
        "136| Value: 101 (Polygon: 1 Lyr: 3)",
        "137| Value: 0",
        "138| Value: 0 (Polygon: 1 Lyr: 3)",
        "265| Value: 20000 (Polygon: 1 Lyr: 3)",
        "264| Value: 20000 (Polygon: 1 Lyr: 3)",
        "266| Value: 20000 (Polygon: 1 Lyr: 3)",
        "150| Value: 3 (Polygon: 1)",
        "322| Value: 3 (Polygon: 1)");
    LayerRow over = new LayerRow(100, 1, "I", null, d("100"), d("200"), d("150"), d("300"), null, "U");
    assertThat(run(acc(List.of(polygon(100, "1")), List.of(), List.of(over),
        List.of(species(100, 1, "PL", "100", "20", "5.0", 1)), List.of()))).containsExactly(
            "138| Value: 100 (Polygon: 1 Lyr: I)",
            "147| Value: 150 (Polygon: 1 Lyr: I)",
            "144| Value: 200 (Polygon: 1 Lyr: I)",
            "148| Value: 300 (Polygon: 1 Lyr: I)");
  }

  @Test
  void rule329And145AndLayerCode() {
    LayerRow none = new LayerRow(100, 1, "I", null, null, null, null, null, null, "U");
    assertThat(run(acc(List.of(polygon(100, "1")), List.of(), List.of(none),
        List.of(species(100, 1, "PL", "100", "20", "5.0", 1)), List.of())))
        .containsExactly("329| Value:  (Polygon: 1)", "145| Value: I (Polygon: 1)");
    lookups.invalidCodes.add("I");
    List<String> e = run(acc(List.of(polygon(100, "1"), polygon(101, "1")), List.of(),
        List.of(layer(100, 1, "I"), layer(101, 2, "I")),
        List.of(species(100, 1, "PL", "100", "20", "5.0", 1), species(101, 2, "PL", "100", "20", "5.0", 1)),
        List.of()));
    assertThat(e).contains("132| Value: I (Polygon: 1)", "133| Value: I (Polygon: 1)");
  }

  @Test
  void speciesRules() {
    lookups.invalidCodes.add("XX");
    List<SpeciesRow> sp = List.of(
        species(100, 1, "XX", "50", null, null, 1),
        species(100, 1, "PL", "40", "1000", "100.0", 2),
        species(100, 1, "PL", "0", "20", "5.0", 3),
        species(100, 1, null, "5", null, null, 4));
    assertThat(run(acc(List.of(polygon(100, "1")), List.of(), List.of(layer(100, 1, "I")), sp, List.of())))
        .containsExactly(
            "154| Value: XX (Polygon: 1 Lyr: I)",
            "162| Value: XX (Polygon: 1 Lyr: I)",
            "163| Value: XX (Polygon: 1 Lyr: I)",
            "156| Value: PL (Polygon: 1 Lyr: I)",
            "253| Value: 100 (Polygon: 1 Lyr: I)",
            "254| Value: 1000 (Polygon: 1 Lyr: I)",
            "157| Value: 5 (Polygon: 1 Lyr: I)",
            "156| Value: PL (Polygon: 1 Lyr: I)",
            "160| Value: PL (Polygon: 1 Lyr: I)",
            "161| Value: 95 (Polygon: 1 Lyr: I)");
  }

  @Test
  void leadingSpeciesTieWithAgeAndHeightIsEnough() {
    List<SpeciesRow> sp = List.of(species(100, 1, "PL", "50", null, null, 1),
        species(100, 1, "FD", "50", "20", "5.0", 2));
    assertThat(run(acc(List.of(polygon(100, "1")), List.of(), List.of(layer(100, 1, "I")), sp, List.of())))
        .isEmpty();
  }

  @Test
  void elevenSpeciesInALayer() {
    List<SpeciesRow> sp = new ArrayList<>();
    for (int i = 0; i < 11; i++) sp.add(species(100, 1, "S" + i, i == 0 ? "90" : "1", "20", "5.0", i + 1));
    assertThat(run(acc(List.of(polygon(100, "1")), List.of(), List.of(layer(100, 1, "I")), sp, List.of())))
        .containsExactly("155| Value: 11 (Polygon: 1 Lyr: I)");
  }

  @Test
  void damageAgentRules() {
    lookups.invalidCodes.add("ZZ");
    FcAccumulation a = acc(List.of(polygon(100, "1")), List.of(), List.of(layer(100, 1, "I")),
        List.of(species(100, 1, "PL", "100", "20", "5.0", 1)),
        List.of(damage(1, 100, 1, "ZZ", null, null), damage(2, 100, 1, null, "150", "1.0"),
            damage(3, 100, 1, "DB", "-1", null)));
    assertThat(run(a)).containsExactly(
        "164| Value: ZZ (Polygon: 1 Lyr: I)",
        "167| Value: ZZ (Polygon: 1 Lyr: I)",
        "168| Value: ZZ (Polygon: 1 Lyr: I)",
        "166| Value: 150 (Polygon: 1 Lyr: I)",
        "192| Value: 150 (Polygon: 1 Lyr: I)",
        "168| Value: DB (Polygon: 1 Lyr: I)");
  }

  @Test
  void openingCategoryMissingKeepsPreviousValue() {
    lookups.category = Optional.empty();
    lookups.disturbances = 0;
    assertThat(run(FcFixtures.valid())).isEmpty();
  }

  @Test
  void toleranceHelpers() {
    assertThat(FcValidator.isReserve(" N ", "IMM")).isFalse();
    assertThat(FcValidator.isReserve("R", "NP")).isFalse();
    assertThat(FcValidator.isReserve("R", "NSR")).isTrue();
    assertThat(FcValidator.isPolygonAreaInTolerance(d("12.5"), d("10"))).isTrue();
    assertThat(FcValidator.isPolygonAreaInTolerance(d("12.6"), d("10"))).isFalse();
    assertThat(FcValidator.isPolygonAreaInTolerance(d("0"), null)).isTrue();
    assertThat(FcValidator.value(d("0.5"))).isEqualTo(" Value: .5");
  }
}
