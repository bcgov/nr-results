package ca.bc.gov.nrs.results.api.opening.forestcover;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.ObjectKeys;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS320 "Delete Forest Cover" ({@code Results320ForestCovSummAction.handleDelete} →
 * {@code RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER}, nr-mof-db {@code PACKAGE_BODIES/
 * V202610091457.23__RESULTS_320_FOREST_COV_SUMM.sql}; docs/legacy/plsql-catalog.md §2.7 "REMOVE_FOREST_COVER";
 * docs/legacy/screens.md A320).
 *
 * <p>Server-side checks, in this order: key changed and write fence ({@code writes.begin}); System Admin (legacy
 * {@code getFCDeleteEnabled}: {@code getIsSystemAdmin()}, the button had no WebADE action; 403 like the 301 Delete);
 * the opening revision the page loaded (stale page, R7); opening status not AMG / AMD / DFT / SUB (RESULTS-128,
 * {@code isOpeningStatusValidToDeleteFC}); at least one polygon (the button needed rows); then the procedure's s.108
 * check ({@code results.web.warning.delete.fc}, raised as an error: no {@code ~W}, so legacy rolled back).
 *
 * <p>Then the procedure, in order: per polygon the damage agents, species, layers, non-mapped areas, the geometry
 * (with a {@code DEL} "Delete forest cover geometry for opening id N" event per polygon that has one), the polygon;
 * the map images and land status rows of every land status day; the opening-level damage agents; the {@code DEL}
 * "Delete forest cover for opening id N" event. Archives stay. The map-image objects are deleted only after commit
 * (T5; legacy deleted them first, before the s.108 check, from a GUID list call that did not match the procedure).
 */
@Service
public class ForestCoverDeleteService {

  private static final Logger LOG = LoggerFactory.getLogger(ForestCoverDeleteService.class);

  /** Server-side guard for a button legacy disabled (S9; no legacy key). */
  static final String FORBIDDEN = "results.error.forbidden";
  /** " Unable to delete forest cover record that is associated with a s.108 application." */
  static final String S108 = "results.web.warning.delete.fc";
  /** RESULTS-128: Delete FC is not allowed for an opening with status AMG, AMD, SUB or DFT. */
  static final Set<String> LOCKED_STATUSES = Set.of("AMG", "AMD", "DFT", "SUB");

  static final String FC_IDS = "SELECT forest_cover_id FROM the.forest_cover WHERE opening_id = :opening"
      + " ORDER BY forest_cover_id FOR UPDATE";
  static final String S108_COUNT = "SELECT COUNT(sra.silv_relief_application_no) FROM the.silv_relief_application sra"
      + " WHERE sra.activity_treatment_unit_id IN (SELECT activity_treatment_unit_id"
      + " FROM the.activity_treatment_unit WHERE opening_id = :opening)";
  static final String GEOMETRY_RC = "SELECT revision_count FROM the.forest_cover_geometry WHERE forest_cover_id = :fc";
  /** The land status days ({@code results_date_utils.trunc_time(opening_land_status_date)}). */
  static final String LAND_STATUS_DAYS = "SELECT TRUNC(opening_land_status_date) FROM the.opening_land_status"
      + " WHERE opening_id = :opening";
  static final String MAP_IMAGE_KEYS = "SELECT RAWTOHEX(forest_cover_map_image_guid) FROM the.forest_cover_map_image"
      + " WHERE opening_id = :opening AND TRUNC(opening_land_status_date) IN (SELECT TRUNC(opening_land_status_date)"
      + " FROM the.opening_land_status WHERE opening_id = :opening)";
  static final String DELETE_MAP_IMAGES = "DELETE FROM the.forest_cover_map_image WHERE opening_id = :opening"
      + " AND TRUNC(opening_land_status_date) = :day";
  static final String DELETE_LAND_STATUS = "DELETE FROM the.opening_land_status WHERE opening_id = :opening"
      + " AND TRUNC(opening_land_status_date) = :day";
  static final String DELETE_FORHEALTH_OPENING = "DELETE FROM the.forhealth_rslt WHERE opening_id = :opening";

