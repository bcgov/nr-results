package ca.bc.gov.nrs.results.api.opening.forestcover;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.DamageRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.NonMapRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SpeciesRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcLookups.CodeTable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION} (nr-mof-db {@code PACKAGE_BODIES/
 * V9.00862__RESULTS_FOR_COVER_VALIDATION.sql}; docs/legacy/plsql-catalog.md §2.7 "RESULTS_FOR_COVER_VALIDATION",
 * docs/legacy/esf-submissions.md for the texts) over an in-memory {@link FcAccumulation}.
 *
 * <p>Order: {@code VALIDATE_FOREST_COVER} → {@code VALIDATE_NONMAP_AREA} → {@code VALIDATE_LAYER} →
 * {@code VALIDATE_LAYER_SPECIES} → {@code VALIDATE_FORHEALTH_RSLT} → {@code VALIDATE_MILESTONE}. Every rule runs and
 * every failure adds one {@link FcError}, in that order (the cursor orders of each procedure are reproduced). The same
 * entry point serves the online save and, in phase 9, the ESF submission (the {@link FcAccumulation.FcContext} carries
 * the submission-only inputs).
 *
 * <p>Legacy quirks kept on purpose (register candidates, see docs/forest-cover.md):
 * <ul>
 *   <li>rule 274 reads the opening category of the previous polygon (fetched after the check), so it never fires for
 *       the first polygon;</li>
 *   <li>{@code VALIDATE_LAYER} re-scans every layer of the polygon for each layer without resetting its counters, so
 *       301 / 135 / 129 repeat once per layer and 332 can only fire on the first layer;</li>
 *   <li>302 prints the re-entry year twice; 150's text still names layers it no longer applies to;</li>
 *   <li>the leading-species edits (162 / 163) also apply to reserves, despite the comment;</li>
 *   <li>{@code RESULTS_SPATIAL_UTIL.calculate_su} returns NULL (feature rolled back), so 283 always fires when its
 *       other conditions hold.</li>
 * </ul>
 */
@Component
public class FcValidator {

  static final Set<String> SITE_INDEX_STATUSES = Set.of("IMM", "MAT", "NSR");
  static final Set<String> RESERVE_STATUSES = Set.of("MAT", "IMM", "NSR");
  static final Set<String> UNEVEN_LAYERS = Set.of("1", "1S", "2", "2S", "3", "3S", "4", "4S");
  static final Set<String> NO_BASAL_LAYERS = Set.of("3", "3S", "4", "4S");
  static final Set<String> TOTAL_STEMS_LAYERS = Set.of("I", "1", "2", "3", "4");
  static final Set<String> BASAL_LAYERS = Set.of("I", "1");
  static final Set<String> ODD_LAYERS = Set.of("1", "2", "3", "4");
  /** {@code RESULTS_CONSTANTS.C_OPEN_ACTION_AMALG}. */
  static final String ACTION_AMALG = "O";
  static final String BUSINESS_AREA = "OPENING";
  static final DateTimeFormatter YYYY_MM_DD = DateTimeFormatter.ofPattern("uuuu-MM-dd");

  private final FcLookups lookups;

  public FcValidator(FcLookups lookups) {
    this.lookups = lookups;
  }

  /** {@code FOREST_COVER_VALIDATION}: every error, in legacy order; empty when the submission is valid. */
  public List<FcError> validate(FcAccumulation acc) {
    Run run = new Run(acc);
    run.validateForestCover();
    run.validateNonMapArea();
    run.validateLayer();
    run.validateLayerSpecies();
    run.validateForhealthRslt();
    run.validateMilestone();
    return run.errors;
  }

  /**
   * {@code is_spatial_only}: at least one polygon, and every polygon has all attributes blank, spatial present and an
   * existing polygon of the opening with the same {@code TRIM(silv_polygon_no)} (the join counts each match, so
   * duplicates in {@code FOREST_COVER} can tip the count). Also read by {@code PROCESS_FOREST_COVER}.
   */
  public boolean isSpatialOnly(FcAccumulation acc) {
    long submitted = acc.polygons().size();
    long spatialOnly = 0;
    for (PolygonRow p : acc.polygons()) {
      if (p.silvPolygonArea() == null && p.referenceYear() == null && p.silvReserveCode() == null
          && p.silvReserveObjectiveCode() == null && p.siteIndex() == null && p.siteIndexSourceCode() == null
          && p.treeCoverPatternCode() == null && p.reentryYear() == null && p.stockingStatusCode() == null
          && p.stockingTypeCode() == null && p.spatialPresent()) {
        spatialOnly += lookups.existingPolygonCount(p.openingId(), p.silvPolygonNo());
      }
    }
    return submitted == spatialOnly && submitted > 0;
  }

