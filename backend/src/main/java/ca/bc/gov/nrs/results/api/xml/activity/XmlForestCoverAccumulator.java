package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.integer;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.number;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.text;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDom.upper;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.DamageRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.NonMapRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SpeciesRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SubmittedGeometry;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcCoreDao;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SpatialMeta;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * {@code RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON}, {@code _NONMAP_AREA}, {@code _LAYER}, {@code _SPECIES} and
 * {@code _DAMAGE} (docs/legacy/esf-submissions.md §6) for the XML upload, into the shared forest cover rows
 * ({@code opening.forestcover.FcAccumulation}): the ESF entry point the online {@code FcAccumulator} left as a
 * phase 9 TODO. Per polygon (agent order, {@code OpeningCOP.accumulatePolygons}): the polygon, its non-mappable
 * components, then each layer with its species and damage agents.
 * <ul>
 *   <li>{@code silv_polygon_no} = the polygon's {@code licenseeID} (or the v3 {@code polygonStrata}), raw;</li>
 *   <li>spatial-only polygon (every attribute blank, geometry present): the existing {@code FOREST_COVER} id of
 *       (opening, polygon number) is reused; two rows are the procedure's fatal ORA-01422 text;</li>
 *   <li>SU label: the submitted standards ({@link XmlOpeningWork#ssuIdsByLabel}) first, then
 *       {@code STOCKING_STANDARD_UNIT} (first row); NULL is not an error here;</li>
 *   <li>layer code raw (not upper-cased, not defaulted); species order = document order per layer.</li>
 * </ul>
 */
@Component
public class XmlForestCoverAccumulator {

  static final String PROC_POLYGON = "RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON";
  static final String TOO_MANY_ROWS = "An -1422,ORA-01422: exact fetch returns more than requested number of rows"
      + " error has occurred in " + PROC_POLYGON + " procedure";

  private final FcCoreDao fcDao;
  private final XmlActivityDao dao;
  private final XmlGeometryReader geometryReader;

  public XmlForestCoverAccumulator(FcCoreDao fcDao, XmlActivityDao dao, XmlGeometryReader geometryReader) {
    this.fcDao = fcDao;
    this.dao = dao;
    this.geometryReader = geometryReader;
  }

  /** Every {@code ForestCoverPolygon}; stops at the first accumulate error (the agent's DAOException). */
  void polygons(XmlOpeningWork w, XmlActivityState s) {
    for (Element p : XmlActivityDom.items(w.opening(), "ForestCoverPolygon")) {
      if (!polygon(w, s, p)) return;
    }
  }

  /** One polygon and its children; false when the accumulate failed. */
  boolean polygon(XmlOpeningWork w, XmlActivityState s, Element p) {
    long openingId = XmlActivityAccumulator.openingId(w);
    String user = w.submission().submittedBy();
    String su = upper(p, "standardsUnitID");
    String polygonNo = text(p, "licenseeID");
    if (polygonNo == null) polygonNo = text(p, "polygonStrata");
    BigDecimal area = number(p, "area");
    Integer referenceYear = integer(p, "referenceYear");
    String reserve = upper(p, "reserveTypeCode");
    String objective = upper(p, "reserveObjectiveCode");
    BigDecimal siteIndex = number(p, "siteIndex");
    String siSource = upper(p, "siteIndexSource");
    String pattern = upper(p, "treeCoverPattern");
    Integer reentryYear = integer(p, "re-entryYear");
    String status = upper(p, "stockingStatus");
    String type = upper(p, "stockingType");
    XmlGeometryValue geometry = geometryReader.read(p, "Forest Cover Polygon", w).orElse(null);

    Long forestCoverId = null;
    if (su == null && area == null && referenceYear == null && reserve == null && objective == null
        && siteIndex == null && siSource == null && pattern == null && reentryYear == null && status == null
        && type == null && geometry != null) {
      List<Long> existing = fcDao.existingIds(openingId, polygonNo);
      if (existing.size() > 1) {
        w.add(XmlMessage.literal(XmlMessage.Kind.PROCESSING, TOO_MANY_ROWS));
        return false;
      }
      if (existing.size() == 1) forestCoverId = existing.get(0);
    }
    if (forestCoverId == null) forestCoverId = fcDao.nextForestCoverId();

    Long ssu = null;
    if (su != null) {
      ssu = w.ssuIdsByLabel.get(su);
      if (ssu == null) {
        List<Long> ids = fcDao.ssuIds(openingId, su);
        ssu = ids.isEmpty() ? null : ids.get(0);
      }
    }

    BigDecimal geometryArea = null;
    GeometrySource source = GeometrySource.NONE;
    if (geometry != null) {
      source = GeometrySource.SUBMITTED;
      geometryArea = dao.featureArea1(geometry);
      SpatialMeta m = XmlActivityDom.meta(p);
      s.polygonGeometries.put(forestCoverId, new SubmittedGeometry(geometry.wkt(), geometry.srid(),
          m.captureMethodCode(), m.dataSourceCode(), m.observationDate(), m.dataQualityComment()));
    }
    long fc = forestCoverId;
    s.polygons.add(new PolygonRow(s.polygons.size(), openingId, fc, ssu, su, polygonNo, area, referenceYear,
        reserve, objective, siteIndex, siSource, pattern, reentryYear, status, type, w.submission().submissionId(),
        user, null, source, null, geometryArea, false));

    for (Element n : XmlActivityDom.path(p, "nonMappableComponentList/NonMappableComponent")) {
      s.nonMaps.add(new NonMapRow(fc, text(n, "nmcId"), number(n, "nmcArea"), upper(n, "stockingStatus"),
          upper(n, "stockingType")));
    }
    for (Element l : XmlActivityDom.path(p, "layerList/Layer")) {
      long layerId = fcDao.nextLayerId();
      s.layers.add(new LayerRow(fc, layerId, text(l, "layerCode"), number(l, "crownClosure"),
          number(l, "totalStems"), number(l, "totalWellSpaced"), number(l, "wellSpaced"), number(l, "freeGrowing"),
          number(l, "basalArea"), user));
      int order = 0;
      for (Element sp : XmlActivityDom.path(l, "treeSpeciesList/TreeSpecies")) {
        order++;
        s.species.add(new SpeciesRow(fc, layerId, upper(sp, "speciesCode"), number(sp, "speciesPercent"),
            number(sp, "averageAge"), number(sp, "averageHeight"), order, user));
      }
      for (Element da : XmlActivityDom.path(l, "damageAgentList/DamageAgent")) {
        s.damages.add(new DamageRow(fcDao.nextForhealthId(), fc, layerId, openingId, upper(da, "damageAgentCode"),
            number(da, "incidencePercent"), number(da, "incidenceArea"), user));
      }
    }
    return true;
  }

  /** The polygon count of the opening (the agent ran the forest cover validation only when it was not 0). */
  static int submittedPolygons(XmlOpeningWork w) {
    return XmlActivityDom.items(w.opening(), "ForestCoverPolygon").size();
  }
}
