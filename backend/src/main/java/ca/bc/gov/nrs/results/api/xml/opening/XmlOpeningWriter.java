package ca.bc.gov.nrs.results.api.xml.opening;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.AmalgTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.OpeningTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.TenureTemp;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The opening half of {@code RESULTS_PROCESS_XML} (PROD PX; docs/legacy/esf-submissions.md §9): the
 * {@code process_xml_submission} preamble and C.3 {@code process_user_data}, C.4 {@code process_opening} (opening,
 * OPENING_GEOMETRY, tenure / CBOA; the standards call is the caller's), C.8 {@code derive_opening_geometry}, the C.2
 * step 6 tail (CBOA mainline loop, {@code update_opening_milestones}), C.4b {@code process_amalg}, and the C.2
 * opening touch and empty-submission check.
 *
 * <p>Audit (docs/audit.md, C.11): the ES event per opening ({@code email_sent_ind 'Y'}, the submission id), details
 * off for the INSERT of a new opening, OPENING / CBOA rows recorded through {@link AuditService#record}, the
 * OPENING_GEOMETRY trigger through {@link GeoAudit}. Nothing is ever thrown for a business failure: the legacy
 * handler text is added to the work.
 */
@Component
class XmlOpeningWriter {

  /** {@code RESULTS_SPATIAL_UTIL.c_feature_class_skey_opening}. */
  static final long SKEY_OPENING = 2409;
  /** {@code RESULTS_CONSTANTS.c_default_max_perm_access}. */
  static final BigDecimal DEFAULT_MAX_PERM_ACCESS = new BigDecimal("7");

  static final String WKT_GEOM = XmlGeometryValue.sql("wkt", "srid");
  /** {@code get_feature_area} (ha, 4 dp). */
  static final String AREA = "ROUND(SDO_GEOM.SDO_AREA(%1$s, 0.0005) / 10000, 4)";
  /** {@code get_feature_perimeter} (m, 4 dp). */
  static final String PERIMETER = "ROUND(SDO_GEOM.SDO_LENGTH(%1$s, 0.0005), 4)";

  // C.2 / C.3
  static final String SITE_PLAN = XmlOpeningValidator.SITE_PLAN;
  static final String USER_DATA_COUNT = "SELECT COUNT('X') FROM the.results_electronic_submission"
      + " WHERE results_submission_id = :id";
  static final String INSERT_USER_DATA = "INSERT INTO the.results_electronic_submission (results_submission_id,"
      + " submission_timestamp, submitted_by, org_unit_no, client_number, client_locn_code, user_filename,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count) VALUES (:id, :ts, :user,"
      + " :org, :client, :locn, :file, :user, SYSDATE, :user, SYSDATE, 1)";

  // C.4
  static final String ORG_UNIT_EXISTS = "SELECT COUNT(*) FROM the.org_unit WHERE org_unit_no = :org";
  static final String GROSS_AREA_FROM_GEOMETRY = "SELECT ROUND(" + String.format(AREA, WKT_GEOM) + ", 1) FROM dual";
  static final String INSERT_OPENING = "INSERT INTO the.opening (opening_id, geo_district_no, admin_district_no,"
      + " org_unit_no, opening_number, opening_locn_name, open_category_code, licensee_opening_id, opening_status_code,"
      + " max_allow_permnt_access_pct, prev_age_class_code, prev_site_index, prev_site_index_source_code,"
      + " prev_height_class_code, prev_stocking_class_code, prev_stocking_status_code, prev_tree_spp1_code,"
      + " prev_tree_spp2_code, results_submission_id, mapsheet_grid, mapsheet_letter, mapsheet_square, mapsheet_quad,"
      + " mapsheet_sub_quad, approve_date, entry_timestamp, entry_userid, update_timestamp, update_userid,"
      + " revision_count) VALUES (:id, :district, :district, :district, :number, :locn, NVL(:category, 'FTML'),"
      + " :licensee, 'APP', NVL(:maxAccess, :defaultMaxAccess), :age, :siteIndex, :siteIndexSource, :height,"
      + " :stockingClass, :stockingStatus, NVL(:spp1, :spp2), NVL2(:spp1, :spp2, NULL), :submission, :grid, :letter,"
      + " :square, :quad, :subQuad, SYSDATE, SYSDATE, :user, SYSDATE, :user, 1)";
  static final String OPENING_STATUS_INTO = "SELECT opening_status_code FROM the.opening WHERE opening_id = :id";
  static final String OPENING_ROW = "SELECT * FROM the.opening WHERE opening_id = :id";
  static final String OPENING_ROW_LOCK = "SELECT * FROM the.opening WHERE opening_id = :id FOR UPDATE";
  /** Submitted values only ({@code NVL(temp, current)}), amendment_ind 'Y', optimistic lock on the accumulated rc. */
  static final String UPDATE_OPENING = "UPDATE the.opening SET open_category_code = NVL(:category, open_category_code),"
      + " amendment_ind = 'Y', opening_locn_name = NVL(:locn, opening_locn_name),"
      + " opening_number = NVL(:number, opening_number), licensee_opening_id = NVL(:licensee, licensee_opening_id),"
      + " results_submission_id = NVL(:submission, results_submission_id),"
      + " max_allow_permnt_access_pct = NVL(:maxAccess, max_allow_permnt_access_pct),"
      + " prev_age_class_code = NVL(:age, prev_age_class_code), prev_site_index = NVL(:siteIndex, prev_site_index),"
      + " prev_site_index_source_code = NVL(:siteIndexSource, prev_site_index_source_code),"
      + " prev_height_class_code = NVL(:height, prev_height_class_code),"
      + " prev_stocking_class_code = NVL(:stockingClass, prev_stocking_class_code),"
      + " prev_stocking_status_code = NVL(:stockingStatus, prev_stocking_status_code),"
      + " prev_tree_spp1_code = NVL(:spp1, prev_tree_spp1_code), prev_tree_spp2_code = NVL(:spp2, prev_tree_spp2_code),"
      + " mapsheet_grid = NVL(:grid, mapsheet_grid), mapsheet_letter = NVL(:letter, mapsheet_letter),"
      + " mapsheet_square = NVL(:square, mapsheet_square), mapsheet_quad = NVL(:quad, mapsheet_quad),"
      + " mapsheet_sub_quad = NVL(:subQuad, mapsheet_sub_quad), update_userid = :user, update_timestamp = SYSDATE,"
      + " revision_count = revision_count + 1 WHERE opening_id = :id AND revision_count = :rc";
  static final String CBOA_OF_OPENING_LOCK = "SELECT * FROM the.cut_block_open_admin WHERE opening_id = :id"
      + " ORDER BY cut_block_open_admin_id FOR UPDATE";
  static final String CBOA_ROW = "SELECT * FROM the.cut_block_open_admin WHERE cut_block_open_admin_id = :id";
  static final String CBOA_GROSS_AREA = "UPDATE the.cut_block_open_admin SET opening_gross_area = NVL(:area, 0),"
      + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE opening_id = :id";
  /** After create_amendment / RESULTS_GET_AMENDMENT_NUMBER: the submitter and TRUNC(SYSDATE) (PT#36542). */
  static final String AMENDMENT_SUBMITTED = "UPDATE the.opening_amendment_history SET submitted_by_userid = :user,"
      + " submitted_date = TRUNC(SYSDATE), update_userid = :user, update_timestamp = SYSDATE,"
      + " revision_count = revision_count + 1 WHERE opening_id = :id AND opening_amendment_number = :amd";
  static final String GEOMETRY_REVISION = "SELECT revision_count FROM the.opening_geometry WHERE opening_id = :id";
  static final String INSERT_GEOMETRY = "INSERT INTO the.opening_geometry (opening_id, geometry, feature_area,"
      + " feature_perimeter, capture_method_code, data_source_code, feature_class_skey, observation_date,"
      + " data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:id, " + WKT_GEOM + ", " + String.format(AREA, WKT_GEOM) + ", " + String.format(PERIMETER, WKT_GEOM)
      + ", :capture, :source, " + SKEY_OPENING + ", :observed, :comment, :user, SYSDATE, :user, SYSDATE, 1)";
  static final String GEOMETRY_CHANGES = "SELECT CASE WHEN og.geometry IS NULL OR SDO_GEOM.RELATE(og.geometry,"
      + " 'EQUAL', " + WKT_GEOM + ", 0.0005) = 'FALSE' THEN 'Y' ELSE 'N' END FROM the.opening_geometry og"
      + " WHERE og.opening_id = :id";
  static final String UPDATE_GEOMETRY = "UPDATE the.opening_geometry SET geometry = " + WKT_GEOM
      + ", feature_area = " + String.format(AREA, WKT_GEOM) + ", feature_perimeter = "
      + String.format(PERIMETER, WKT_GEOM) + ", capture_method_code = :capture, data_source_code = :source,"
      + " feature_class_skey = " + SKEY_OPENING + ", observation_date = :observed, data_quality_comment = :comment,"
      + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE opening_id = :id AND revision_count = :rc";
  /** {@code timber_cur} (PX:1792-1798): last row wins. */
  static final String HAULING_MARKS = "SELECT hax.timber_mark FROM the.harvesting_authority ha,"
      + " the.harvesting_hauling_xref hax WHERE ha.hva_skey = hax.hva_skey AND ha.forest_file_id = :licence"
      + " AND ha.cutting_permit_id = :cp";
  /** {@code private_mark_cur}: last row wins. */
  static final String PRIVATE_MARKS = "SELECT pmc.timber_mark FROM the.private_mark_certificate pmc"
      + " WHERE pmc.forest_file_id = :licence";
  /** {@code licence_cur}: last row wins. */
  static final String CUT_BLOCK_LICENCES = XmlOpeningValidator.CUT_BLOCK_LICENCES;
  static final String CBOA_COUNT_OF_OPENING = "SELECT COUNT('X') FROM the.cut_block_open_admin WHERE opening_id = :id";
  static final String CBOA_COUNT_OF_TENURE = "SELECT COUNT('X') FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :licence AND NVL(cutting_permit_id, ' ') = NVL(:cp, ' ')"
      + " AND NVL(timber_mark, ' ') = NVL(:mark, ' ') AND cut_block_id = :block";
  static final String CBOA_OF_TENURE_LOCK = "SELECT * FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :licence AND NVL(cutting_permit_id, ' ') = NVL(:cp, ' ')"
      + " AND NVL(timber_mark, ' ') = NVL(:mark, ' ') AND cut_block_id = :block"
      + " ORDER BY cut_block_open_admin_id FOR UPDATE";
  /** Claims the FTA row for the opening ({@code cboa.opening_gross_area} only when provided). */
  static final String CLAIM_TENURE = "UPDATE the.cut_block_open_admin cboa SET opening_id = :id,"
      + " opening_gross_area = NVL(:area, cboa.opening_gross_area), opening_prime_licence_ind = :prime,"
      + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE forest_file_id = :licence AND NVL(cutting_permit_id, ' ') = NVL(:cp, ' ')"
      + " AND NVL(timber_mark, ' ') = NVL(:mark, ' ') AND cut_block_id = :block";
  static final String SITE_PLAN_CATEGORY = XmlOpeningValidator.SITE_PLAN_CATEGORY;
  static final String NEXT_CBOA_ID = "SELECT the.cut_block_open_admin_seq.NEXTVAL FROM dual";
  /** The "empty" CBOA row (Alert 114896: prime 'Y'), with the tenure loop's last values. */
  static final String INSERT_CBOA = "INSERT INTO the.cut_block_open_admin (cut_block_open_admin_id, opening_id,"
      + " forest_file_id, cutting_permit_id, timber_mark, cut_block_id, opening_gross_area, opening_prime_licence_ind,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count) VALUES (:cboaId, :id,"
      + " :licence, :cp, :mark, :block, NVL(:area, 0), 'Y', :user, SYSDATE, :user, SYSDATE, 1)";

  // C.8
  static final String FC_GEOMETRY_FACTS = "SELECT COUNT(*) n, MIN(fcg.observation_date) observed"
      + " FROM the.forest_cover fc, the.forest_cover_geometry fcg"
      + " WHERE fc.opening_id = :id AND fcg.forest_cover_id = fc.forest_cover_id";
  static final String OPENING_GEOMETRY_PRESENT = "SELECT COUNT(*) FROM the.opening_geometry WHERE opening_id = :id"
      + " AND geometry IS NOT NULL";
  static final String INVALID_FC_GEOMETRIES = "SELECT COUNT(1) FROM the.forest_cover_geometry fcg"
      + " JOIN the.forest_cover fc ON fcg.forest_cover_id = fc.forest_cover_id WHERE fc.opening_id = :id"
      + " AND SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(fcg.geometry, 0.0005) <> 'TRUE'";
  /** The FC union ({@code generate_opening(FALSE, id)}). */
  static final String FC_UNION = "(SELECT SDO_AGGR_UNION(SDOAGGRTYPE(fcg.geometry, 0.0005)) geom"
      + " FROM the.forest_cover_geometry fcg JOIN the.forest_cover fc ON fcg.forest_cover_id = fc.forest_cover_id"
      + " WHERE fc.opening_id = :id)";
  /**
   * {@code clean_gaps(union, 50)}: the union with its interior rings under 50 m2 filled (the holes are the inner-ring-free
   * union minus the union, split into parts; the small ones are unioned back in), computed in the database.
   */
  static final String GENERATED = "(SELECT SDO_AGGR_UNION(SDOAGGRTYPE(x.geom, 0.0005)) geom FROM ("
      + "SELECT u.geom FROM " + FC_UNION + " u UNION ALL"
      + " SELECT VALUE(h) geom FROM (SELECT SDO_GEOM.SDO_DIFFERENCE(SDO_UTIL.REMOVE_INNER_RINGS(u.geom, 0.0005), u.geom,"
      + " 0.0005) g FROM " + FC_UNION + " u) d, TABLE(CASE WHEN d.g IS NULL THEN SDO_GEOMETRY_ARRAY()"
      + " ELSE SDO_UTIL.EXTRACT_ALL(d.g, 0) END) h WHERE SDO_GEOM.SDO_AREA(VALUE(h), 0.0005) < 50) x)";
  static final String INSERT_DERIVED_GEOMETRY = "INSERT INTO the.opening_geometry (opening_id, geometry,"
      + " feature_area, feature_perimeter, capture_method_code, data_source_code, feature_class_skey, observation_date,"
      + " data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " SELECT :id, g.geom, " + String.format(AREA, "g.geom") + ", " + String.format(PERIMETER, "g.geom")
      + ", NULL, NULL, " + SKEY_OPENING + ", :observed, NULL, :user, SYSDATE, :user, SYSDATE, 1 FROM " + GENERATED
      + " g WHERE g.geom IS NOT NULL";
  static final String UPDATE_DERIVED_GEOMETRY = "UPDATE the.opening_geometry SET (geometry, feature_area,"
      + " feature_perimeter) = (SELECT g.geom, " + String.format(AREA, "g.geom") + ", "
      + String.format(PERIMETER, "g.geom") + " FROM " + GENERATED + " g), capture_method_code = NULL,"
      + " data_source_code = NULL, feature_class_skey = " + SKEY_OPENING + ", observation_date = :observed,"
      + " data_quality_comment = NULL, update_userid = :user, update_timestamp = SYSDATE,"
      + " revision_count = revision_count + 1 WHERE opening_id = :id AND revision_count = :rc";

  // C.2 step 6
  static final String STEP_SIX_CBOA = "SELECT c.cut_block_open_admin_id, c.forest_file_id, c.cut_block_id,"
      + " c.cutting_permit_id raw_cutting_permit_id,"
      + " DECODE(c.cut_block_id, NULL, c.cutting_permit_id, NVL(c.cutting_permit_id, ' ')) cutting_permit_id,"
      + " c.timber_mark, c.opening_prime_licence_ind FROM the.cut_block_open_admin c WHERE c.opening_id = :id";

  // C.4b
  static final String NEXT_AMALGAMATION_ID = "SELECT the.oamalg_seq.NEXTVAL FROM dual";
  static final String INSERT_AMALGAMATION = "INSERT INTO the.opening_amalgamation (opening_amalgamation_id,"
      + " opening_id, xml_submission_ind, submitted_by_userid, submitted_date, entry_userid, entry_timestamp,"
      + " update_userid, update_timestamp, revision_count) VALUES (:oaId, :id, 'Y', :user, SYSDATE, :user, SYSDATE,"
      + " :user, SYSDATE, 1)";
  static final String INSERT_AMALGAMATED_OPENING = "INSERT INTO the.amalgamated_opening (opening_amalgamation_id,"
      + " opening_id, primary_opening_ind, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count) VALUES (:oaId, :id, :primary, :user, SYSDATE, :user, SYSDATE, 1)";
  /** Source openings: status only (no audit columns, no revision bump: legacy). */
  static final String SOURCE_TO_AMG = "UPDATE the.opening SET opening_status_code = 'AMG' WHERE opening_id = :id";
  static final String NEW_TO_AMG = "UPDATE the.opening SET opening_status_code = 'AMG', update_timestamp = SYSDATE,"
      + " update_userid = :user, revision_count = revision_count + 1 WHERE opening_id = :id";

  // C.2 steps 3-4
  static final String TOUCH_OPENING = "UPDATE the.opening SET opening_status_code = NVL(:status, opening_status_code),"
      + " update_timestamp = SYSDATE, update_userid = :user, revision_count = revision_count + 1"
      + " WHERE opening_id = :id";

  static final String PROCESS_OPENING = "RESULTS_PROCESS_XML.PROCESS_OPENING";
  static final String PROCESS_SUBMISSION = "RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final GeoAudit geoAudit;
  private final CboaMaintenance cboa;
  private final MilestoneRecalc milestones;
  private final Ssu310Service amendments;

  XmlOpeningWriter(NamedParameterJdbcTemplate jdbc, AuditService audit, GeoAudit geoAudit, CboaMaintenance cboa,
      MilestoneRecalc milestones, Ssu310Service amendments) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.geoAudit = geoAudit;
    this.cboa = cboa;
    this.milestones = milestones;
    this.amendments = amendments;
  }

  // ------------------------------------------------------------------------------ C.2 preamble + C.3

  /**
   * C.2 step 2 up to step 5: {@code get_opening_id}, the SUB status of a prescription amendment, then C.3 (once per
   * submission id). Returns false when step 6 is skipped (C.3 failed or the opening id is 0).
   */
  boolean preamble(XmlOpeningWork w, XmlOpeningState s) {
    boolean accumulated = s.input.definition() != null || s.input.hasItems();
    s.processOpeningId = accumulated && w.openingId != null ? w.openingId : 0;
    if ("A".equals(w.actionCode) && !isSitePlan(s.processOpeningId)) {
      w.openingStatusOverride = "SUB";
      w.openingUpdateInd = true;
    }
    processUserData(w, s);
    return !s.userDataFailed && s.processOpeningId != 0;
  }

  /** C.3 {@code process_user_data} (PX:326-428), skipped when the RESULTS_ELECTRONIC_SUBMISSION row exists. */
  void processUserData(XmlOpeningWork w, XmlOpeningState s) {
    XmlSubmissionContext ctx = w.submission();
    try {
      MapSqlParameterSource id = new MapSqlParameterSource("id", ctx.submissionId());
      if (count(USER_DATA_COUNT, id) != 0) return;
      jdbc.update(INSERT_USER_DATA, id
          .addValue("ts", ctx.submissionTimestamp() == null ? null : Timestamp.valueOf(ctx.submissionTimestamp()))
          .addValue("user", ctx.submittedBy())
          .addValue("org", ctx.adminDistrictNo())
          .addValue("client", blankToNull(ctx.clientNumber()))
          .addValue("locn", blankToNull(ctx.clientLocnCode()))
          .addValue("file", ctx.userFilename()));
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      s.userDataFailed = true;
      w.add(XmlOpeningMessages.proText(
          XmlOpeningFailures.others(e, ", ", "RESULTS_PROCESS_XML.PROCESS_USER_DATA procedure")));
    }
  }

  // ------------------------------------------------------------------------------ C.4 process_opening

  /**
   * C.4 for the accumulated opening row; {@code processStandards} is the {@code process_standards} call at the end
   * of the loop body, skipped (like the rest of the body) when a handler fired.
   */
  void processOpening(XmlOpeningWork w, XmlOpeningState s, Runnable processStandards) {
    OpeningTemp t = s.opening;
    if (t == null) return; // no OpeningDefinition: the cursor is empty, standards are not posted
    String table = "RESULTS_ACCUMU_OPENING_TEMP";
    try {
      // opening_cur inner-joins ORG_UNIT: an unknown district skips the row silently.
      if (count(ORG_UNIT_EXISTS, new MapSqlParameterSource("org", t.adminDistrictNo)) == 0) return;
      long id = t.openingId;
      BigDecimal grossArea = t.openingGrossArea;
      if (grossArea == null && s.geometry != null) {
        grossArea = jdbc.queryForObject(GROSS_AREA_FROM_GEOMETRY, geom(s.geometry), BigDecimal.class);
      }
      boolean newOpening = "I".equals(t.actionCode) || "O".equals(t.actionCode);
      audit.startEvent(AuditEventRequest.forOpening(id, "ES",
              "Opening ID " + id + (newOpening ? " created" : " updated"), t.submittedBy)
          .withXmlSubmission(t.resultsSubmissionId, "Y"));
      AuditContext paused = null;
      if (newOpening) {
        paused = audit.preserve();
        audit.stop(); // "Don't audit all of the details for a new Opening"
      }
      boolean spatialOnly = XmlOpeningValidator.openingSpatialOnly(w, s);
      if (!spatialOnly) {
        if (newOpening) {
          table = "OPENING";
          jdbc.update(INSERT_OPENING, openingParams(t).addValue("defaultMaxAccess", DEFAULT_MAX_PERM_ACCESS));
          audit.recover(paused);
        } else if ("U".equals(t.actionCode) || "A".equals(t.actionCode) || "V".equals(t.actionCode)
            || "M".equals(t.actionCode)) {
          // SELECT INTO with l_table_name still RESULTS_ACCUMU_OPENING_TEMP (kept in the NDF text).
          List<String> st = jdbc.queryForList(OPENING_STATUS_INTO, new MapSqlParameterSource("id", id), String.class);
          if (st.isEmpty()) throw new EmptyResultDataAccessException(1);
          String status = st.get(0);
          table = "OPENING";
          Map<String, Object> before = first(jdbc.queryForList(OPENING_ROW_LOCK, new MapSqlParameterSource("id", id)));
          int n = jdbc.update(UPDATE_OPENING, openingParams(t).addValue("rc", t.revisionCount));
          if (n < 1) {
            w.add(XmlOpeningMessages.proText(XmlOpeningFailures.modified(table)));
            return;
          }
          audit.record("OPENING", "U", before, first(jdbc.queryForList(OPENING_ROW, new MapSqlParameterSource("id", id))));
          if (grossArea != null) {
            table = "CUT_BLOCK_OPEN_ADMIN";
            updateCboaGrossArea(id, grossArea, t.submittedBy);
          }
          if ("A".equals(t.actionCode) && !isSitePlan(id)) {
            table = "OPENING_AMENDMENT_HISTORY";
            Integer amd;
            if ("APP".equals(status)) {
              // create_amendment(..., p_esf_submission TRUE): AMD + SUB events, *_AMD copies, status AMD.
              amd = amendments.createAmendment(id, t.submittedBy, true);
              audit.stop();
            } else {
              amd = amendments.currentAmendmentNumber(id);
            }
            jdbc.update(AMENDMENT_SUBMITTED, new MapSqlParameterSource("id", id).addValue("amd", amd)
                .addValue("user", t.submittedBy));
          }
        }
      }

      if ("Y".equals(t.spatialPresentInd) && s.geometry != null) {
        table = "OPENING_GEOMETRY";
        if (!writeGeometry(w, t, s.geometry)) return;
      }

      if (!spatialOnly) {
        table = "RESULTS_ACCUMU_TENURE_TEMP";
        String[] lastKeys = {null, null, null, null};
        for (TenureTemp tr : XmlOpeningValidator.sorted(s.tenures)) {
          String licence = tr.forestFileId();
          String cp = tr.cuttingPermitId() == null ? " " : tr.cuttingPermitId();
          String mark = tr.timberMark();
          String block = tr.cutBlockId();
          if (mark == null) {
            table = "HARVESTING_HAULING_XREF";
            mark = XmlOpeningAccumulator.last(jdbc.queryForList(HAULING_MARKS,
                new MapSqlParameterSource("licence", licence).addValue("cp", cp), String.class));
          }
          if (mark == null) {
            table = "PRIVATE_MARK_CERTIFICATE";
            mark = XmlOpeningAccumulator.last(jdbc.queryForList(PRIVATE_MARKS,
                new MapSqlParameterSource("licence", licence), String.class));
          }
          if (licence == null) {
            table = "CUT_BLOCK";
            List<Map<String, Object>> l = jdbc.queryForList(CUT_BLOCK_LICENCES,
                new MapSqlParameterSource("mark", mark).addValue("block", block));
            if (!l.isEmpty()) {
              Map<String, Object> r = l.get(l.size() - 1);
              licence = (String) r.get("FOREST_FILE_ID");
              cp = r.get("CUTTING_PERMIT_ID") == null ? " " : (String) r.get("CUTTING_PERMIT_ID");
            }
          }
          lastKeys = new String[] {licence, cp, mark, block};
          MapSqlParameterSource k = new MapSqlParameterSource("licence", licence).addValue("cp", cp)
              .addValue("mark", mark).addValue("block", block);
          int tenureCount = count(CBOA_COUNT_OF_OPENING, new MapSqlParameterSource("id", tr.openingId()));
          if (tenureCount == 0) tenureCount = count(CBOA_COUNT_OF_TENURE, k);
          if (tenureCount > 0 && (tr.primeLicenceInd() != null || grossArea != null)) {
            table = "CUT_BLOCK_OPEN_ADMIN";
            List<Map<String, Object>> before = jdbc.queryForList(CBOA_OF_TENURE_LOCK, k);
            int n = jdbc.update(CLAIM_TENURE, k.addValue("id", tr.openingId()).addValue("area", grossArea)
                .addValue("prime", tr.primeLicenceInd()).addValue("user", tr.submittedBy()));
            if (n < 1) {
              w.add(XmlOpeningMessages.proText(XmlOpeningFailures.modified(table)));
              return;
            }
            recordCboaUpdates(before);
          }
        }
        if (count(CBOA_COUNT_OF_OPENING, new MapSqlParameterSource("id", id)) == 0) {
          int sitePlan = t.openCategoryCode == null ? 0
              : count(SITE_PLAN_CATEGORY, new MapSqlParameterSource("code", t.openCategoryCode));
          if (sitePlan == 0 || "O".equals(t.actionCode)) {
            table = "CUT_BLOCK_OPEN_ADMIN";
            Long cboaId = jdbc.queryForObject(NEXT_CBOA_ID, new MapSqlParameterSource(), Long.class);
            jdbc.update(INSERT_CBOA, new MapSqlParameterSource("cboaId", cboaId).addValue("id", id)
                .addValue("licence", lastKeys[0]).addValue("cp", lastKeys[1]).addValue("mark", lastKeys[2])
                .addValue("block", lastKeys[3]).addValue("area", grossArea).addValue("user", t.submittedBy));
            audit.record("CUT_BLOCK_OPEN_ADMIN", "I", null,
                first(jdbc.queryForList(CBOA_ROW, new MapSqlParameterSource("id", cboaId))));
          }
        }
      }
    } catch (BusinessRuleException e) {
      // A record-modified from a shared port (create_amendment): the legacy modified_record text.
      w.add(XmlOpeningMessages.proText(XmlOpeningFailures.modified(table)));
      return;
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.proText(XmlOpeningFailures.processHandler(e, table, PROCESS_OPENING)));
      return;
    }
    processStandards.run();
  }

  private MapSqlParameterSource openingParams(OpeningTemp t) {
    return new MapSqlParameterSource("id", t.openingId)
        .addValue("district", t.adminDistrictNo)
        .addValue("number", t.openingNumber)
        .addValue("locn", t.openingLocnName)
        .addValue("category", t.openCategoryCode)
        .addValue("licensee", t.licenseeOpeningId)
        .addValue("maxAccess", t.maxAllowPermAccessPct)
        .addValue("age", t.prevAgeClassCode)
        .addValue("siteIndex", t.prevSiteIndex)
        .addValue("siteIndexSource", t.prevSiteIndexSourceCode)
        .addValue("height", t.prevHeightClassCode)
        .addValue("stockingClass", t.prevStockingClassCode)
        .addValue("stockingStatus", t.prevStockingStatusCode)
        .addValue("spp1", t.prevTreeSpp1Code)
        .addValue("spp2", t.prevTreeSpp2Code)
        .addValue("submission", t.resultsSubmissionId)
        .addValue("grid", t.mapsheetGrid)
        .addValue("letter", t.mapsheetLetter)
        .addValue("square", t.mapsheetSquare)
        .addValue("quad", t.mapsheetQuad)
        .addValue("subQuad", t.mapsheetSubQuad)
        .addValue("user", t.submittedBy);
  }

  /** Every CBOA row of the opening gets the gross area (PX:1969-1978). */
  private void updateCboaGrossArea(long id, BigDecimal area, String user) {
    List<Map<String, Object>> before = jdbc.queryForList(CBOA_OF_OPENING_LOCK, new MapSqlParameterSource("id", id));
    jdbc.update(CBOA_GROSS_AREA, new MapSqlParameterSource("id", id).addValue("area", area).addValue("user", user));
    recordCboaUpdates(before);
  }

  private void recordCboaUpdates(List<Map<String, Object>> before) {
    for (Map<String, Object> b : before) {
      Object cboaId = b.get("CUT_BLOCK_OPEN_ADMIN_ID");
      audit.record("CUT_BLOCK_OPEN_ADMIN", "U", b,
          first(jdbc.queryForList(CBOA_ROW, new MapSqlParameterSource("id", cboaId))));
    }
  }

  /**
   * {@code results_opening_geometry.init / add / change} with the submitted geometry (PX:2027-2053), audited as
   * {@code RESULTS_OG_AR_IUD_TRG}. A 0-row change was silently ignored by legacy (its error flag was never read):
   * fixed here as "record modified" (R7).
   */
  private boolean writeGeometry(XmlOpeningWork w, OpeningTemp t, XmlGeometryValue g) {
    long id = t.openingId;
    Long rc = XmlOpeningAccumulator.last(jdbc.queryForList(GEOMETRY_REVISION, new MapSqlParameterSource("id", id),
        Long.class));
    MapSqlParameterSource p = geom(g).addValue("id", id).addValue("capture", t.captureMethodCode)
        .addValue("source", t.dataSourceCode)
        .addValue("observed", t.observationDate == null ? null : java.sql.Date.valueOf(t.observationDate))
        .addValue("comment", t.dataQualityComment).addValue("user", t.submittedBy);
    if (rc == null) {
      jdbc.update(INSERT_GEOMETRY, p);
      geoAudit.inserted(GeoTable.OPENING_GEOMETRY, id);
      return true;
    }
    Map<String, Object> before = geoAudit.attributes(GeoTable.OPENING_GEOMETRY, id);
    boolean changed = "Y".equals(XmlOpeningAccumulator.last(jdbc.queryForList(GEOMETRY_CHANGES, p, String.class)));
    if (jdbc.update(UPDATE_GEOMETRY, p.addValue("rc", rc)) != 1) {
      w.add(XmlOpeningMessages.proText(XmlOpeningFailures.modified("OPENING_GEOMETRY")));
      return false;
    }
    geoAudit.updated(GeoTable.OPENING_GEOMETRY, id, before, geoAudit.attributes(GeoTable.OPENING_GEOMETRY, id),
        changed);
    return true;
  }

  // ------------------------------------------------------------------------------ C.8

  /**
   * C.8 {@code derive_opening_geometry} (PX:1632-1699): with an accumulated opening row, FC geometry, no opening
   * geometry and none submitted, the dissolved FC polygons become the opening geometry. An invalid FC geometry
   * raised -20100 into {@code process_xml_submission}'s OTHERS handler, which ended the whole run.
   */
  void deriveOpeningGeometry(XmlOpeningWork w, XmlOpeningState s) {
    OpeningTemp t = s.opening;
    if (t == null) return;
    long id = s.processOpeningId;
    try {
      MapSqlParameterSource p = new MapSqlParameterSource("id", id);
      Map<String, Object> fc = jdbc.queryForList(FC_GEOMETRY_FACTS, p).get(0);
      if (((Number) fc.get("N")).longValue() == 0) return;
      if (count(OPENING_GEOMETRY_PRESENT, p) > 0 || !"N".equals(t.spatialPresentInd)) return;
      if (count(INVALID_FC_GEOMETRIES, p) > 0) {
        s.aborted = true;
        w.add(XmlOpeningMessages.proText("An -20100, ORA-20100: GENERATE_OPENING : Invalid Geometry(s) error has"
            + " occurred in " + PROCESS_SUBMISSION + " package/procedure"));
        return;
      }
      Object observed = fc.get("OBSERVED");
      p.addValue("observed", observed).addValue("user", t.submittedBy);
      Long rc = XmlOpeningAccumulator.last(jdbc.queryForList(GEOMETRY_REVISION, p, Long.class));
      if (rc == null) {
        if (jdbc.update(INSERT_DERIVED_GEOMETRY, p) > 0) geoAudit.inserted(GeoTable.OPENING_GEOMETRY, id);
      } else {
        Map<String, Object> before = geoAudit.attributes(GeoTable.OPENING_GEOMETRY, id);
        if (jdbc.update(UPDATE_DERIVED_GEOMETRY, p.addValue("rc", rc)) == 1) {
          geoAudit.updated(GeoTable.OPENING_GEOMETRY, id, before, geoAudit.attributes(GeoTable.OPENING_GEOMETRY, id),
              true);
        }
      }
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      s.aborted = true;
      w.add(XmlOpeningMessages.proText(submissionHandler(e)));
    }
  }

  // ------------------------------------------------------------------------------ C.2 step 6 tail

  /**
   * The CBOA mainline loop (PX:4309-4333) and {@code update_opening_milestones(opening, user, 'Y')}
   * (PX:4337-4347). Their error strings are reported through {@code insert_errors(..., 'Called Package
   * RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.')} and do not stop the run; the milestone one blocks the touch.
   */
  void cutBlocksAndMilestoneDates(XmlOpeningWork w, XmlOpeningState s) {
    long id = s.processOpeningId;
    UserContext user = XmlOpeningState.writer(w.submission());
    w.openingUpdateInd = true;
    for (Map<String, Object> c : jdbc.queryForList(STEP_SIX_CBOA, new MapSqlParameterSource("id", id))) {
      String ff = (String) c.get("FOREST_FILE_ID");
      String cb = (String) c.get("CUT_BLOCK_ID");
      String rawCp = (String) c.get("RAW_CUTTING_PERMIT_ID");
      String cp = (String) c.get("CUTTING_PERMIT_ID");
      String tm = (String) c.get("TIMBER_MARK");
      String cPrime = (String) c.get("OPENING_PRIME_LICENCE_IND");
      Long cboaId = XmlOpeningAccumulator.toLong(c.get("CUT_BLOCK_OPEN_ADMIN_ID"));
      List<TenureTemp> matches = s.tenures.stream().filter(t -> t.openingId() == id && ff != null
          && ff.equals(t.forestFileId()) && cb != null && cb.equals(t.cutBlockId()) && rawCp != null
          && rawCp.equals(t.cuttingPermitId()) && tm != null && tm.equals(t.timberMark())).toList();
      List<String> newPrimes = matches.isEmpty() ? java.util.Collections.singletonList(cPrime)
          : matches.stream().map(t -> t.primeLicenceInd() != null ? t.primeLicenceInd() : cPrime).toList();
      for (String newPrime : newPrimes) {
        String change = Objects.toString(cPrime, "") + Objects.toString(newPrime, "");
        char oldInd = change.length() > 0 ? change.charAt(0) : ' ';
        char newInd = change.length() > 1 ? change.charAt(1) : ' ';
        try {
          cboa.rollUpPrimeChange(id, new CboaDao.CboaKey(cboaId, ff, cp, cb, tm, null), oldInd, newInd, user);
        } catch (BusinessRuleException e) {
          e.getViolations().forEach(v -> w.add(XmlOpeningMessages.calledPackage(v)));
        } catch (RuntimeException e) {
          if (XmlOpeningFailures.recoverable(e)) throw e;
          w.add(packageError(e, "RESULTS_CUT_BLOCK_OPEN_ADMIN,MAINLINE"));
        }
      }
    }
    s.stepSixError = null;
    try {
      milestones.updateOpeningMilestones(id, user);
    } catch (BusinessRuleException e) {
      e.getViolations().forEach(v -> w.add(XmlOpeningMessages.calledPackage(v)));
      s.stepSixError = e.getMessage() == null ? "error" : e.getMessage();
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(packageError(e, "RESULTS_MILESTONES,UPDATE_OPENING_MILESTONES"));
      s.stepSixError = XmlOpeningFailures.sqlErrm(e);
    }
  }

  /** The error string a called package's handler returned ({@code record.toomany / record.invalid / unexpected}). */
  private static ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage packageError(RuntimeException e, String where) {
    String key;
    if (e instanceof EmptyResultDataAccessException) {
      key = "results.web.usr.database.record.invalid:" + where + ",CUT_BLOCK_OPEN_ADMIN";
    } else if (e instanceof IncorrectResultSizeDataAccessException) {
      key = "results.web.usr.database.record.toomany:" + where + ",CUT_BLOCK_OPEN_ADMIN,-1422";
    } else {
      key = "results.web.usr.database.unexpected:" + where + "," + XmlOpeningFailures.sqlCode(e) + ","
          + XmlOpeningFailures.sqlErrm(e);
    }
    return ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage.key(
        ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage.Kind.PROCESSING, key, XmlOpeningMessages.STEP_SIX_PACKAGE);
  }

  // ------------------------------------------------------------------------------ C.4b

  /** C.4b {@code process_amalg} (PX:2229-2307): only for an amalgamation (else NO_DATA_FOUND, silently skipped). */
  void processAmalgamation(XmlOpeningWork w, XmlOpeningState s) {
    OpeningTemp t = s.opening;
    if (t == null || !"O".equals(t.actionCode)) return;
    long id = s.processOpeningId;
    String user = w.submission().submittedBy();
    try {
      Long oaId = jdbc.queryForObject(NEXT_AMALGAMATION_ID, new MapSqlParameterSource(), Long.class);
      jdbc.update(INSERT_AMALGAMATION, new MapSqlParameterSource("oaId", oaId).addValue("id", id)
          .addValue("user", user));
      for (AmalgTemp a : s.amalgs) {
        jdbc.update(INSERT_AMALGAMATED_OPENING, new MapSqlParameterSource("oaId", oaId).addValue("id", a.openingId())
            .addValue("primary", a.primaryOpeningInd()).addValue("user", user));
      }
      for (AmalgTemp a : s.amalgs) {
        if (a.openingId() == null) continue;
        Map<String, Object> before = first(jdbc.queryForList(OPENING_ROW_LOCK,
            new MapSqlParameterSource("id", a.openingId())));
        int n = jdbc.update(SOURCE_TO_AMG, new MapSqlParameterSource("id", a.openingId()));
        if (n > 0 && before != null) {
          audit.record("OPENING", "U", before,
              first(jdbc.queryForList(OPENING_ROW, new MapSqlParameterSource("id", a.openingId()))));
        }
      }
      Map<String, Object> before = first(jdbc.queryForList(OPENING_ROW_LOCK, new MapSqlParameterSource("id", id)));
      int n = jdbc.update(NEW_TO_AMG, new MapSqlParameterSource("id", id).addValue("user", user));
      if (n > 0 && before != null) {
        audit.record("OPENING", "U", before, first(jdbc.queryForList(OPENING_ROW, new MapSqlParameterSource("id", id))));
      }
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.proText(
          XmlOpeningFailures.others(e, ", ", "RESULTS_PROCESS_XML.PROCESS_AMALG package/procedure")));
    }
  }

  // ------------------------------------------------------------------------------ C.2 steps 3-4

  /**
   * The opening touch (PX:4361-4371): status {@code NVL(v_opening_status_code, status)} (SUB for a prescription
   * amendment), submitter, +1. Then the empty-submission check (PX:4375-4378): error 316 when no disturbance /
   * activity, no non-spatial-only forest cover and no milestone was processed and there is no opening action code.
   */
  void finish(XmlOpeningWork w, XmlOpeningState s) {
    try {
      if (s.aborted) return; // the handler of process_xml_submission skipped the touch and the 316 check
      if (w.openingUpdateInd && s.processOpeningId != 0 && s.stepSixError == null) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", s.processOpeningId)
            .addValue("status", w.openingStatusOverride).addValue("user", w.submission().submittedBy());
        Map<String, Object> before = first(jdbc.queryForList(OPENING_ROW_LOCK, p));
        int n = jdbc.update(TOUCH_OPENING, p);
        if (n > 0 && before != null) audit.record("OPENING", "U", before, first(jdbc.queryForList(OPENING_ROW, p)));
      }
      if (!w.processedSilvOrDisturbance && !w.processedForestCover && !w.processedMilestone && w.actionCode == null) {
        w.add(XmlOpeningMessages.pro(316, " Action code is required"));
      }
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.proText(submissionHandler(e)));
    } finally {
      audit.stop(); // results_globals.reset_all; set_auditing_enabled_ind('N')
    }
  }

  // ------------------------------------------------------------------------------ helpers

  /**
   * The two handlers of {@code process_xml_submission} (PX:4385-4393); {@code l_table_name} was last set to
   * RESULTS_XML_SUBMISSION_TEMP before step 6.
   */
  static String submissionHandler(RuntimeException e) {
    if (e instanceof EmptyResultDataAccessException) {
      return "No Records Found on table RESULTS_XML_SUBMISSION_TEMP in " + PROCESS_SUBMISSION + " package/procedure";
    }
    return XmlOpeningFailures.others(e, ", ", PROCESS_SUBMISSION + " package/procedure");
  }

  boolean isSitePlan(long openingId) {
    List<Map<String, Object>> r = jdbc.queryForList(SITE_PLAN, new MapSqlParameterSource("id", openingId));
    if (r.isEmpty()) return false;
    Number su = (Number) r.get(0).get("SU_COUNT");
    Number regime = (Number) r.get(0).get("REGIME_COUNT");
    return su != null && regime != null && su.longValue() > 0 && regime.longValue() > 0;
  }

  private static MapSqlParameterSource geom(XmlGeometryValue g) {
    return new MapSqlParameterSource("wkt", g.wkt()).addValue("srid", g.srid());
  }

  private int count(String sql, MapSqlParameterSource p) {
    Integer n = jdbc.queryForObject(sql, p, Integer.class);
    return n == null ? 0 : n;
  }

  private static Map<String, Object> first(List<Map<String, Object>> rows) {
    return rows == null || rows.isEmpty() ? null : rows.get(0);
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s;
  }
}