  /** {@code is_reserve}: reserve code other than 'N' (TRIM / NVL) and status MAT, IMM or NSR. */
  static boolean isReserve(String reserveCode, String stockingStatusCode) {
    String r = reserveCode == null ? "N" : reserveCode.trim();
    return !"N".equals(r) && stockingStatusCode != null && RESERVE_STATUSES.contains(stockingStatusCode);
  }

  /** {@code is_polygon_area_in_tolerance}: {@code NVL(total,0) <= NVL(gross,0) * 1.25}. */
  static boolean isPolygonAreaInTolerance(BigDecimal total, BigDecimal gross) {
    return nvl(total).compareTo(nvl(gross).multiply(new BigDecimal("1.25"))) <= 0;
  }

  /** {@code is_avg_age_in_tolerance}: 1..999 (the status argument is unused). */
  static boolean isAvgAgeInTolerance(BigDecimal age) {
    return age != null && age.compareTo(BigDecimal.ONE) >= 0 && age.compareTo(new BigDecimal("999")) <= 0;
  }

  /** {@code is_avg_height_in_tolerance}: 0.1..99.9. */
  static boolean isAvgHeightInTolerance(BigDecimal h) {
    return h != null && h.compareTo(new BigDecimal("0.1")) >= 0 && h.compareTo(new BigDecimal("99.9")) <= 0;
  }

  /** {@code is_total_stems_in_tolerance}: {@code NVL(x,0) <= 100000}. */
  static boolean isTotalStemsInTolerance(BigDecimal x) {
    return nvl(x).compareTo(new BigDecimal("100000")) <= 0;
  }

  /** {@code is_ws_stems_in_tolerance} / {@code is_total_ws_stems_in_tolerance} / {@code is_fg_stems_in_tolerance}. */
  static boolean isStemsInTolerance10000(BigDecimal x) {
    return nvl(x).compareTo(new BigDecimal("10000")) <= 0;
  }

  private static BigDecimal nvl(BigDecimal v) {
    return v == null ? BigDecimal.ZERO : v;
  }

  /** {@code ' Value: '||x} with Oracle's implicit {@code TO_CHAR}. */
  static String value(Object x) {
    return " Value: " + text(x);
  }

  /** Oracle string concatenation of a value: NULL is nothing, numbers as {@code TO_CHAR}. */
  static String text(Object x) {
    if (x == null) return "";
    if (x instanceof BigDecimal b) return OracleText.number(b);
    return x.toString();
  }

  static String nvl(String s, String dflt) {
    return s == null ? dflt : s;
  }

  // ── one validation run (the procedures' local state) ────────────────

  private final class Run {
    final FcAccumulation acc;
    final List<FcError> errors = new ArrayList<>();
    final Map<CodeTable, Map<String, Boolean>> codeCache = new EnumMap<>(CodeTable.class);
    LocalDate today;

    Run(FcAccumulation acc) {
      this.acc = acc;
    }

    /** {@code SYSDATE} (one read per run). */
    LocalDate today() {
      if (today == null) today = lookups.today();
      return today;
    }

    void add(int number, String suffix) {
      errors.add(FcError.of(number, suffix));
    }

    boolean effective(CodeTable t, String code) {
      if (code == null) return false;
      return codeCache.computeIfAbsent(t, k -> new HashMap<>())
          .computeIfAbsent(code, c -> lookups.codeEffective(t, c));
    }

    long speciesCount(long fc) {
      return acc.species().stream().filter(s -> s.forestCoverId() == fc).count();
    }

    long speciesCount(long fc, long layer) {
      return acc.species().stream().filter(s -> s.forestCoverId() == fc && s.forestCoverLayerId() == layer).count();
    }

    Optional<PolygonRow> polygonOf(long fc) {
      return acc.polygons().stream().filter(p -> p.forestCoverId() == fc).findFirst();
    }

