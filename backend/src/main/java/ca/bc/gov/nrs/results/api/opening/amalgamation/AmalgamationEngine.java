package ca.bc.gov.nrs.results.api.opening.amalgamation;

import static ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationMergeSteps.CHILDREN;
import static ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationMergeSteps.first;
import static ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationMergeSteps.newId;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationMergeSteps.Child;
import ca.bc.gov.nrs.results.api.opening.delete.OpeningDeleteCascade;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The write paths of {@code RESULTS_OPENING_AMALGAMATION} that RESULTS210 runs ({@code MERGE},
 * {@code APPROVE_XML_SUBMISSION}, {@code REJECT}; nr-mof-db
 * {@code PACKAGE_BODIES/V202610091457.32__RESULTS_OPENING_AMALGAMATION.sql} 939-1589; docs/legacy/plsql-catalog.md
 * "RESULTS_OPENING_AMALGAMATION"), in the legacy statement order. Runs in the caller's transaction; returns the
 * object-storage keys of the map images it deleted, which the caller removes after commit (T5).
 *
 * <p>Audit (docs/audit.md): where legacy turned trigger auditing off the {@link AuditService} is stopped; each
 * {@code INSERT_AUDIT_EVENT} is a {@link AuditService#startEvent}; DML on audited tables while an event is active is
 * {@link AuditService#record recorded}.
 */
@Component
public class AmalgamationEngine {

  /** {@code RESULTS_SPATIAL_UTIL.C_FEATURE_CLASS_SKEY_OPENING}. */
  static final long SKEY_OPENING = 2409;

  static final String PRIMARY_AND_SUBMITTER = "SELECT ao.opening_id primary_opening_id, o.entry_userid"
      + " FROM the.opening_amalgamation oa, the.opening o, the.amalgamated_opening ao"
      + " WHERE oa.opening_id = :newId AND oa.opening_amalgamation_id = ao.opening_amalgamation_id"
      + " AND ao.primary_opening_ind = 'Y' AND o.opening_id = oa.opening_id";
  static final String PRIMARY = "SELECT ao.opening_id FROM the.opening_amalgamation oa, the.amalgamated_opening ao"
      + " WHERE ao.primary_opening_ind = 'Y' AND oa.opening_id = :newId"
      + " AND oa.opening_amalgamation_id = ao.opening_amalgamation_id";
  static final String AMALGAMATION_ID = "SELECT DISTINCT opening_amalgamation_id FROM the.opening_amalgamation"
      + " WHERE opening_id = :newId";

  // ── MERGE (1020-1362) ──────────────────────────────────────────────────
  /** {@code curr_standards}: latest declared milestone first (ties: SSU id, legacy left them undefined). */
  static final String STANDARDS = "SELECT ssu.stocking_standard_unit_id"
      + " FROM the.stocking_standard_unit ssu, the.stocking_milestone sm"
      + " WHERE ssu.opening_id IN (" + CHILDREN + ")"
      + " AND ssu.stocking_standard_unit_id = sm.stocking_standard_unit_id (+)"
      + " GROUP BY ssu.stocking_standard_unit_id ORDER BY MAX(sm.declared_date) DESC NULLS LAST,"
      + " ssu.stocking_standard_unit_id";
  static final String MOVE_SSU = "UPDATE the.stocking_standard_unit SET opening_id = :newId,"
      + " standards_unit_id = :no, update_timestamp = SYSDATE, update_userid = :user,"
      + " revision_count = revision_count + 1 WHERE stocking_standard_unit_id = :id";
  static final String MOVE_LAYERS = moveAudited("stocking_layer");
  static final String MOVE_ECOLOGY = moveAudited("stocking_ecology");
  /** {@code curr_forest_cover}: primary first. */
  static final String FOREST_COVERS = "SELECT forest_cover_id FROM the.forest_cover"
      + " WHERE opening_id IN (" + CHILDREN + ")"
      + " ORDER BY DECODE(opening_id, :primary, 1, 2), opening_id, stocking_standard_unit_id, silv_polygon_no";
  static final String MOVE_FOREST_COVER = "UPDATE the.forest_cover SET opening_id = :newId, silv_polygon_no = :no,"
      + " update_timestamp = SYSDATE, update_userid = :user, revision_count = revision_count + 1"
      + " WHERE forest_cover_id = :id";
  static final String MOVE_FORHEALTH = moveAudited("forhealth_rslt");
  static final String MOVE_ATTACHMENTS = moveAudited("opening_attachment");
  static final String MOVE_FC_ARCHIVE = moveAudited("forest_cover_archive");
  static final String MOVE_FORHEALTH_ARCHIVE = moveAudited("forhealth_rslt_archive");
  static final String MOVE_COMMENT_LINKS = "UPDATE the.opening_comment_link SET opening_id = :newId"
      + " WHERE opening_id IN (" + CHILDREN + ")";
  static final String OPENING_ROW = "SELECT * FROM the.opening WHERE opening_id = :id";
  static final String APPROVE_OPENING = "UPDATE the.opening SET opening_status_code = 'APP',"
      + " update_timestamp = SYSDATE, update_userid = :user, revision_count = revision_count + 1"
      + " WHERE opening_id = :id";
  static final String DELETE_RIP = "DELETE FROM the.results_inbox_preview WHERE opening_amalgamation_id = :oaId";
  static final String DELETE_AO = "DELETE FROM the.amalgamated_opening WHERE opening_amalgamation_id = :oaId";
  static final String DELETE_OA = "DELETE FROM the.opening_amalgamation WHERE opening_amalgamation_id = :oaId";

  // ── MERGE_SPATIAL (939-1016) ──────────────────────────────────────────
  /** {@code RESULTS_SPATIAL_UTIL.AMALGAMATE_OPENINGS}' validity check (it raised -20100 on the first invalid one). */
  static final String INVALID_CHILD_GEOMETRIES = "SELECT COUNT(*) FROM the.opening_geometry og"
      + " WHERE og.opening_id IN (" + CHILDREN + ") AND og.geometry IS NOT NULL"
      + " AND SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(og.geometry, 0.0005) <> 'TRUE'";
  static final String CHILD_GEOMETRIES = "SELECT COUNT(*) FROM the.opening_geometry og"
      + " WHERE og.opening_id IN (" + CHILDREN + ") AND og.geometry IS NOT NULL";
  static final String MIN_OBSERVATION = "SELECT MIN(og.observation_date) FROM the.opening_geometry og"
      + " WHERE og.opening_id IN (" + CHILDREN + ")";
  /** {@code AMALGAMATE_OPENINGS}: the union of the children's opening polygons, in the database. */
  static final String UNION = "(SELECT SDO_AGGR_UNION(SDOAGGRTYPE(og.geometry, 0.0005)) geom"
      + " FROM the.opening_geometry og WHERE og.opening_id IN (" + CHILDREN + ") AND og.geometry IS NOT NULL)";
  static final String NEW_GEOMETRY_REVISION = "SELECT revision_count FROM the.opening_geometry"
      + " WHERE opening_id = :newId";
  static final String INSERT_GEOMETRY = "INSERT INTO the.opening_geometry (opening_id, geometry, feature_area,"
      + " feature_perimeter, capture_method_code, data_source_code, feature_class_skey, observation_date,"
      + " data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " SELECT :newId, u.geom, ROUND(SDO_GEOM.SDO_AREA(u.geom, 0.0005) / 10000, 4),"
      + " ROUND(SDO_GEOM.SDO_LENGTH(u.geom, 0.0005), 4), NULL, NULL, " + SKEY_OPENING + ", :obs,"
      + " 'Amalgamated by RESULTS', :sub, SYSDATE, :sub, SYSDATE, 1 FROM " + UNION + " u WHERE u.geom IS NOT NULL";
  static final String GEOMETRY_CHANGES = "SELECT CASE WHEN og.geometry IS NULL"
      + " OR SDO_GEOM.RELATE(og.geometry, 'EQUAL', u.geom, 0.0005) = 'FALSE' THEN 'Y' ELSE 'N' END"
      + " FROM the.opening_geometry og, " + UNION + " u WHERE og.opening_id = :newId";
  static final String UPDATE_GEOMETRY = "UPDATE the.opening_geometry SET (geometry, feature_area, feature_perimeter)"
      + " = (SELECT u.geom, ROUND(SDO_GEOM.SDO_AREA(u.geom, 0.0005) / 10000, 4),"
      + " ROUND(SDO_GEOM.SDO_LENGTH(u.geom, 0.0005), 4) FROM " + UNION + " u),"
      + " capture_method_code = NULL, data_source_code = NULL, feature_class_skey = " + SKEY_OPENING + ","
      + " observation_date = :obs, data_quality_comment = 'Amalgamated by RESULTS', update_userid = :sub,"
      + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE opening_id = :newId AND revision_count = :rc";
  static final String NEW_CBOA_ROWS = "SELECT * FROM the.cut_block_open_admin WHERE opening_id = :newId"
      + " ORDER BY cut_block_open_admin_id";
  static final String CBOA_ROW = "SELECT * FROM the.cut_block_open_admin WHERE cut_block_open_admin_id = :id";
  /** All tenure rows of the new opening, audit columns untouched (legacy). */
  static final String CBOA_GROSS_FROM_GEOMETRY = "UPDATE the.cut_block_open_admin SET opening_gross_area ="
      + " NVL((SELECT feature_area FROM the.opening_geometry WHERE opening_id = :newId), 0)"
      + " WHERE opening_id = :newId";

  // ── MERGE step 17: children deleted ───────────────────────────────────
  static final String DEL_SLS_ARCHIVE = "DELETE FROM the.stocking_layer_species_archive slsa WHERE EXISTS (SELECT 1"
      + " FROM the.stocking_layer_archive sla WHERE sla.opening_id = :id"
      + " AND sla.stocking_layer_id = slsa.stocking_layer_id)";
  static final String DEL_SL_ARCHIVE = "DELETE FROM the.stocking_layer_archive WHERE opening_id = :id";
  static final String DEL_SE_ARCHIVE = "DELETE FROM the.stocking_ecology_archive WHERE opening_id = :id";
  static final String DEL_SSG_ARCHIVE = "DELETE FROM the.stocking_standard_geom_archive ssga WHERE EXISTS (SELECT 1"
      + " FROM the.stocking_standard_unit_archive ssua WHERE ssua.opening_id = :id"
      + " AND ssua.stocking_standard_unit_id = ssga.stocking_standard_unit_id)";
  static final String DEL_SSU_ARCHIVE = "DELETE FROM the.stocking_standard_unit_archive WHERE opening_id = :id";
  static final String DEL_SEH = "DELETE FROM the.stocking_event_history WHERE opening_id = :id";
  static final String DEL_OAH = "DELETE FROM the.opening_amendment_history WHERE opening_id = :id";
  static final String DEL_CHILD_AO = "DELETE FROM the.amalgamated_opening WHERE opening_id = :id";
  static final String OMI_KEYS = "SELECT RAWTOHEX(opening_map_image_guid) FROM the.opening_map_image"
      + " WHERE opening_id = :id";
  static final String DEL_OMI = "DELETE FROM the.opening_map_image WHERE opening_id = :id";
  static final String CHILD_GEOMETRY_REVISION = "SELECT revision_count FROM the.opening_geometry"
      + " WHERE opening_id = :id";
  /** {@code RESULTS_OPENING_GEOMETRY.REMOVE} = {@code RESULTS_SEA.SEA_DELETE} then the revision-checked delete. */
  static final String DEL_SEA = "DELETE FROM the.opening_slope_aspect_elevation WHERE opening_id = :id";
  static final String DEL_CHILD_GEOMETRY = "DELETE FROM the.opening_geometry WHERE opening_id = :id"
      + " AND revision_count = :rc";
  static final String DEL_CHILD_OPENING = "DELETE FROM the.opening WHERE opening_id = :id";

  // ── REJECT (1488-1589) ────────────────────────────────────────────────
  static final String REJECT_HEADER = "SELECT oa.opening_amalgamation_id, new_o.revision_count, new_o.entry_userid"
      + " FROM the.opening_amalgamation oa, the.opening new_o"
      + " WHERE oa.opening_id = :newId AND new_o.opening_id = oa.opening_id";
  /** {@code curr_update_opening} (legacy had no ORDER BY; ordered by opening id). */
  static final String REJECT_CHILDREN = "SELECT o.opening_id, o.revision_count"
      + " FROM the.opening o, the.amalgamated_opening ao, the.opening_amalgamation oa"
      + " WHERE oa.opening_id = :newId AND ao.opening_amalgamation_id = oa.opening_amalgamation_id"
      + " AND o.opening_id = ao.opening_id ORDER BY o.opening_id";
  static final String REOPEN_CHILD = "UPDATE the.opening SET opening_status_code = 'APP', update_userid = :user,"
      + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE opening_id = :id AND revision_count = :rc";
  static final String CURRENT_REVISION = "SELECT revision_count FROM the.opening WHERE opening_id = :id";

  /** The REJ event text (legacy, verbatim) before the note. */
  static final String REJECT_PREFIX = "Opening amalgamation is rejected, all openings in list will have status set"
      + " back to APP(approve). Rejection note: ";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final GeoAudit geoAudit;
  private final AmalgamationMergeSteps steps;
  private final CboaMaintenance cboa;
  private final OpeningDeleteCascade deleteCascade;

  public AmalgamationEngine(NamedParameterJdbcTemplate jdbc, AuditService audit, GeoAudit geoAudit,
      AmalgamationMergeSteps steps, CboaMaintenance cboa, OpeningDeleteCascade deleteCascade) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.geoAudit = geoAudit;
    this.steps = steps;
    this.cboa = cboa;
    this.deleteCascade = deleteCascade;
  }

  /**
   * {@code MERGE(new, user, submitted_by OUT)}: the online approval. Children's stocking standards (renumbered by
   * latest declaration), forest cover (renumbered, primary first), forest health, activities, land status history,
   * attachments, archives and comments move to the new opening; tenure and amendments merge; the APP event; the new
   * opening becomes APP; its polygon is the union of the children's; the children are deleted.
   *
   * @return object keys of the deleted forest cover / opening map images
   */
  public List<String> merge(long newOpeningId, UserContext user) {
    audit.stop();
    MapSqlParameterSource n = newId(newOpeningId);
    List<Map<String, Object>> head = jdbc.queryForList(PRIMARY_AND_SUBMITTER, n);
    if (head.isEmpty()) throw noDataFound();
    long primary = ((Number) head.get(0).get("PRIMARY_OPENING_ID")).longValue();
    String submittedBy = (String) head.get(0).get("ENTRY_USERID");
    long oaId = amalgamationId(n);
    String uid = user.userId();

    int no = 0;
    for (Long ssu : jdbc.queryForList(STANDARDS, n, Long.class)) {
      RevisionCheck.requireOneRow(jdbc.update(MOVE_SSU, newId(newOpeningId).addValue("no", Integer.toString(++no))
          .addValue("user", uid).addValue("id", ssu)));
    }
    jdbc.update(MOVE_LAYERS, withUser(n, uid));
    jdbc.update(MOVE_ECOLOGY, withUser(n, uid));
    no = 0;
    for (Long fc : jdbc.queryForList(FOREST_COVERS, newId(newOpeningId).addValue("primary", primary), Long.class)) {
      RevisionCheck.requireOneRow(jdbc.update(MOVE_FOREST_COVER, newId(newOpeningId)
          .addValue("no", Integer.toString(++no)).addValue("user", uid).addValue("id", fc)));
    }
    jdbc.update(MOVE_FORHEALTH, withUser(n, uid));

    steps.mergeActivities(newOpeningId, primary, user);
    List<String> keys = new ArrayList<>(steps.mergeLandStatus(newOpeningId, user));

    jdbc.update(MOVE_ATTACHMENTS, withUser(n, uid));
    jdbc.update(MOVE_FC_ARCHIVE, withUser(n, uid));
    jdbc.update(MOVE_FORHEALTH_ARCHIVE, withUser(n, uid));
    jdbc.update(MOVE_COMMENT_LINKS, n);

    String description = steps.auditDescription(newOpeningId);
    steps.mergeTenure(newOpeningId, primary, user, false);
    steps.mergeAuditAndAmendments(newOpeningId, primary);

    audit.startEvent(AuditEventRequest.forOpening(newOpeningId, "APP", description, uid).withOpeningStatus("APP"));
    approveOpening(newOpeningId, user);
    mergeSpatial(newOpeningId, submittedBy);
    jdbc.update(DELETE_RIP, new MapSqlParameterSource("oaId", oaId));

    audit.stop();
    for (Child child : steps.childrenPrimaryFirst(newOpeningId)) {
      keys.addAll(deleteChild(child.openingId()));
    }
    jdbc.update(DELETE_OA, new MapSqlParameterSource("oaId", oaId));
    return keys;
  }

  /**
   * {@code APPROVE_XML_SUBMISSION(new, user)}: the ESF approval. The submitted opening already carries its own
   * standards, forest cover and spatial; tenure (the submitted rows are replaced by the children's), activities,
   * land status history and amendments merge; the amalgamation rows are deleted; the APP event; tenure reconciled;
   * the new opening becomes APP.
   *
   * <p>Legacy then looped over a cursor that joined the amalgamation rows it had just deleted, so the children were
   * never deleted and stay in AMG (register R3). {@code deleteChildren} (setting
   * {@code results.amalgamation.delete-children-on-approve}, default false = legacy) deletes each child with the
   * shared {@code RESULTS_DELETE_OPENING} port instead.
   */
  public List<String> approveXmlSubmission(long newOpeningId, UserContext user, boolean deleteChildren) {
    audit.stop();
    MapSqlParameterSource n = newId(newOpeningId);
    Long primary = first(jdbc.queryForList(PRIMARY, n, Long.class));
    String description = steps.auditDescription(newOpeningId);
    long oaId = amalgamationId(n);
    List<Child> children = steps.childrenPrimaryFirst(newOpeningId);

    steps.mergeTenure(newOpeningId, primary, user, true);
    steps.mergeActivities(newOpeningId, null, user);
    List<String> keys = new ArrayList<>(steps.mergeLandStatus(newOpeningId, user));
    steps.mergeAuditAndAmendments(newOpeningId, primary);

    MapSqlParameterSource oa = new MapSqlParameterSource("oaId", oaId);
    jdbc.update(DELETE_RIP, oa);
    jdbc.update(DELETE_AO, oa);
    jdbc.update(DELETE_OA, oa);

    if (deleteChildren) {
      for (Child child : children) {
        Long rc = first(jdbc.queryForList(CURRENT_REVISION, new MapSqlParameterSource("id", child.openingId()),
            Long.class));
        if (rc != null) keys.addAll(deleteCascade.delete(child.openingId(), rc, user));
      }
    }

    audit.startEvent(AuditEventRequest.forOpening(newOpeningId, "APP", description, user.userId())
        .withOpeningStatus("APP"));
    cboa.reconcile(newOpeningId, null, user);
    approveOpening(newOpeningId, user);
    return keys;
  }

  /** What {@link #reject} did, for the e-mail. */
  public record RejectOutcome(String submittedByUser, List<Long> childOpeningIds, List<String> objectKeys) {}

  /**
   * {@code REJECT(new, user, submitted_by OUT, note)}: every child back to APP (revision-checked) with a REJ event;
   * the pre-approval and amalgamated-opening rows deleted; the new opening deleted with {@code RESULTS_DELETE_OPENING};
   * a DEL event on the deleted new opening.
   *
   * <p>Fixed: legacy inserted each child's REJ event <em>after</em> that child's status update, so the first child's
   * change was not audited and each later child's change was recorded under the previous child's event. The event now
   * comes first. The delete of the new opening still runs under the last child's REJ event, as in legacy.
   */
  public RejectOutcome reject(long newOpeningId, String rejectNote, UserContext user) {
    audit.stop();
    MapSqlParameterSource n = newId(newOpeningId);
    List<Map<String, Object>> head = jdbc.queryForList(REJECT_HEADER, n);
    if (head.isEmpty()) throw noDataFound();
    long oaId = ((Number) head.get(0).get("OPENING_AMALGAMATION_ID")).longValue();
    long newRevision = ((Number) head.get(0).get("REVISION_COUNT")).longValue();
    String submittedBy = (String) head.get(0).get("ENTRY_USERID");
    String description = REJECT_PREFIX + (rejectNote == null ? "" : rejectNote);

    List<Long> childIds = new ArrayList<>();
    for (Map<String, Object> c : jdbc.queryForList(REJECT_CHILDREN, n)) {
      long child = ((Number) c.get("OPENING_ID")).longValue();
      childIds.add(child);
      audit.startEvent(AuditEventRequest.forOpening(child, "REJ", description, user.userId())
          .withOpeningStatus("APP"));
      MapSqlParameterSource id = new MapSqlParameterSource("id", child);
      Map<String, Object> before = first(jdbc.queryForList(OPENING_ROW, id));
      RevisionCheck.requireOneRow(jdbc.update(REOPEN_CHILD, new MapSqlParameterSource("id", child)
          .addValue("user", user.userId()).addValue("rc", c.get("REVISION_COUNT"))));
      audit.record("OPENING", "U", before, first(jdbc.queryForList(OPENING_ROW, id)));
    }
    MapSqlParameterSource oa = new MapSqlParameterSource("oaId", oaId);
    jdbc.update(DELETE_RIP, oa);
    jdbc.update(DELETE_AO, oa);
    List<String> keys = deleteCascade.delete(newOpeningId, newRevision, user);
    audit.startEvent(AuditEventRequest.forOpening(newOpeningId, "DEL",
        "Opening created for amalgamtaion is deleted : Opening ID = " + newOpeningId + ". Reject note: "
            + (rejectNote == null ? "" : rejectNote), user.userId()).withOpeningStatus("AMG"));
    return new RejectOutcome(submittedBy, childIds, keys);
  }

  // ── steps ─────────────────────────────────────────────────────────────

  /** {@code UPDATE OPENING SET opening_status_code = 'APP' ...} (no revision check), audited. */
  void approveOpening(long newOpeningId, UserContext user) {
    MapSqlParameterSource id = new MapSqlParameterSource("id", newOpeningId);
    Map<String, Object> before = first(jdbc.queryForList(OPENING_ROW, id));
    RevisionCheck.requireOneRow(jdbc.update(APPROVE_OPENING,
        new MapSqlParameterSource("id", newOpeningId).addValue("user", user.userId())));
    audit.record("OPENING", "U", before, first(jdbc.queryForList(OPENING_ROW, id)));
  }

  /**
   * {@code MERGE_SPATIAL(new, user, submitted_by)}: when any child has a polygon, the new opening's polygon is their
   * union (added, or changed when one exists) with area / perimeter, skey 2409, the earliest observation date,
   * "Amalgamated by RESULTS" and the submitter as entry / update user; every tenure row of the new opening takes the
   * polygon's area. The geometry never leaves the database. A child polygon that fails validation is legacy's
   * {@code -20100 AMALGAMATE_OPENINGS : Invalid Geometry}.
   */
  void mergeSpatial(long newOpeningId, String submittedBy) {
    MapSqlParameterSource n = newId(newOpeningId);
    if (count(INVALID_CHILD_GEOMETRIES, n) > 0) {
      throw new BusinessRuleException(AmalgamationErrors.unexpected("-20100",
          "ORA-20100: AMALGAMATE_OPENINGS : Invalid Geometry"));
    }
    if (count(CHILD_GEOMETRIES, n) == 0) return;
    Timestamp observation = jdbc.queryForObject(MIN_OBSERVATION, n, Timestamp.class);
    MapSqlParameterSource p = newId(newOpeningId).addValue("obs", observation).addValue("sub", submittedBy);
    Long rc = first(jdbc.queryForList(NEW_GEOMETRY_REVISION, n, Long.class));
    if (rc == null) {
      jdbc.update(INSERT_GEOMETRY, p);
      geoAudit.inserted(GeoTable.OPENING_GEOMETRY, newOpeningId);
    } else {
      boolean changed = "Y".equals(first(jdbc.queryForList(GEOMETRY_CHANGES, n, String.class)));
      Map<String, Object> before = geoAudit.attributes(GeoTable.OPENING_GEOMETRY, newOpeningId);
      RevisionCheck.requireOneRow(jdbc.update(UPDATE_GEOMETRY, p.addValue("rc", rc)));
      geoAudit.updated(GeoTable.OPENING_GEOMETRY, newOpeningId, before,
          geoAudit.attributes(GeoTable.OPENING_GEOMETRY, newOpeningId), changed);
    }
    List<Map<String, Object>> before = jdbc.queryForList(NEW_CBOA_ROWS, n);
    jdbc.update(CBOA_GROSS_FROM_GEOMETRY, n);
    for (Map<String, Object> row : before) {
      audit.record("CUT_BLOCK_OPEN_ADMIN", "U", row, first(jdbc.queryForList(CBOA_ROW,
          new MapSqlParameterSource("id", row.get("CUT_BLOCK_OPEN_ADMIN_ID")))));
    }
  }

  /** MERGE step 17 for one child (auditing off): archives, history, its amalgamation row, map images, polygon, row. */
  List<String> deleteChild(long openingId) {
    MapSqlParameterSource id = new MapSqlParameterSource("id", openingId);
    jdbc.update(DEL_SLS_ARCHIVE, id);
    jdbc.update(DEL_SL_ARCHIVE, id);
    jdbc.update(DEL_SE_ARCHIVE, id);
    jdbc.update(DEL_SSG_ARCHIVE, id);
    jdbc.update(DEL_SSU_ARCHIVE, id);
    jdbc.update(DEL_SEH, id);
    jdbc.update(DEL_OAH, id);
    jdbc.update(DEL_CHILD_AO, id);
    List<String> keys = new ArrayList<>(jdbc.queryForList(OMI_KEYS, id, String.class));
    jdbc.update(DEL_OMI, id);
    Long rc = first(jdbc.queryForList(CHILD_GEOMETRY_REVISION, id, Long.class));
    if (rc != null) {
      jdbc.update(DEL_SEA, id);
      RevisionCheck.requireOneRow(jdbc.update(DEL_CHILD_GEOMETRY,
          new MapSqlParameterSource("id", openingId).addValue("rc", rc)));
    }
    RevisionCheck.requireOneRow(jdbc.update(DEL_CHILD_OPENING, id));
    return keys;
  }

  private long amalgamationId(MapSqlParameterSource n) {
    Long oaId = first(jdbc.queryForList(AMALGAMATION_ID, n, Long.class));
    if (oaId == null) throw noDataFound();
    return oaId;
  }

  private long count(String sql, MapSqlParameterSource p) {
    Long c = jdbc.queryForObject(sql, p, Long.class);
    return c == null ? 0 : c;
  }

  /** {@code SELECT ... INTO} with no row: MAINLINE's WHEN OTHERS. */
  private static BusinessRuleException noDataFound() {
    return new BusinessRuleException(AmalgamationErrors.unexpected("100", "ORA-01403: no data found"));
  }

  private static MapSqlParameterSource withUser(MapSqlParameterSource n, String user) {
    return new MapSqlParameterSource(n.getValues()).addValue("user", user);
  }

  /** {@code UPDATE <table> SET opening_id = new, update_timestamp, update_userid, revision_count + 1} for children. */
  private static String moveAudited(String table) {
    return "UPDATE the." + table + " SET opening_id = :newId, update_timestamp = SYSDATE, update_userid = :user,"
        + " revision_count = revision_count + 1 WHERE opening_id IN (" + CHILDREN + ")";
  }
}
