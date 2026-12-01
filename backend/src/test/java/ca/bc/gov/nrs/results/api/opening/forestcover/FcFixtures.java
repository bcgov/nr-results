package ca.bc.gov.nrs.results.api.opening.forestcover;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.DamageRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.NonMapRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SpeciesRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Builders for accumulations and an in-memory {@link FcLookups}. */
final class FcFixtures {

  static final long OPENING = 42L;
  static final String USER = "IDIR\\TESTER";

  private FcFixtures() {}

  static BigDecimal d(String v) {
    return v == null ? null : new BigDecimal(v);
  }

  /** A valid-looking IMM polygon (no reserve), area 10, ref year 2000, SI 20 with source, SU resolved. */
  static PolygonRow polygon(long fc, String poly) {
    return new PolygonRow(0, OPENING, fc, 7L, "A", poly, d("10.0"), 2000, null, null, d("20"), "E", null, null,
        "IMM", "ART", null, USER, null, GeometrySource.NONE, null, null, false);
  }

  static LayerRow layer(long fc, long id, String code) {
    return new LayerRow(fc, id, code, null, d("1000"), d("800"), d("800"), d("700"), null, USER);
  }

  static SpeciesRow species(long fc, long layer, String code, String pct, String age, String height, int order) {
    return new SpeciesRow(fc, layer, code, d(pct), d(age), d(height), order, USER);
  }

  static DamageRow damage(long id, long fc, long layer, String code, String pct, String area) {
    return new DamageRow(id, fc, layer, OPENING, code, d(pct), d(area), USER);
  }

  static NonMapRow nonMap(long fc, String id, String area, String status, String type) {
    return new NonMapRow(fc, id, d(area), status, type);
  }

  static FcAccumulation acc(List<PolygonRow> p, List<NonMapRow> n, List<LayerRow> l, List<SpeciesRow> s,
      List<DamageRow> d) {
    return new FcAccumulation(FcContext.online(USER), p, n, l, s, d);
  }

  /** One valid polygon with a single I layer and one leading species. */
  static FcAccumulation valid() {
    return acc(List.of(polygon(100, "1")), List.of(), List.of(layer(100, 500, "I")),
        List.of(species(100, 500, "PL", "100", "20", "5.0", 1)), List.of());
  }

  static PolygonRow with(PolygonRow p, Map<String, Object> changes) {
    Map<String, Object> m = new HashMap<>(changes);
    return new PolygonRow(p.draftIndex(), p.openingId(), p.forestCoverId(),
        (Long) m.getOrDefault("ssu", p.stockingStandardUnitId()),
        (String) m.getOrDefault("su", p.standardsUnitId()),
        (String) m.getOrDefault("poly", p.silvPolygonNo()),
        (BigDecimal) m.getOrDefault("area", p.silvPolygonArea()),
        (Integer) m.getOrDefault("refYear", p.referenceYear()),
        (String) m.getOrDefault("reserve", p.silvReserveCode()),
        (String) m.getOrDefault("objective", p.silvReserveObjectiveCode()),
        (BigDecimal) m.getOrDefault("siteIndex", p.siteIndex()),
        (String) m.getOrDefault("siSource", p.siteIndexSourceCode()),
        (String) m.getOrDefault("pattern", p.treeCoverPatternCode()),
        (Integer) m.getOrDefault("reentry", p.reentryYear()),
        (String) m.getOrDefault("status", p.stockingStatusCode()),
        (String) m.getOrDefault("type", p.stockingTypeCode()),
        p.resultsSubmissionId(), p.submittedBy(),
        (String) m.getOrDefault("species", p.treeSpeciesCode()),
        (GeometrySource) m.getOrDefault("source", p.geometrySource()),
        (Long) m.getOrDefault("geomFc", p.geometryForestCoverId()),
        (BigDecimal) m.getOrDefault("geomArea", p.geometryArea()),
        p.includeExhibitA());
  }

  /** Everything valid by default; tweak the public fields. */
  static final class FakeLookups implements FcLookups {
    final Set<String> invalidCodes = new HashSet<>();
    final Set<String> missingXref = new HashSet<>();
    final Map<String, Long> existingPolygons = new HashMap<>();
    final Map<String, List<Integer>> referenceYears = new HashMap<>();
    Optional<String> category = Optional.of("FTML");
    boolean categoryPlan = true;
    long disturbances = 1;
    LocalDate spatialRequired;
    BigDecimal grossArea = d("100.0");
    final Map<String, List<Long>> ssus = new HashMap<>(Map.of("A", List.of(7L)));
    LocalDate today = LocalDate.of(2026, 11, 30);
    final List<String> calls = new ArrayList<>();

    @Override
    public boolean codeEffective(CodeTable table, String code) {
      calls.add(table + ":" + code);
      return code != null && !invalidCodes.contains(code);
    }

    @Override
    public boolean statusTypeXref(String status, String type) {
      return status != null && type != null && !missingXref.contains(status + "/" + type);
    }

    @Override
    public long existingPolygonCount(long openingId, String polygonNo) {
      return polygonNo == null ? 0 : existingPolygons.getOrDefault(polygonNo.trim(), 0L);
    }

    @Override
    public List<Integer> existingReferenceYears(long openingId, String polygonNo) {
      return referenceYears.getOrDefault(polygonNo, List.of());
    }

    @Override
    public Optional<String> openingCategory(long openingId) {
      return category;
    }

    @Override
    public boolean isCategoryPlan(String openCategoryCode) {
      return categoryPlan && openCategoryCode != null;
    }

    @Override
    public long disturbanceCount(long openingId) {
      return disturbances;
    }

    @Override
    public LocalDate spatialRequiredDate(String openCategoryCode, String businessAreaDescription) {
      return spatialRequired;
    }

    @Override
    public BigDecimal primeOpeningGrossArea(long openingId) {
      return grossArea;
    }

    @Override
    public List<Long> ssuIds(long openingId, String standardsUnitId) {
      return ssus.getOrDefault(standardsUnitId, List.of());
    }

    @Override
    public LocalDate today() {
      return today;
    }
  }
}