    // ── VALIDATE_FOREST_COVER ──

    void validateForestCover() {
      String actionCode = acc.context().openingActionCode();
      int count = acc.polygons().size();
      if (count > 300) add(151, value(count));

      boolean forestCoverSubmitted = false;
      if (isSpatialOnly(acc)) {
        if (!acc.nonMaps().isEmpty() || !acc.layers().isEmpty() || !acc.species().isEmpty()) add(206, null);
      } else {
        Long openingId = null;
        String msg = null;
        BigDecimal totalGrossArea = BigDecimal.ZERO; // NUMBER(10,1)
        String lOpenCategory = null;                  // l_open_category_code (procedure state)
        LocalDate submitDate = null;                  // v_submit_date (procedure state)
        String vOpenCategory = null;                  // v_open_category_code (procedure state)

        for (PolygonRow p : sorted(acc.polygons(), Comparator.comparingLong(PolygonRow::forestCoverId))) {
          forestCoverSubmitted = true;
          openingId = p.openingId();
          String poly = p.silvPolygonNo();
          Long ssu = p.stockingStandardUnitId();
          BigDecimal area = p.area();
          totalGrossArea = totalGrossArea.add(nvl(area)).setScale(1, RoundingMode.HALF_UP);
          msg = " (Polygon: " + nvl(poly, "Not present") + ")";

          // 274: legacy tests the category before fetching it, so it is the previous polygon's (kept).
          if (lOpenCategory != null && lOpenCategory.startsWith("FT") && lookups.disturbanceCount(openingId) <= 0) {
            add(274, "Opening Id: " + openingId);
          }
          boolean reserve = isReserve(p.silvReserveCode(), p.stockingStatusCode());
          // c_opening_category: FETCH of no row leaves the previous value.
          Optional<String> cat = lookups.openingCategory(openingId);
          if (cat.isPresent()) lOpenCategory = cat.get().isEmpty() ? null : cat.get();
          boolean categoryPlan = lookups.isCategoryPlan(lOpenCategory);

          if (poly != null) {
            final Long fssu = ssu;
            final long fop = openingId;
            long sameSu = acc.polygons().stream().filter(o -> o.openingId() == fop && poly.equals(o.silvPolygonNo())
                && fssu != null && fssu.equals(o.stockingStandardUnitId())).count();
            if (sameSu > 1) add(182, value(poly));
            long same = acc.polygons().stream()
                .filter(o -> o.openingId() == fop && poly.equals(o.silvPolygonNo())).count();
            if (same > 1) add(114, value(poly));
          } else {
            add(153, value(null));
          }

          if (p.standardsUnitId() != null) {
            // standard_unit_cur (standards temp UNION STOCKING_STANDARD_UNIT): the last row wins.
            List<Long> found = new ArrayList<>();
            Long submitted = acc.context().submittedStandards().get(p.standardsUnitId());
            if (submitted != null) found.add(submitted);
            found.addAll(lookups.ssuIds(openingId, p.standardsUnitId()));
            if (!found.isEmpty()) ssu = found.get(found.size() - 1);
            if (ssu == null) add(193, " Value: SU: " + p.standardsUnitId() + msg);
          } else if (p.stockingStatusCode() != null && Set.of("IMM", "NSR").contains(p.stockingStatusCode())
              && !reserve && categoryPlan) {
            // RESULTS_SPATIAL_UTIL.calculate_su always returns NULL (derivation rolled back).
            if (calculateSu(p) == null) add(283, value(msg));
          }

          if (area != null && area.signum() <= 0) {
            add(115, value(area) + msg);
          } else if (area == null) {
            add(116, value(null) + msg);
          }

          Integer ry = p.referenceYear();
          if (ry != null && (ry < 1901 || ry > 9998)) {
            add(117, value(ry) + msg);
          } else if (ry != null && ry > today().getYear()) {
            add(118, value(ry) + msg);
          }
          if (ry != null && p.reentryYear() != null && ry >= p.reentryYear()) {
            add(302, " Value: re-entry year(" + p.reentryYear() + ") must be greater than reference year("
                + p.reentryYear() + ")" + msg);
          }
          if (ry != null) {
            for (Integer existing : lookups.existingReferenceYears(openingId, poly)) {
              if (existing != null && ry < existing) add(152, value(ry) + msg);
            }
          } else if (reserve) {
            add(204, value(null) + msg);
          }

          String rc = p.silvReserveCode();
          String ro = p.silvReserveObjectiveCode();
          boolean typeValid = false;
          boolean objValid = false;
          if (rc != null) {
            typeValid = effective(CodeTable.SILV_RESERVE_CODE, rc);
            if (!typeValid) add(119, value(rc) + msg);
          }
          if (ro != null) {
            objValid = effective(CodeTable.SILV_RESERVE_OBJECTIVE_CODE, ro);
            if (!objValid) add(120, value(ro) + msg);
          }
          if ((rc == null || !rc.equals("N")) && typeValid != objValid) add(324, value(msg));

          String status = p.stockingStatusCode();
          if (status != null && SITE_INDEX_STATUSES.contains(status) && (rc == null || rc.equals("N"))
              && p.siteIndex() == null) {
            add(121, value(status) + msg);
          }
          String sis = p.siteIndexSourceCode();
          if (sis != null && !effective(CodeTable.SITE_INDEX_SOURCE_CODE, sis)) add(123, value(sis) + msg);
          BigDecimal si = p.siteIndex();
          if (si != null && si.signum() > 0 && sis == null) {
            add(124, value(si) + msg);
          } else if ((si == null || si.signum() == 0) && sis != null) {
            add(125, value(sis) + msg);
          }
          String tcp = p.treeCoverPatternCode();
          if (tcp != null && !effective(CodeTable.TREE_COVER_PATTERN_CODE, tcp)) add(126, value(tcp) + msg);
          Integer re = p.reentryYear();
          if (re != null && (re < 1901 || re > 9998)) add(127, value(re) + msg);
          if (!effective(CodeTable.STOCKING_STATUS_CODE, status)) add(128, value(nvl(status, "Not submitted")) + msg);
          String type = p.stockingTypeCode();
          if (type != null && !effective(CodeTable.STOCKING_TYPE_CODE, type)) add(130, value(type) + msg);
          if (!lookups.statusTypeXref(status, type)) add(131, value(type) + msg);
          if (status != null && Set.of("IMM", "MAT").contains(status) && (rc == null || rc.equals("N"))
              && speciesCount(p.forestCoverId()) == 0) {
            add(158, value(status) + " " + text(rc) + msg);
          }

          if (!p.spatialPresent()) {
            // sub_cur: (1) submitted category (ESF opening temp) before (2) the stored one; first row.
            Optional<String> stored = lookups.openingCategory(openingId);
            String submittedCat = acc.context().submittedOpenCategoryCode();
            LocalDate day = acc.context().submissionDate() != null ? acc.context().submissionDate() : today();
            // Row (1) exists whenever the XML opening temp has a row, even with a NULL category (always NULL in
            // PROD, where ACCUMULATE_OPENING no longer stores the submitted category).
            if (acc.context().submittedOpeningRow() || submittedCat != null) {
              submitDate = day;
              vOpenCategory = submittedCat;
            } else if (stored.isPresent()) {
              submitDate = day;
              vOpenCategory = stored.get().isEmpty() ? null : stored.get();
            }
            LocalDate required = lookups.spatialRequiredDate(vOpenCategory, BUSINESS_AREA);
            if (submitDate != null && required != null && submitDate.isAfter(required)) {
              add(205, " Value: Category " + text(vOpenCategory) + " Spatial Required As Of "
                  + required.format(YYYY_MM_DD) + msg);
            }
          }
        }

        // c_sub_area (submitted gross area) else c_open_area (the prime CBOA).
        BigDecimal gross = acc.context().submittedOpeningGrossArea();
        if (gross == null && openingId != null) gross = lookups.primeOpeningGrossArea(openingId);
        if (!isPolygonAreaInTolerance(totalGrossArea, gross)) add(255, value(totalGrossArea) + text(msg));
      }

      if (ACTION_AMALG.equals(actionCode) && !forestCoverSubmitted) add(232, null);
    }