  private final NamedParameterJdbcTemplate jdbc;
  private final OpeningWriteSupport writes;
  private final AuditService audit;
  private final StoredObjects objects;

  public ForestCoverDeleteService(NamedParameterJdbcTemplate jdbc, OpeningWriteSupport writes, AuditService audit,
      StoredObjects objects) {
    this.jdbc = jdbc;
    this.writes = writes;
    this.audit = audit;
    this.objects = objects;
  }

  /**
   * Deletes all forest cover of the opening.
   *
   * @param systemAdmin the caller holds {@code RESULTS_SYSTEM_ADMIN}
   */
  @Transactional
  public void delete(long openingId, ForestCoverDeleteRequest req, UserContext user, boolean systemAdmin) {
    ForestCoverDeleteRequest r = req == null ? new ForestCoverDeleteRequest(null, null) : req;
    OpeningWriteContext op = writes.begin(openingId, r.keyCheck(), user);
    if (!systemAdmin) throw new AccessDeniedException("Delete Forest Cover requires RESULTS_SYSTEM_ADMIN");
    if (r.revisionCount() != null && r.revisionCount() != op.openingRevisionCount()) {
      throw new BusinessRuleException(RevisionCheck.modified2());
    }
    if (op.openingStatusCode() != null && LOCKED_STATUSES.contains(op.openingStatusCode())) {
      throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));
    }
    MapSqlParameterSource opening = new MapSqlParameterSource("opening", openingId);
    List<Long> polygons = jdbc.queryForList(FC_IDS, opening, Long.class);
    if (polygons.isEmpty()) throw new BusinessRuleException(RevisionCheck.modified2());
    Long s108 = jdbc.queryForObject(S108_COUNT, opening, Long.class);
    if (s108 != null && s108 > 0) throw new BusinessRuleException(RuleViolation.error(S108));

    // results_globals.reset_all; set_auditing_enabled_ind('Y'): no event until the geometry / final ones.
    audit.stop();
    for (Long fc : polygons) {
      MapSqlParameterSource f = new MapSqlParameterSource("fc", fc);
      jdbc.update(FcProcessor.DELETE_FORHEALTH_FC, f);
      jdbc.update(FcProcessor.DELETE_SPECIES, f);
      jdbc.update(FcProcessor.DELETE_LAYER, f);
      jdbc.update(FcProcessor.DELETE_NONMAP, f);
      List<Long> rc = jdbc.queryForList(GEOMETRY_RC, f, Long.class);
      if (!rc.isEmpty() && rc.get(0) != null) {
        audit.startEvent(AuditEventRequest.forOpening(openingId, "DEL",
            "Delete forest cover geometry for opening id " + openingId, user.userId()));
        // results_forest_cover_geometry.remove; its row-count error was not checked.
        jdbc.update(FcProcessor.DELETE_GEOMETRY, f);
      }
      jdbc.update(FcProcessor.DELETE_FC, f);
    }

    Set<String> keys = new LinkedHashSet<>(jdbc.queryForList(MAP_IMAGE_KEYS, opening, String.class));
    for (java.sql.Date day : new LinkedHashSet<>(jdbc.queryForList(LAND_STATUS_DAYS, opening, java.sql.Date.class))) {
      MapSqlParameterSource d = new MapSqlParameterSource("opening", openingId).addValue("day", day);
      jdbc.update(DELETE_MAP_IMAGES, d);
      jdbc.update(DELETE_LAND_STATUS, d);
    }
    jdbc.update(DELETE_FORHEALTH_OPENING, opening);
    audit.startEvent(AuditEventRequest.forOpening(openingId, "DEL", "Delete forest cover for opening id " + openingId,
        user.userId()));

    for (String key : keys) {
      if (ObjectKeys.isLegacyGuid(key)) {
        objects.deleteAfterCommit(key);
      } else if (key != null) {
        LOG.warn("Opening {} forest cover delete: not removing object with unexpected key {}", openingId, key);
      }
    }
  }
}
