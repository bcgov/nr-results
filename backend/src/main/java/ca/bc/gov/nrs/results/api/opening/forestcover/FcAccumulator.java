package ca.bc.gov.nrs.results.api.opening.forestcover;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.DamageRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.NonMapRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SpeciesRow;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The accumulate step of {@code ForestCoverStore.writePolygons} without the temp tables
 * (docs/legacy/plsql-catalog.md §2.7 "Online forest cover save orchestration", "RESULTS_321_OPEN_FOREST_COV.
 * ACCUMULATE_POLYGON"; docs/legacy/esf-submissions.md §6 "ACCUMULATE_POLYGON" .. "ACCUMULATE_DAMAGE"):
 *
 * <ul>
 *   <li>ids: {@code FC_SEQ} per polygon (or the existing id of a spatial-only polygon), {@code FCLR_SEQ} per layer,
 *       {@code FR_SEQ} per damage agent, drawn in the legacy call order;</li>
 *   <li>codes upper-cased where the procedures did (polygon codes, SU label, NMA / species / damage codes); the
 *       polygon number, NMA id, layer code and the online tree species are kept as given;</li>
 *   <li>numbers rounded to the temp column's scale (Oracle rounds half up on insert); a value too large for the
 *       column is the procedure's {@code WHEN OTHERS} text ({@code ORA-01438});</li>
 *   <li>SU label resolved to the SSU id: the submitted standards first, then {@code STOCKING_STANDARD_UNIT};</li>
 *   <li>species order implicit ({@code MAX(species_order) + 1} within the layer);</li>
 *   <li>the geometry source: Exhibit A (prime block, {@code GET_CUT_BLOCK_GEOMETRY}) or the original polygon's
 *       stored geometry.</li>
 * </ul>
 *
 * <p>Errors stop at the first one, as {@code ForestCoverStore.handleError} returned false and skipped the rest.
 * Must run in the save's transaction: it locks the opening row first so two saves of one opening serialise.
 */
@Component
public class FcAccumulator {

  static final String PROC_POLYGON = "RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON";
  static final String PROC_NONMAP = "RESULTS_XML_SUBMISSION.ACCUMULATE_NONMAP_AREA";
  static final String PROC_LAYER = "RESULTS_XML_SUBMISSION.ACCUMULATE_LAYER";
  static final String PROC_SPECIES = "RESULTS_XML_SUBMISSION.ACCUMULATE_SPECIES";
  static final String PROC_DAMAGE = "RESULTS_XML_SUBMISSION.ACCUMULATE_DAMAGE";

  static final String EXHIBIT_A_NO_GEOMETRY = "results.web.usr.database.record.ExhibitA.NoGeometry";
  static final String EXHIBIT_A_TOO_MANY = "results.web.usr.database.record.ExhibitA.TooManyRecords";

  private final FcCoreDao dao;

  public FcAccumulator(FcCoreDao dao) {
    this.dao = dao;
  }

  /** Accumulates every polygon of the draft (online save). */
  public FcAccumulation accumulate(ForestCoverDraft draft, FcContext ctx) {
    long openingId = draft.openingId();
    dao.lockOpening(openingId);
    Set<Long> current = new HashSet<>(dao.currentForestCoverIds(openingId));
    String user = ctx.submittedBy();

    List<PolygonRow> polygons = new ArrayList<>();
    List<NonMapRow> nonMaps = new ArrayList<>();
    List<LayerRow> layers = new ArrayList<>();
    List<SpeciesRow> species = new ArrayList<>();
    List<DamageRow> damages = new ArrayList<>();

    int index = 0;
    for (ForestCoverDraft.Polygon p : draft.polygons()) {
      PolygonRow row = polygon(index++, openingId, p, ctx, current);
      polygons.add(row);
      long fc = row.forestCoverId();
      for (ForestCoverDraft.NonMappedArea n : p.nonMappedAreas()) {
        nonMaps.add(new NonMapRow(fc, blank(n.nonMappedAreaId()), fit(n.area(), 7, 1, PROC_NONMAP),
            upper(n.stockingStatusCode()), upper(n.stockingTypeCode())));
      }
      for (ForestCoverDraft.Layer l : p.layers()) {
        // ACCUMULATE_LAYER: FCLR_SEQ first; the layer code is stored raw ("can be null, don't default to I").
        long layerId = dao.nextLayerId();
        layers.add(new LayerRow(fc, layerId, blank(l.layerCode()),
            fit(l.crownClosurePct(), 5, 0, PROC_LAYER), fit(l.totalStemsPerHa(), 10, 0, PROC_LAYER),
            fit(l.totalWellSpacedStemsPerHa(), 10, 0, PROC_LAYER), fit(l.wellSpacedStemsPerHa(), 10, 0, PROC_LAYER),
            fit(l.freeGrowingStemsPerHa(), 10, 0, PROC_LAYER), fit(l.basalArea(), 5, 0, PROC_LAYER), user));
        int order = 0;
        for (ForestCoverDraft.Species s : l.species()) {
          // ACCUMULATE_SPECIES: species_order = MAX(species_order) + 1 within (fc, layer), NUMBER(2).
          order++;
          if (order > 99) throw accumulateError(PROC_SPECIES);
          species.add(new SpeciesRow(fc, layerId, upper(s.treeSpeciesCode()),
              fit(s.treeSpeciesPct(), 3, 0, PROC_SPECIES), fit(s.avgAge(), 5, 0, PROC_SPECIES),
              fit(s.avgHeight(), 10, 1, PROC_SPECIES), order, user));
        }
        for (ForestCoverDraft.DamageAgent d : l.damageAgents()) {
          damages.add(new DamageRow(dao.nextForhealthId(), fc, layerId, openingId, upper(d.silvDamageAgentCode()),
              fit(d.incidencePct(), 5, 0, PROC_DAMAGE), fit(d.incidenceArea(), 7, 1, PROC_DAMAGE), user));
        }
      }
    }
    return new FcAccumulation(ctx, polygons, nonMaps, layers, species, damages);
  }

  /** {@code RESULTS_321_OPEN_FOREST_COV.ACCUMULATE_POLYGON} then {@code RESULTS_XML_SUBMISSION.accumulate_polygon}. */
  PolygonRow polygon(int index, long openingId, ForestCoverDraft.Polygon p, FcContext ctx, Set<Long> current) {
    // 321 wrapper step 1: the geometry source. The Exhibit A errors stopped the save before validation.
    GeometrySource source = GeometrySource.NONE;
    Long geometryFc = null;
    BigDecimal geometryArea = null;
    if (p.includeExhibitA()) {
      List<FcCoreDao.GeometryInfo> g = dao.exhibitAGeometries(openingId);
      if (g.isEmpty()) throw new BusinessRuleException(RuleViolation.error(EXHIBIT_A_NO_GEOMETRY));
      if (g.size() > 1) throw new BusinessRuleException(RuleViolation.error(EXHIBIT_A_TOO_MANY));
      source = GeometrySource.EXHIBIT_A;
      geometryArea = g.get(0).area();
    } else if (p.originalForestCoverId() != null) {
      // Fix (R7): legacy copied whatever row had that id (any opening) and silently saved the polygon without its
      // spatial when another save had replaced the ids meanwhile. An id that is no longer one of this opening's
      // polygons means the screen is stale.
      if (!current.contains(p.originalForestCoverId())) {
        throw new BusinessRuleException(RevisionCheck.modified2());
      }
      Optional<FcCoreDao.GeometryInfo> g = dao.originalGeometry(p.originalForestCoverId());
      if (g.isPresent()) {
        source = GeometrySource.ORIGINAL;
        geometryFc = p.originalForestCoverId();
        geometryArea = g.get().area();
      }
    }

    String su = upper(p.standardsUnitId());
    String polygonNo = blank(p.polygonNo());
    BigDecimal area = fit(p.polygonArea(), 7, 1, PROC_POLYGON);
    Integer referenceYear = year(p.referenceYear());
    Integer reentryYear = year(p.reEntryYear());
    BigDecimal siteIndex = fit(p.siteIndex(), 5, 0, PROC_POLYGON);
    String reserve = upper(p.reserveTypeCode());
    String objective = upper(p.reserveObjectiveCode());
    String siSource = upper(p.siteIndexSourceCode());
    String pattern = upper(p.treeCoverPatternCode());
    String status = upper(p.stockingStatusCode());
    String type = upper(p.stockingTypeCode());

    // Spatial-only polygon: every non-key attribute blank and spatial present -> reuse the existing id.
    Long forestCoverId = null;
    if (su == null && area == null && referenceYear == null && reserve == null && objective == null
        && siteIndex == null && siSource == null && pattern == null && reentryYear == null && status == null
        && type == null && source != GeometrySource.NONE) {
      List<Long> existing = dao.existingIds(openingId, polygonNo);
      if (existing.size() > 1) {
        throw new BusinessRuleException(FcErrorText.online("An -1422,ORA-01422: exact fetch returns more than "
            + "requested number of rows error has occurred in " + PROC_POLYGON + " procedure"));
      }
      if (existing.size() == 1) forestCoverId = existing.get(0);
    }
    if (forestCoverId == null) forestCoverId = dao.nextForestCoverId();

    // SU link: the submitted standards first, then the opening's SSUs (first row); NULL is not an error here.
    Long ssu = null;
    if (su != null) {
      ssu = ctx.submittedStandards().get(su);
      if (ssu == null) {
        List<Long> ids = dao.ssuIds(openingId, su);
        ssu = ids.isEmpty() ? null : ids.get(0);
      }
    }
    return new PolygonRow(index, openingId, forestCoverId, ssu, su, polygonNo, area, referenceYear, reserve,
        objective, siteIndex, siSource, pattern, reentryYear, status, type, ctx.resultsSubmissionId(),
        ctx.submittedBy(), blank(p.treeSpeciesCode()), source, geometryFc, geometryArea, p.includeExhibitA());
  }

  /** {@code NUMBER(4)} years. */
  private static Integer year(Integer y) {
    if (y != null && Math.abs(y) > 9999) throw accumulateError(PROC_POLYGON);
    return y;
  }

  /**
   * The value as {@code NUMBER(precision, scale)} stores it: rounded half up to the scale; too many integer digits is
   * the procedure's {@code WHEN OTHERS} message for ORA-01438.
   */
  static BigDecimal fit(BigDecimal v, int precision, int scale, String proc) {
    if (v == null) return null;
    BigDecimal r = v.setScale(scale, RoundingMode.HALF_UP);
    if (r.abs().compareTo(BigDecimal.TEN.pow(precision - scale)) >= 0) throw accumulateError(proc);
    return r;
  }

  static BusinessRuleException accumulateError(String proc) {
    return new BusinessRuleException(FcErrorText.online("An -1438,ORA-01438: value larger than specified precision "
        + "allowed for this column error has occurred in " + proc + " procedure"));
  }

  /** Oracle: an empty string is NULL. */
  static String blank(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  static String upper(String s) {
    String b = blank(s);
    return b == null ? null : b.toUpperCase(Locale.ROOT);
  }
}