    /** {@code RESULTS_SPATIAL_UTIL.calculate_su}: "This feature has been rolled back ... RETURN NULL". */
    Long calculateSu(PolygonRow p) {
      return null;
    }

    // ── VALIDATE_NONMAP_AREA ──

    void validateNonMapArea() {
      List<NonMapRow> rows = acc.nonMaps().stream().filter(n -> polygonOf(n.forestCoverId()).isPresent()).toList();
      rows = sorted(rows, Comparator.comparingLong(NonMapRow::forestCoverId)
          .thenComparing(NonMapRow::nonMappedAreaId, Comparator.nullsLast(Comparator.naturalOrder())));
      for (NonMapRow n : rows) {
        String poly = polygonOf(n.forestCoverId()).map(PolygonRow::silvPolygonNo).orElse(null);
        String msg = " (Polygon: " + nvl(poly, "Not present") + " NMC ID: " + nvl(n.nonMappedAreaId(), "Not present")
            + ")";
        if (n.nonMappedAreaId() == null) {
          add(202, msg);
        } else {
          long dup = acc.nonMaps().stream().filter(o -> o.forestCoverId() == n.forestCoverId()
              && n.nonMappedAreaId().equals(o.nonMappedAreaId())).count();
          if (dup > 1) add(200, value(n.nonMappedAreaId()) + msg);
        }
        if (nvl(n.nonMappedArea()).signum() <= 0) add(201, value(n.nonMappedArea()) + msg);
        String status = n.stockingStatusCode();
        if (!effective(CodeTable.STOCKING_STATUS_CODE, status) || "MAT".equals(status) || "IMM".equals(status)) {
          add(203, value(nvl(status, "Not present")) + msg);
        }
        String type = n.stockingTypeCode();
        if (type != null && !effective(CodeTable.STOCKING_TYPE_CODE, type)) add(130, value(type) + msg);
        if (status != null && type != null && !lookups.statusTypeXref(status, type)) {
          add(131, value(status + "/" + type) + msg);
        }
      }
    }

