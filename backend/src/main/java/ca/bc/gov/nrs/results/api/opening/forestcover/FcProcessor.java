package ca.bc.gov.nrs.results.api.opening.forestcover;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.DamageRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.NonMapRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SpeciesRow;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusService;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_PROCESS_XML.PROCESS_FOREST_COVER} with {@code ARCHIVE_FOREST_COVER}, {@code DELETE_FOREST_COVER}
 * and {@code RESULTS_FOREST_COVER_ARC_GEOM.ARCHIVE_CURRENT_FOREST_COVER} (nr-mof-db {@code PACKAGE_BODIES/
 * V9.00875__RESULTS_PROCESS_XML.sql} 2864-3776, {@code V9.00860}; docs/legacy/plsql-catalog.md §2.7 and
 * "RESULTS_PROCESS_XML.PROCESS_FOREST_COVER (public; also called online by ForestCoverStore)").
 *
 * <p>Steps, in legacy order unless noted:
 * <ol>
 *   <li>Spatial-only submission: only the geometry step runs.</li>
 *   <li>Archive (when the opening exists and {@code TRUNC(submission date) <> TRUNC(MAX(FOREST_COVER.update_timestamp))};
 *       a NULL on either side means no archive): every current row copied as-is to the {@code *_ARCHIVE} /
 *       {@code *_ARC} tables with {@code archive_date = TRUNC(SYSDATE)}, then the geometry.</li>
 *   <li>Insert (polygons by id, then non-mapped areas, layers, species renumbered, damage agents), with the forced
 *       {@code UPD} audit event per polygon ({@code ES} for an ESF submission).</li>
 *   <li>Geometry: the original polygon's stored geometry is copied to the new id server-side
 *       ({@code INSERT ... SELECT}), or the Exhibit A polygon is created ({@link ExhibitASpatial}).
 *       <b>Moved before the delete</b>: legacy staged the geometry in {@code RESULTS_XML_GEOMETRY_TEMP} before
 *       deleting; without the temp table the source row must still exist when it is copied.</li>
 *   <li>Delete of the previous rows ({@code DELETE_FOREST_COVER}): every polygon of the opening that is not one of the
 *       new ids, children first, then the opening-level {@code FORHEALTH_RSLT}. (Legacy deleted before inserting;
 *       the result is the same because the new ids are fresh sequence values.)</li>
 *   <li>Polygon tree species default: leading species of layer I, else 4 / 3 / 2 / 1; then
 *       {@code OPENING.prev_tree_spp1_code}.</li>
 *   <li>{@code RESULTS_LAND_STATUS.CREATE_LAND_STATUS} once per (opening, submitter).</li>
 * </ol>
 *
 * <p>XML submissions ({@link GeometrySource#SUBMITTED}) write the submitted polygon with {@link #submittedGeometry}.
 *
 * <p>No row audit: none of the forest cover tables has an audit trigger (only the explicit events). SQL unverified
 * against Oracle.
 */
@Component
public class FcProcessor {

  /** {@code RESULTS_SPATIAL_UTIL.c_feature_class_skey_for_cover}. */
  static final long SKEY_FOREST_COVER = 2067;

  static final String LATEST_UPDATE = "SELECT TRUNC(MAX(update_timestamp)) FROM the.forest_cover"
      + " WHERE opening_id = :opening";
  static final String OPENING_EXISTS = "SELECT COUNT(opening_id) FROM the.opening WHERE opening_id = :opening";
  static final String ARCHIVE_DATE = "SELECT TRUNC(SYSDATE) FROM dual";

  // ── ARCHIVE_FOREST_COVER ──
  static final String ARCHIVE_FC = "INSERT INTO the.forest_cover_archive (forest_cover_id, archive_date,"
      + " silv_polygon_no, silv_polygon_area, tree_cover_pattern_code, silv_reserve_code, reentry_year,"
      + " silv_reserve_objective_code, reference_year, site_index, results_submission_id, stocking_class_code,"
      + " stocking_status_code, stocking_type_code, site_class_code, site_index_source_code,"
      + " stocking_standard_unit_id, opening_id, tree_species_code, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count, silv_polygon_net_area)"
      + " SELECT fc.forest_cover_id, :archiveDate, fc.silv_polygon_no, fc.silv_polygon_area,"
      + " fc.tree_cover_pattern_code, fc.silv_reserve_code, fc.reentry_year, fc.silv_reserve_objective_code,"
      + " fc.reference_year, fc.site_index, fc.results_submission_id, fc.stocking_class_code,"
      + " fc.stocking_status_code, fc.stocking_type_code, fc.site_class_code, fc.site_index_source_code,"
      + " fc.stocking_standard_unit_id, fc.opening_id, fc.tree_species_code, fc.entry_userid, fc.entry_timestamp,"
      + " fc.update_userid, fc.update_timestamp, fc.revision_count, fc.silv_polygon_net_area"
      + " FROM the.forest_cover fc WHERE fc.opening_id = :opening";
  static final String ARCHIVE_NONMAP = "INSERT INTO the.forest_cover_non_mapped_arc (forest_cover_id,"
      + " non_mapped_area_id, archive_date, non_mapped_area, stocking_status_code, stocking_type_code, revision_count)"
      + " SELECT nma.forest_cover_id, nma.non_mapped_area_id, :archiveDate, nma.non_mapped_area,"
      + " nma.stocking_status_code, nma.stocking_type_code, nma.revision_count"
      + " FROM the.forest_cover fc, the.forest_cover_non_mapped_area nma"
      + " WHERE fc.opening_id = :opening AND nma.forest_cover_id = fc.forest_cover_id";
  static final String ARCHIVE_LAYER = "INSERT INTO the.forest_cover_layer_archive (archive_date, total_stems_per_ha,"
      + " total_well_spaced_stems_per_ha, free_growing_stems_per_ha, well_spaced_stems_per_ha, crown_closure_pct,"
      + " basal_area, forest_cover_id, forest_cover_layer_id, forest_cover_layer_code, stocking_status_code,"
      + " stocking_type_code, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " SELECT :archiveDate, fcl.total_stems_per_ha, fcl.total_well_spaced_stems_per_ha,"
      + " fcl.free_growing_stems_per_ha, fcl.well_spaced_stems_per_ha, fcl.crown_closure_pct, fcl.basal_area,"
      + " fcl.forest_cover_id, fcl.forest_cover_layer_id, fcl.forest_cover_layer_code, fcl.stocking_status_code,"
      + " fcl.stocking_type_code, fcl.entry_userid, fcl.entry_timestamp, fcl.update_userid, fcl.update_timestamp,"
      + " fcl.revision_count FROM the.forest_cover fc, the.forest_cover_layer fcl"
      + " WHERE fc.opening_id = :opening AND fc.forest_cover_id = fcl.forest_cover_id";
  /** Legacy joins the species on the layer id only. */
  static final String ARCHIVE_SPECIES = "INSERT INTO the.forest_cover_layer_species_arc (archive_date, species_order,"
      + " tree_species_pct, avg_age, avg_height, tree_species_code, forest_cover_id, forest_cover_layer_id,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " SELECT :archiveDate, fcls.species_order, fcls.tree_species_pct, fcls.avg_age, fcls.avg_height,"
      + " fcls.tree_species_code, fcls.forest_cover_id, fcls.forest_cover_layer_id, fcls.entry_userid,"
      + " fcls.entry_timestamp, fcls.update_userid, fcls.update_timestamp, fcls.revision_count"
      + " FROM the.forest_cover fc, the.forest_cover_layer fcl, the.forest_cover_layer_species fcls"
      + " WHERE fc.opening_id = :opening AND fc.forest_cover_id = fcl.forest_cover_id"
      + " AND fcl.forest_cover_layer_id = fcls.forest_cover_layer_id";
  static final String ARCHIVE_FORHEALTH = "INSERT INTO the.forhealth_rslt_archive (forhealth_rslt_id, archive_date,"
      + " opening_id, incidence_area, incidence_pct, observation_date, silv_damage_agent_code, forest_cover_id,"
      + " forest_cover_archive_date, forest_cover_layer_id, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count)"
      + " SELECT fr.forhealth_rslt_id, :archiveDate, fr.opening_id, fr.incidence_area, fr.incidence_pct,"
      + " fr.observation_date, fr.silv_damage_agent_code, fr.forest_cover_id, :archiveDate,"
      + " fr.forest_cover_layer_id, fr.entry_userid, fr.entry_timestamp, fr.update_userid, fr.update_timestamp,"
      + " fr.revision_count FROM the.forhealth_rslt fr WHERE fr.opening_id = :opening";
  /** {@code RESULTS_FOREST_COVER_ARC_GEOM.ARCHIVE_CURRENT_FOREST_COVER}: the geometry copied server-side. */
  static final String ARCHIVE_GEOMETRY = "INSERT INTO the.forest_cover_archive_geometry (forest_cover_id,"
      + " archive_date, geometry, feature_area, feature_perimeter, capture_method_code, data_source_code,"
      + " feature_class_skey, observation_date, data_quality_comment, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count)"
      + " SELECT geom.forest_cover_id, :archiveDate, geom.geometry, geom.feature_area, geom.feature_perimeter,"
      + " geom.capture_method_code, geom.data_source_code, geom.feature_class_skey, geom.observation_date,"
      + " geom.data_quality_comment, geom.entry_userid, geom.entry_timestamp, geom.update_userid,"
      + " geom.update_timestamp, geom.revision_count"
      + " FROM the.forest_cover fc, the.forest_cover_geometry geom"
      + " WHERE fc.opening_id = :opening AND geom.forest_cover_id = fc.forest_cover_id";

  // ── insert (#3) ──
  static final String INSERT_FC = "INSERT INTO the.forest_cover (forest_cover_id, opening_id,"
      + " stocking_standard_unit_id, silv_polygon_no, silv_polygon_area, silv_polygon_net_area, stocking_status_code,"
      + " stocking_type_code, site_index_source_code, tree_cover_pattern_code, silv_reserve_code, reentry_year,"
      + " silv_reserve_objective_code, reference_year, tree_species_code, site_index, results_submission_id,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:fc, :opening, :ssu, :poly, :area, :netArea, :status, :type, :siSource, :pattern, :reserve,"
      + " :reentry, :objective, :refYear, :species, :siteIndex, :submission, :user,"
      + " NVL((SELECT MAX(s.opening_land_status_date) FROM the.opening_land_status s WHERE s.opening_id = :opening),"
      + " TRUNC(SYSDATE)), :user, SYSDATE, 1)";
  static final String INSERT_NONMAP = "INSERT INTO the.forest_cover_non_mapped_area (forest_cover_id,"
      + " non_mapped_area_id, non_mapped_area, stocking_status_code, stocking_type_code, revision_count)"
      + " VALUES (:fc, :id, :area, :status, :type, 1)";
  static final String INSERT_LAYER = "INSERT INTO the.forest_cover_layer (forest_cover_id, forest_cover_layer_id,"
      + " forest_cover_layer_code, total_stems_per_ha, total_well_spaced_stems_per_ha, free_growing_stems_per_ha,"
      + " well_spaced_stems_per_ha, crown_closure_pct, basal_area, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count)"
      + " VALUES (:fc, :layer, :code, :ts, :tws, :fg, :ws, :cc, :ba, :user, SYSDATE, :user, SYSDATE, 1)";
  static final String INSERT_SPECIES = "INSERT INTO the.forest_cover_layer_species (forest_cover_id,"
      + " forest_cover_layer_id, species_order, tree_species_pct, avg_age, avg_height, tree_species_code,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:fc, :layer, :order, :pct, :age, :height, :code, :user, SYSDATE, :user, SYSDATE, 1)";
  static final String INSERT_FORHEALTH = "INSERT INTO the.forhealth_rslt (forhealth_rslt_id, opening_id,"
      + " incidence_area, incidence_pct, observation_date, silv_damage_agent_code, forest_cover_id,"
      + " forest_cover_layer_id, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:id, :opening, :area, :pct, SYSDATE, :code, :fc, :layer, :user, SYSDATE, :user, SYSDATE, 1)";

  // ── geometry (step 6) ──
  static final String GEOMETRY_EXISTS = "SELECT revision_count FROM the.forest_cover_geometry"
      + " WHERE forest_cover_id = :target FOR UPDATE";
  static final String AREA = "ROUND(SDO_GEOM.SDO_AREA(g.geometry, " + FcCoreDao.TOLERANCE + ") / 10000, 4)";
  static final String PERIMETER = "ROUND(SDO_GEOM.SDO_LENGTH(g.geometry, " + FcCoreDao.TOLERANCE + "), 4)";
  /** {@code results_forest_cover_geometry.add} with the staged values: the geometry never leaves the database. */
  static final String COPY_GEOMETRY = "INSERT INTO the.forest_cover_geometry (forest_cover_id, geometry,"
      + " feature_area, feature_perimeter, capture_method_code, data_source_code, feature_class_skey,"
      + " observation_date, data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count)"
      + " SELECT :target, g.geometry, " + AREA + ", " + PERIMETER + ", g.capture_method_code, g.data_source_code,"
      + " :skey, g.observation_date, g.data_quality_comment, :user, SYSDATE, :user, SYSDATE, 1"
      + " FROM the.forest_cover_geometry g WHERE g.forest_cover_id = :source";
  /** {@code results_forest_cover_geometry.change} (spatial-only polygon onto its existing row). */
  static final String CHANGE_GEOMETRY = "UPDATE the.forest_cover_geometry t SET (geometry, feature_area,"
      + " feature_perimeter, capture_method_code, data_source_code, observation_date, data_quality_comment) ="
      + " (SELECT g.geometry, " + AREA + ", " + PERIMETER + ", g.capture_method_code, g.data_source_code,"
      + " g.observation_date, g.data_quality_comment FROM the.forest_cover_geometry g"
      + " WHERE g.forest_cover_id = :source), feature_class_skey = :skey, update_userid = :user,"
      + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE t.forest_cover_id = :target AND t.revision_count = :rc";

  /** {@code results_forest_cover_geometry.add} with a submitted (GML) polygon: built in the database from WKT. */
  static final String SUBMITTED_GEOMETRY = "(SELECT SDO_GEOMETRY(TO_CLOB(:wkt), :srid) geometry FROM dual) g";
  static final String INSERT_SUBMITTED_GEOMETRY = "INSERT INTO the.forest_cover_geometry (forest_cover_id, geometry,"
      + " feature_area, feature_perimeter, capture_method_code, data_source_code, feature_class_skey,"
      + " observation_date, data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count)"
      + " SELECT :target, g.geometry, " + AREA + ", " + PERIMETER + ", :capture, :source, :skey, :observed,"
      + " :comment, :user, SYSDATE, :user, SYSDATE, 1 FROM " + SUBMITTED_GEOMETRY;
  /** {@code results_forest_cover_geometry.change} with a submitted polygon (every setter was called: NULLs too). */
  static final String CHANGE_SUBMITTED_GEOMETRY = "UPDATE the.forest_cover_geometry t SET (geometry, feature_area,"
      + " feature_perimeter) = (SELECT g.geometry, " + AREA + ", " + PERIMETER + " FROM " + SUBMITTED_GEOMETRY + "),"
      + " capture_method_code = :capture, data_source_code = :source, feature_class_skey = :skey,"
      + " observation_date = :observed, data_quality_comment = :comment, update_userid = :user,"
      + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE t.forest_cover_id = :target AND t.revision_count = :rc";

  // ── DELETE_FOREST_COVER ──
  static final String OLD_IDS = "SELECT forest_cover_id FROM the.forest_cover WHERE opening_id = :opening"
      + " ORDER BY forest_cover_id";
  static final String DELETE_FORHEALTH_FC = "DELETE FROM the.forhealth_rslt WHERE forest_cover_id = :fc";
  static final String DELETE_SPECIES = "DELETE FROM the.forest_cover_layer_species WHERE forest_cover_id = :fc";
  static final String DELETE_LAYER = "DELETE FROM the.forest_cover_layer WHERE forest_cover_id = :fc";
  static final String DELETE_NONMAP = "DELETE FROM the.forest_cover_non_mapped_area WHERE forest_cover_id = :fc";
  static final String DELETE_GEOMETRY = "DELETE FROM the.forest_cover_geometry WHERE forest_cover_id = :fc";
  static final String DELETE_FC = "DELETE FROM the.forest_cover WHERE forest_cover_id = :fc";
  /** The opening-level rows; the ones just inserted for the new polygons stay. */
  static final String DELETE_FORHEALTH_OPENING = "DELETE FROM the.forhealth_rslt WHERE opening_id = :opening"
      + " AND (forest_cover_id IS NULL OR forest_cover_id NOT IN (:newIds))";

  // ── tree species (#4) ──
  static final String SET_TREE_SPECIES = "UPDATE the.forest_cover SET tree_species_code = :code,"
      + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE forest_cover_id = :fc AND tree_species_code IS NULL";
  static final String DEFAULT_TREE_SPECIES = "UPDATE the.forest_cover fc SET tree_species_code ="
      + " (SELECT op.prev_tree_spp1_code FROM the.opening op WHERE op.opening_id = :opening)"
      + " WHERE fc.forest_cover_id = :fc AND fc.tree_species_code IS NULL";

  static final Set<String> LEADING_LAYERS = Set.of("I", "1", "2", "3", "4");

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final LandStatusService landStatus;
  private final ExhibitASpatial exhibitA;
  private final FcValidator validator;

  public FcProcessor(NamedParameterJdbcTemplate jdbc, AuditService audit, LandStatusService landStatus,
      ExhibitASpatial exhibitA, FcValidator validator) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.landStatus = landStatus;
    this.exhibitA = exhibitA;
    this.validator = validator;
  }

  /** {@code PROCESS_FOREST_COVER} for a validated accumulation. */
  public void process(FcAccumulation acc) {
    FcContext ctx = acc.context();
    List<PolygonRow> polygons = FcValidator.sorted(acc.polygons(), Comparator.comparingLong(PolygonRow::forestCoverId));
    if (validator.isSpatialOnly(acc)) {
      geometry(polygons, acc);
      return;
    }
    if (polygons.isEmpty()) {
      // No polygon: v_opening_id stays NULL, so nothing is archived, deleted or inserted.
      return;
    }
    long openingId = polygons.get(polygons.size() - 1).openingId();
    MapSqlParameterSource opening = new MapSqlParameterSource("opening", openingId);

    boolean openingExists = count(OPENING_EXISTS, opening) == 1;
    if (openingExists) {
      LocalDate latest = date(jdbc.queryForList(LATEST_UPDATE, opening, Date.class));
      LocalDate submitted = ctx.submissionDate() != null ? ctx.submissionDate() : today();
      // #1 Archive, unless the forest cover was already updated on the submission day (NULL: no archive).
      if (latest != null && !latest.equals(submitted)) archive(openingId);
    }

    // #3 Insert.
    for (PolygonRow p : polygons) insertPolygon(p, acc);
    for (NonMapRow n : FcValidator.sorted(acc.nonMaps(), Comparator.comparingLong(NonMapRow::forestCoverId))) {
      jdbc.update(INSERT_NONMAP, new MapSqlParameterSource("fc", n.forestCoverId()).addValue("id", n.nonMappedAreaId())
          .addValue("area", n.nonMappedArea()).addValue("status", n.stockingStatusCode())
          .addValue("type", n.stockingTypeCode()));
    }
    for (LayerRow l : FcValidator.sorted(acc.layers(), Comparator.comparingLong(LayerRow::forestCoverId)
        .thenComparingLong(LayerRow::forestCoverLayerId))) {
      jdbc.update(INSERT_LAYER, new MapSqlParameterSource("fc", l.forestCoverId())
          .addValue("layer", l.forestCoverLayerId()).addValue("code", l.forestCoverLayerCode())
          .addValue("ts", l.totalStemsPerHa()).addValue("tws", l.totalWellSpacedStemsPerHa())
          .addValue("fg", l.freeGrowingStemsPerHa()).addValue("ws", l.wellSpacedStemsPerHa())
          .addValue("cc", l.crownClosurePct()).addValue("ba", l.basalArea()).addValue("user", l.submittedBy()));
    }
    Map<Long, String> leadingByLayer = insertSpecies(acc);
    for (DamageRow d : FcValidator.sorted(acc.damages(), Comparator.comparingLong(DamageRow::forestCoverId)
        .thenComparingLong(DamageRow::forestCoverLayerId))) {
      jdbc.update(INSERT_FORHEALTH, new MapSqlParameterSource("id", d.forhealthRsltId())
          .addValue("opening", d.openingId()).addValue("area", d.incidenceArea()).addValue("pct", d.incidencePct())
          .addValue("code", d.silvDamageAgentCode()).addValue("fc", d.forestCoverId())
          .addValue("layer", d.forestCoverLayerId()).addValue("user", d.submittedBy()));
    }

    // Step 6 (moved before the delete, see the class comment): the geometry of the new polygons.
    geometry(polygons, acc);

    // #2 Delete the previous forest cover.
    if (openingExists) deletePrevious(openingId, polygons);

    // #4 Tree species code by priority: user, leading species of the highest-ranked layer, opening default.
    treeSpecies(polygons, acc, leadingByLayer);

    // #7 Land status once per (opening, submitter); its error rolls the save back as legacy's processing error did.
    Set<String> done = new LinkedHashSet<>();
    for (PolygonRow p : FcValidator.sorted(acc.polygons(), Comparator.comparingInt(PolygonRow::draftIndex))) {
      if (done.add(p.openingId() + "|" + p.submittedBy())) {
        landStatus.createLandStatus(p.openingId(), p.submittedBy()).throwIfError();
      }
    }
  }

  /** {@code ARCHIVE_FOREST_COVER}: one archive date for every table (the FCAG → FCA foreign key needs it). */
  void archive(long openingId) {
    MapSqlParameterSource p = new MapSqlParameterSource("opening", openingId).addValue("archiveDate",
        Date.valueOf(today()));
    jdbc.update(ARCHIVE_FC, p);
    jdbc.update(ARCHIVE_NONMAP, p);
    jdbc.update(ARCHIVE_LAYER, p);
    jdbc.update(ARCHIVE_SPECIES, p);
    jdbc.update(ARCHIVE_FORHEALTH, p);
    jdbc.update(ARCHIVE_GEOMETRY, p);
  }

  /** One {@code FOREST_COVER} row, after its audit event. */
  void insertPolygon(PolygonRow p, FcAccumulation acc) {
    FcContext ctx = acc.context();
    String description = "Forest Cover Polygon No. " + FcValidator.text(p.silvPolygonNo()) + " (Id="
        + p.forestCoverId() + ")";
    AuditEventRequest event = AuditEventRequest.forOpening(p.openingId(), ctx.onlineSave() ? "UPD" : "ES",
        description, p.submittedBy());
    // Online: UPD reuses one event per day by default, so legacy forced one per polygon.
    event = ctx.onlineSave() ? event.forced() : event.withXmlSubmission(p.resultsSubmissionId(), "Y");
    audit.startEvent(event);

    // SU derivation from the geometry (RESULTS_SPATIAL_UTIL.calculate_su) returns NULL: the SSU stays as submitted.
    BigDecimal area = p.area();
    BigDecimal nonMapped = acc.nonMaps().stream().filter(n -> n.forestCoverId() == p.forestCoverId())
        .map(NonMapRow::nonMappedArea).filter(a -> a != null).reduce(BigDecimal::add).orElse(null);
    BigDecimal net = (area == null ? BigDecimal.ZERO : area).subtract(nonMapped == null ? BigDecimal.ZERO : nonMapped);
    jdbc.update(INSERT_FC, new MapSqlParameterSource("fc", p.forestCoverId())
        .addValue("opening", p.openingId())
        .addValue("ssu", p.stockingStandardUnitId())
        .addValue("poly", p.silvPolygonNo())
        .addValue("area", area)
        .addValue("netArea", net)
        .addValue("status", p.stockingStatusCode())
        .addValue("type", p.stockingTypeCode())
        .addValue("siSource", p.siteIndexSourceCode())
        .addValue("pattern", p.treeCoverPatternCode())
        .addValue("reserve", p.silvReserveCode())
        .addValue("reentry", p.reentryYear())
        .addValue("objective", p.silvReserveObjectiveCode())
        .addValue("refYear", p.referenceYear())
        .addValue("species", p.treeSpeciesCode())
        .addValue("siteIndex", p.siteIndex())
        .addValue("submission", p.resultsSubmissionId())
        .addValue("user", p.submittedBy()));
  }

  /**
   * {@code for_cov_spec_cur}: ordered by layer id, percent DESC and the age / height keys, {@code species_order}
   * renumbered from 1 per layer (the accumulated order is ignored).
   *
   * @return the species code given {@code species_order = 1}, by layer id
   */
  Map<Long, String> insertSpecies(FcAccumulation acc) {
    Map<Long, String> leading = new LinkedHashMap<>();
    Comparator<SpeciesRow> order = Comparator.comparingLong(SpeciesRow::forestCoverLayerId)
        .thenComparing(FcValidator.speciesOrder());
    long layer = 0;
    int n = 0;
    for (SpeciesRow s : FcValidator.sorted(acc.species(), order)) {
      if (layer != s.forestCoverLayerId()) {
        layer = s.forestCoverLayerId();
        n = 0;
      }
      n++;
      if (n == 1) leading.put(layer, s.treeSpeciesCode());
      jdbc.update(INSERT_SPECIES, new MapSqlParameterSource("fc", s.forestCoverId()).addValue("layer", layer)
          .addValue("order", n).addValue("pct", s.treeSpeciesPct()).addValue("age", s.avgAge())
          .addValue("height", s.avgHeight()).addValue("code", s.treeSpeciesCode()).addValue("user", s.submittedBy()));
    }
    return leading;
  }

  /**
   * Step 6: {@code FOREST_COVER_GEOMETRY} for each polygon with spatial. Exhibit A: {@link ExhibitASpatial}
   * ({@code CREATE_FOREST_COVER_GEOMETRY}; same columns as the staged cut-block geometry legacy wrote here). Original:
   * the stored polygon copied to the new id with area / perimeter recomputed and feature class 2067.
   */
  void geometry(List<PolygonRow> polygons, FcAccumulation acc) {
    for (PolygonRow p : polygons) {
      if (p.geometrySource() == GeometrySource.SUBMITTED) {
        submittedGeometry(p, acc.submittedGeometries().get(p.forestCoverId()));
      } else if (p.geometrySource() == GeometrySource.EXHIBIT_A) {
        exhibitA.createForestCoverGeometry(p.openingId(), p.forestCoverId(), p.submittedBy());
      } else if (p.geometrySource() == GeometrySource.ORIGINAL) {
        MapSqlParameterSource g = new MapSqlParameterSource("target", p.forestCoverId())
            .addValue("source", p.geometryForestCoverId()).addValue("skey", SKEY_FOREST_COVER)
            .addValue("user", p.submittedBy());
        List<Long> rc = jdbc.queryForList(GEOMETRY_EXISTS, g, Long.class);
        if (rc.isEmpty() || rc.get(0) == null) {
          jdbc.update(COPY_GEOMETRY, g);
        } else {
          // change: legacy ignored the package's row-count error.
          jdbc.update(CHANGE_GEOMETRY, g.addValue("rc", rc.get(0)));
        }
      }
    }
  }

  /**
   * XML submission ({@code c_geom} loop, PX 3882-3908): {@code init(fc)}, every setter, then {@code add} when the
   * polygon has no geometry row (new id) or {@code change} at the revision just read (a spatial-only polygon onto its
   * existing row). Area / perimeter recomputed from the geometry, feature class 2067, the feature's spatial metadata.
   */
  void submittedGeometry(PolygonRow p, FcAccumulation.SubmittedGeometry g) {
    if (g == null) return;
    MapSqlParameterSource s = new MapSqlParameterSource("target", p.forestCoverId()).addValue("wkt", g.wkt())
        .addValue("srid", g.srid()).addValue("capture", g.captureMethodCode()).addValue("source", g.dataSourceCode())
        .addValue("skey", SKEY_FOREST_COVER)
        .addValue("observed", g.observationDate() == null ? null : Date.valueOf(g.observationDate()))
        .addValue("comment", g.dataQualityComment()).addValue("user", p.submittedBy());
    List<Long> rc = jdbc.queryForList(GEOMETRY_EXISTS, s, Long.class);
    if (rc.isEmpty() || rc.get(0) == null) {
      jdbc.update(INSERT_SUBMITTED_GEOMETRY, s);
    } else {
      // change: legacy ignored the package's row-count error.
      jdbc.update(CHANGE_SUBMITTED_GEOMETRY, s.addValue("rc", rc.get(0)));
    }
  }

  /** {@code DELETE_FOREST_COVER}: each previous polygon (children first), then the opening-level damage rows. */
  void deletePrevious(long openingId, List<PolygonRow> polygons) {
    Set<Long> newIds = new LinkedHashSet<>();
    polygons.forEach(p -> newIds.add(p.forestCoverId()));
    for (Long fc : jdbc.queryForList(OLD_IDS, new MapSqlParameterSource("opening", openingId), Long.class)) {
      if (newIds.contains(fc)) continue;
      MapSqlParameterSource f = new MapSqlParameterSource("fc", fc);
      jdbc.update(DELETE_FORHEALTH_FC, f);
      jdbc.update(DELETE_SPECIES, f);
      jdbc.update(DELETE_LAYER, f);
      jdbc.update(DELETE_NONMAP, f);
      // results_forest_cover_geometry.init + remove (its row-count error was not checked).
      jdbc.update(DELETE_GEOMETRY, f);
      jdbc.update(DELETE_FC, f);
    }
    jdbc.update(DELETE_FORHEALTH_OPENING, new MapSqlParameterSource("opening", openingId)
        .addValue("newIds", new ArrayList<>(newIds)));
  }

  /**
   * #4: {@code for_cov_spec_cur2} (species of layers I, 1-4 ordered by polygon, layer code DESC, then the species
   * keys): the first row of a polygon whose code is still NULL sets it to that layer's {@code species_order = 1}
   * code (update user / timestamp, revision + 1); later rows find it set. Then the polygons still NULL take
   * {@code OPENING.prev_tree_spp1_code} (no audit columns, no revision).
   */
  void treeSpecies(List<PolygonRow> polygons, FcAccumulation acc, Map<Long, String> leadingByLayer) {
    for (PolygonRow p : polygons) {
      Optional<LayerRow> top = acc.layers().stream()
          .filter(l -> l.forestCoverId() == p.forestCoverId() && LEADING_LAYERS.contains(l.forestCoverLayerCode())
              && leadingByLayer.containsKey(l.forestCoverLayerId()))
          .min(Comparator.comparing(LayerRow::forestCoverLayerCode, Comparator.reverseOrder())
              .thenComparingLong(LayerRow::forestCoverLayerId));
      if (top.isPresent()) {
        jdbc.update(SET_TREE_SPECIES, new MapSqlParameterSource("fc", p.forestCoverId())
            .addValue("code", leadingByLayer.get(top.get().forestCoverLayerId()))
            .addValue("user", top.get().submittedBy()));
      }
    }
    for (PolygonRow p : polygons) {
      jdbc.update(DEFAULT_TREE_SPECIES, new MapSqlParameterSource("fc", p.forestCoverId())
          .addValue("opening", p.openingId()));
    }
  }

  LocalDate today() {
    Date d = jdbc.getJdbcTemplate().queryForObject(ARCHIVE_DATE, Date.class);
    return d == null ? LocalDate.now() : d.toLocalDate();
  }

  private static LocalDate date(List<Date> rows) {
    return rows.isEmpty() || rows.get(0) == null ? null : rows.get(0).toLocalDate();
  }

  private long count(String sql, MapSqlParameterSource p) {
    Long n = jdbc.queryForObject(sql, p, Long.class);
    return n == null ? 0 : n;
  }
}