    // ── VALIDATE_LAYER ──

    void validateLayer() {
      List<PolygonRow> polygons = sorted(acc.polygons(), Comparator.comparing(PolygonRow::silvPolygonNo,
          Comparator.nullsLast(Comparator.naturalOrder())));
      for (PolygonRow p : polygons) {
        long fc = p.forestCoverId();
        String poly = p.silvPolygonNo();
        int countEven = 0;
        int countOdd = 0;
        int countOddLayers = 0;
        Set<String> present = new java.util.HashSet<>();
        boolean reserve = isReserve(p.silvReserveCode(), p.stockingStatusCode());
        String status = p.stockingStatusCode();
        String msgPolygon = " (Polygon: " + nvl(poly, "Not present") + ")";
        List<LayerRow> layers = sorted(acc.layers().stream().filter(l -> l.forestCoverId() == fc).toList(),
            Comparator.comparingLong(LayerRow::forestCoverLayerId));

        if (!reserve && "IMM".equals(status)) {
          BigDecimal stems = sum(layers, l -> TOTAL_STEMS_LAYERS.contains(l.forestCoverLayerCode()),
              LayerRow::totalStemsPerHa);
          BigDecimal basal = sum(layers, l -> BASAL_LAYERS.contains(l.forestCoverLayerCode()), LayerRow::basalArea);
          if (!layers.isEmpty() && stems == null && basal == null) add(329, value(msgPolygon));
        }

        for (LayerRow l : layers) {
          String code = l.forestCoverLayerCode();
          // for_lay_cur: every layer of the polygon again; the counters are not reset per layer (kept).
          for (LayerRow m : layers) {
            String c = m.forestCoverLayerCode();
            if (c == null) add(301, null);
            String first = c == null ? null : c.substring(0, 1);
            if ("S".equals(first) || "I".equals(first)) {
              countEven++;
            } else if (first != null && ODD_LAYERS.contains(first)) {
              countOdd++;
            }
            if (c != null && ODD_LAYERS.contains(c)) countOddLayers++;
            if (c != null) present.add(c);
          }
          if (countEven > 0 && countOdd > 0) add(135, value(poly));
          if (missingInventory(present, "S", "I") || missingInventory(present, "1S", "1")
              || missingInventory(present, "2S", "2") || missingInventory(present, "3S", "3")
              || missingInventory(present, "4S", "4")) {
            add(129, " Value: " + text(code) + " Polygon No: " + text(poly));
          } else if (countEven == 0 && countOddLayers == 1) {
            add(332, " Value: " + text(code) + " Polygon No: " + text(poly));
          }

          String msgLyr = " (Polygon: " + nvl(poly, "Not present") + " Lyr: " + nvl(code, "Not present") + ")";
          boolean layered = !("I".equals(code) || "S".equals(code));
          if (speciesCount(fc, l.forestCoverLayerId()) == 0) {
            add(159, " Polygon " + text(poly) + " Layer " + text(code));
          }
          if (code != null && !effective(CodeTable.FOREST_COVER_LAYER_CODE, code)) add(132, value(code) + msgPolygon);
          if (code != null && poly != null) {
            long same = acc.layers().stream().filter(o -> code.equals(o.forestCoverLayerCode())
                && polygonOf(o.forestCoverId()).map(q -> poly.equals(q.silvPolygonNo())).orElse(false)).count();
            if (same > 1) add(133, value(code) + msgPolygon);
          }
          BigDecimal cc = l.crownClosurePct();
          if (cc != null && cc.compareTo(new BigDecimal("100")) > 0) add(136, value(cc) + msgLyr);

          BigDecimal ts = l.totalStemsPerHa();
          if (ts != null && ts.signum() <= 0 && "NSR".equals(status)) {
            if (speciesCount(fc, l.forestCoverLayerId()) > 0 && layered) add(137, value(ts) + msgLyr);
          } else if (ts != null && ts.signum() <= 0 && status != null && !"NSR".equals(status)) {
            add(137, value(ts));
          }
          BigDecimal ws = l.wellSpacedStemsPerHa();
          if (ts != null && ws != null && ts.compareTo(ws) < 0) add(138, value(ts) + msgLyr);
          if (!isTotalStemsInTolerance(ts)) add(252, value(ts) + msgLyr);
          if (code != null && !UNEVEN_LAYERS.contains(code)
              && (code.endsWith("S") || !silviLayerPresent(fc, code))
              && ws == null && status != null && !"MAT".equals(status) && !reserve) {
            add(145, value(code) + msgPolygon);
          }
          if (ws != null && ts != null && ts.signum() > 0 && ws.compareTo(ts) > 0) add(147, value(ws) + msgLyr);
          if (!isStemsInTolerance10000(ws)) add(265, value(ws) + msgLyr);
          BigDecimal tws = l.totalWellSpacedStemsPerHa();
          if (ts != null && ts.signum() > 0 && tws != null && tws.compareTo(ts) > 0) add(144, value(tws) + msgLyr);
          if (!isStemsInTolerance10000(tws)) add(264, value(tws) + msgLyr);
          BigDecimal fg = l.freeGrowingStemsPerHa();
          if (fg != null && ts != null && ts.signum() > 0 && fg.compareTo(ts) > 0) add(148, value(fg) + msgLyr);
          if (!isStemsInTolerance10000(fg)) add(266, value(fg) + msgLyr);
          BigDecimal ba = l.basalArea();
          if (!reserve && code != null && NO_BASAL_LAYERS.contains(code) && ba != null) add(150, value(code) + msgPolygon);
          if (ba != null && (ba.compareTo(BigDecimal.ONE) < 0 || ba.compareTo(new BigDecimal("200")) > 0)) {
            add(322, value(code) + msgPolygon);
          }
        }
      }
    }

    /** {@code silvi_layer_present}: a layer coded {@code <code>S} ({@code 'I'} looks for {@code 'S'}). */
    boolean silviLayerPresent(long fc, String code) {
      String want = ("I".equals(code) ? "" : code) + "S";
      return acc.layers().stream().anyMatch(l -> l.forestCoverId() == fc && want.equals(l.forestCoverLayerCode()));
    }

    // ── VALIDATE_LAYER_SPECIES ──

    void validateLayerSpecies() {
      List<SpeciesRow> rows = acc.species().stream()
          .filter(s -> polygonOf(s.forestCoverId()).isPresent() && layerOf(s).isPresent()).toList();
      rows = sorted(rows, speciesOrder());
      long prevLayer = -99999999L;
      for (SpeciesRow s : rows) {
        String poly = polygonOf(s.forestCoverId()).map(PolygonRow::silvPolygonNo).orElse(null);
        String layerCode = layerOf(s).map(LayerRow::forestCoverLayerCode).orElse(null);
        String msg = " (Polygon: " + nvl(poly, "Not present") + " Lyr: " + nvl(layerCode, "Not present") + ")";
        String code = s.treeSpeciesCode();
        if (code != null && !effective(CodeTable.TREE_SPECIES_CODE, code)) add(154, value(code) + msg);
        if (code != null) {
          long dup = acc.species().stream().filter(o -> o.forestCoverId() == s.forestCoverId()
              && o.forestCoverLayerId() == s.forestCoverLayerId() && code.equals(o.treeSpeciesCode())).count();
          if (dup > 1) add(156, value(code) + msg);
        }
        BigDecimal pct = s.treeSpeciesPct();
        if (pct != null && pct.signum() > 0 && code == null) add(157, value(pct) + msg);
        if (code != null && (pct == null || pct.compareTo(BigDecimal.ONE) < 0
            || pct.compareTo(new BigDecimal("100")) > 0)) {
          add(160, value(code) + msg);
        }
        if (s.avgHeight() != null && !isAvgHeightInTolerance(s.avgHeight())) add(253, value(s.avgHeight()) + msg);
        if (s.avgAge() != null && !isAvgAgeInTolerance(s.avgAge())) add(254, value(s.avgAge()) + msg);
        if (s.forestCoverLayerId() != prevLayer) {
          if (code != null && s.avgAge() == null && !leadingWithAgeAndHeight(s)) add(162, value(code) + msg);
          if (code != null && s.avgHeight() == null && !leadingWithAgeAndHeight(s)) add(163, value(code) + msg);
        }
        prevLayer = s.forestCoverLayerId();
      }

      List<LayerRow> layers = sorted(acc.layers().stream().filter(l -> polygonOf(l.forestCoverId()).isPresent())
          .toList(), Comparator.comparingLong(LayerRow::forestCoverId)
          .thenComparingLong(LayerRow::forestCoverLayerId));
      for (LayerRow l : layers) {
        String poly = polygonOf(l.forestCoverId()).map(PolygonRow::silvPolygonNo).orElse(null);
        String msg = " (Polygon: " + nvl(poly, "Not present") + " Lyr: " + nvl(l.forestCoverLayerCode(), "Not present")
            + ")";
        List<SpeciesRow> of = acc.species().stream().filter(s -> s.forestCoverId() == l.forestCoverId()
            && s.forestCoverLayerId() == l.forestCoverLayerId()).toList();
        if (of.size() > 10) add(155, value(of.size()) + msg);
        // percent_cur: SUM over the layer's species (NULL when none / all NULL; NULL <> 100 is not true).
        BigDecimal sum = null;
        for (SpeciesRow s : of) {
          if (s.treeSpeciesPct() != null) sum = sum == null ? s.treeSpeciesPct() : sum.add(s.treeSpeciesPct());
        }
        if (sum != null && sum.compareTo(new BigDecimal("100")) != 0) add(161, value(sum) + msg);
      }
    }

    /** Another row of the layer with a code, age and height and the same percent ({@code v_count_records > 0}). */
    boolean leadingWithAgeAndHeight(SpeciesRow s) {
      return acc.species().stream().anyMatch(o -> o.forestCoverId() == s.forestCoverId()
          && o.forestCoverLayerId() == s.forestCoverLayerId() && o.treeSpeciesCode() != null && o.avgAge() != null
          && o.avgHeight() != null && s.treeSpeciesPct() != null && o.treeSpeciesPct() != null
          && o.treeSpeciesPct().compareTo(s.treeSpeciesPct()) == 0);
    }

    Optional<LayerRow> layerOf(SpeciesRow s) {
      return acc.layers().stream().filter(l -> l.forestCoverId() == s.forestCoverId()
          && l.forestCoverLayerId() == s.forestCoverLayerId()).findFirst();
    }

    // ── VALIDATE_FORHEALTH_RSLT ──

    void validateForhealthRslt() {
      List<DamageRow> rows = acc.damages().stream().filter(d -> polygonOf(d.forestCoverId()).isPresent()
          && acc.layers().stream().anyMatch(l -> l.forestCoverId() == d.forestCoverId()
              && l.forestCoverLayerId() == d.forestCoverLayerId())).toList();
      rows = sorted(rows, Comparator.comparingLong(DamageRow::forestCoverId)
          .thenComparingLong(DamageRow::forestCoverLayerId));
      for (DamageRow d : rows) {
        String poly = polygonOf(d.forestCoverId()).map(PolygonRow::silvPolygonNo).orElse(null);
        String layerCode = acc.layers().stream().filter(l -> l.forestCoverId() == d.forestCoverId()
            && l.forestCoverLayerId() == d.forestCoverLayerId()).findFirst()
            .map(LayerRow::forestCoverLayerCode).orElse(null);
        String msg = " (Polygon: " + nvl(poly, "Not present") + " Lyr: " + nvl(layerCode, "Not present") + ")";
        String code = d.silvDamageAgentCode();
        if (code != null && !effective(CodeTable.SILV_DAMAGE_AGENT_CODE, code)) add(164, value(code) + msg);
        if (code != null) {
          long dup = acc.damages().stream().filter(o -> o.forestCoverId() == d.forestCoverId()
              && o.forestCoverLayerId() == d.forestCoverLayerId() && code.equals(o.silvDamageAgentCode())).count();
          if (dup > 1) add(165, value(code) + msg);
        }
        BigDecimal pct = d.incidencePct();
        BigDecimal area = d.incidenceArea();
        if (pct != null && pct.signum() > 0 && code == null) add(166, value(pct) + msg);
        if (code != null && (area == null || area.signum() < 0) && pct == null) add(167, value(code) + msg);
        if (code != null && area == null && (pct == null || pct.signum() < 0)) add(168, value(code) + msg);
        if (pct != null && pct.compareTo(new BigDecimal("100")) > 0) add(192, value(pct) + msg);
      }
    }

    // ── VALIDATE_MILESTONE ──

    /**
     * {@code VALIDATE_MILESTONE} reads {@code RESULTS_ACCUMU_MILESTONE_TEMP}, which only an XML submission fills
     * (errors 74, 169, 170, 171, 238, 239). Online it has no rows, so nothing happens; the XML upload runs it right
     * after {@link #validate} (it is the last step before {@code RETURN_ERRORS}), see
     * {@code xml.activity.XmlForestCoverMilestoneValidator}.
     */
    void validateMilestone() {
      // Online: no milestone temp rows.
    }
  }

  /** {@code ORDER BY forest_cover_id, layer_id, pct DESC, DECODE(age,NULL,-1,DECODE(height,NULL,-1,age)) DESC,
   * NVL(height,-1) DESC} (Oracle DESC sorts NULLs first). */
  static Comparator<SpeciesRow> speciesOrder() {
    BigDecimal minusOne = BigDecimal.ONE.negate();
    Function<SpeciesRow, BigDecimal> ageKey = s -> s.avgAge() == null || s.avgHeight() == null ? minusOne : s.avgAge();
    Function<SpeciesRow, BigDecimal> heightKey = s -> s.avgHeight() == null ? minusOne : s.avgHeight();
    return Comparator.comparingLong(SpeciesRow::forestCoverId)
        .thenComparingLong(SpeciesRow::forestCoverLayerId)
        .thenComparing(SpeciesRow::treeSpeciesPct, Comparator.nullsFirst(Comparator.<BigDecimal>reverseOrder()))
        .thenComparing(ageKey, Comparator.reverseOrder())
        .thenComparing(heightKey, Comparator.reverseOrder());
  }

  /** (S without I) style check of {@code VALIDATE_LAYER} rule 129. */
  private static boolean missingInventory(Set<String> present, String silviculture, String inventory) {
    return present.contains(silviculture) && !present.contains(inventory);
  }

  private static BigDecimal sum(List<LayerRow> layers, java.util.function.Predicate<LayerRow> which,
      Function<LayerRow, BigDecimal> value) {
    BigDecimal s = null;
    for (LayerRow l : layers) {
      BigDecimal v = value.apply(l);
      if (which.test(l) && v != null) s = s == null ? v : s.add(v);
    }
    return s;
  }

  /** A stable sort (ties keep accumulate order, standing in for Oracle's unspecified order). */
  static <T> List<T> sorted(List<T> rows, Comparator<T> order) {
    List<T> out = new ArrayList<>(rows);
    out.sort(order);
    return out;
  }
}
