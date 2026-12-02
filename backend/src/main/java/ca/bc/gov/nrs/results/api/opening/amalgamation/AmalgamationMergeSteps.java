package ca.bc.gov.nrs.results.api.opening.amalgamation;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The private steps of {@code RESULTS_OPENING_AMALGAMATION} shared by the online approval ({@code MERGE}) and the
 * ESF approval ({@code APPROVE_XML_SUBMISSION}): {@code MERGE_TENURE}, {@code MERGE_ACTIVITIES},
 * {@code MERGE_LAND_STATUS}, {@code MERGE_AUDIT_AND_AMENDMENTS} and the two audit-description builders (nr-mof-db
 * {@code PACKAGE_BODIES/V202610091457.32__RESULTS_OPENING_AMALGAMATION.sql} 1-151, 443-936;
 * docs/legacy/plsql-catalog.md "RESULTS_OPENING_AMALGAMATION").
 *
 * <p>"Children" are the {@code AMALGAMATED_OPENING} rows of the new opening's {@code OPENING_AMALGAMATION}. Legacy
 * ran these steps with trigger auditing off ({@code SET_AUDITING_ENABLED_IND('N')}); the callers stop the
 * {@link AuditService} first, so the {@link AuditService#record} calls made by the shared ports are no-ops, as the
 * triggers were.
 *
 * <p>Register R7: every {@code SQL%ROWCOUNT != 1 -> record.modified2} legacy appended (and the Java layer then rolled
 * back) throws here.
 */
@Component
public class AmalgamationMergeSteps {

  /** The children of the amalgamation whose new opening is {@code :newId}. */
  static final String CHILDREN = "SELECT ao.opening_id FROM the.amalgamated_opening ao, the.opening_amalgamation oa"
      + " WHERE ao.opening_amalgamation_id = oa.opening_amalgamation_id AND oa.opening_id = :newId";

  // ── audit descriptions (package body 1-151) ───────────────────────────
  /** {@code AMALG_AUDIT_DESCRIPTION}: one child, its prime tenure (inner join: no prime row is NO_DATA_FOUND). */
  static final String AMALG_DESCRIPTION = "SELECT o.opening_id, o.mapsheet_grid, o.mapsheet_letter, o.mapsheet_square,"
      + " o.mapsheet_quad, o.mapsheet_sub_quad, o.opening_number, org.org_unit_code, ffc.client_number,"
      + " ffc.client_locn_code, cboa.forest_file_id, cboa.cutting_permit_id, cboa.timber_mark, cboa.cut_block_id"
      + " FROM the.opening o, the.cut_block_open_admin cboa, the.forest_file_client ffc, the.org_unit org"
      + " WHERE o.opening_id = :id AND org.org_unit_no = o.admin_district_no AND o.opening_id = cboa.opening_id"
      + " AND cboa.opening_prime_licence_ind = 'Y' AND cboa.forest_file_id = ffc.forest_file_id (+)"
      + " AND ffc.forest_file_client_type_code (+) = 'A'";
  /**
   * {@code AUDIT_DESCRIPTION}'s cursor (tenure outer-joined). Legacy had no ORDER BY (undefined order); ordered by
   * opening id here.
   */
  static final String AUDIT_DESCRIPTION = "SELECT o.opening_id, o.mapsheet_grid, o.mapsheet_letter, o.mapsheet_square,"
      + " o.mapsheet_quad, o.mapsheet_sub_quad, o.opening_number, org.org_unit_code, ffc.client_number,"
      + " ffc.client_locn_code, cboa.forest_file_id, cboa.cutting_permit_id, cboa.timber_mark, cboa.cut_block_id"
      + " FROM the.opening_amalgamation oa, the.opening o, the.cut_block_open_admin cboa, the.forest_file_client ffc,"
      + " the.org_unit org, the.amalgamated_opening ao"
      + " WHERE oa.opening_id = :newId AND oa.opening_amalgamation_id = ao.opening_amalgamation_id"
      + " AND o.opening_id = ao.opening_id AND org.org_unit_no = o.admin_district_no"
      + " AND o.opening_id = cboa.opening_id(+) AND cboa.opening_prime_licence_ind(+) = 'Y'"
      + " AND cboa.forest_file_id = ffc.forest_file_id (+) AND ffc.forest_file_client_type_code (+) = 'A'"
      + " ORDER BY o.opening_id";

  // ── MERGE_TENURE (822-936) ─────────────────────────────────────────────
  static final String PRIMARY_CBOA = "SELECT cut_block_open_admin_id FROM the.cut_block_open_admin"
      + " WHERE opening_id = :primary AND opening_prime_licence_ind = 'Y'";
  /** {@code curr_cboa_ids}: Oracle's {@code ORDER BY 2 DESC} (NULLs first). */
  static final String LARGEST_CBOA = "SELECT cut_block_open_admin_id FROM the.cut_block_open_admin"
      + " WHERE opening_id IN (" + CHILDREN + ") ORDER BY disturbance_gross_area DESC";
  static final String GROSS_ONLINE = "SELECT SUM(opening_gross_area) FROM the.cut_block_open_admin"
      + " WHERE opening_id IN (" + CHILDREN + ") AND opening_prime_licence_ind = 'Y'";
  static final String GROSS_ESF = "SELECT SUM(NVL(opening_gross_area, 0)) FROM the.cut_block_open_admin"
      + " WHERE opening_id = :newId";
  static final String DELETE_NEW_CBOA = "DELETE FROM the.cut_block_open_admin WHERE opening_id = :newId";
  /** {@code curr_opening_ids}: primary first. */
  static final String CHILDREN_PRIMARY_FIRST = "SELECT o.opening_id, o.revision_count"
      + " FROM the.opening o, the.opening_amalgamation oa, the.amalgamated_opening ao"
      + " WHERE oa.opening_id = :newId AND oa.opening_amalgamation_id = ao.opening_amalgamation_id"
      + " AND ao.opening_id = o.opening_id ORDER BY ao.primary_opening_ind DESC, o.opening_id";
  static final String MOVE_CBOA = "UPDATE the.cut_block_open_admin SET opening_id = :newId,"
      + " opening_prime_licence_ind = DECODE(cut_block_open_admin_id, :primaryCboa, 'Y', 'N'),"
      + " update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
      + " WHERE opening_id = :child";

  // ── MERGE_ACTIVITIES (443-526) ─────────────────────────────────────────
  static final String MAX_SEQ = "SELECT MAX(activity_tu_seq_no) FROM the.activity_treatment_unit"
      + " WHERE opening_id = :newId";
  /** {@code cur_atu}: primary's activities first. */
  static final String CHILD_ATUS = "SELECT activity_treatment_unit_id, opening_id, silv_base_code,"
      + " cut_block_open_admin_id, revision_count FROM the.activity_treatment_unit"
      + " WHERE opening_id IN (" + CHILDREN + ")"
      + " ORDER BY DECODE(opening_id, :primary, 1, 2), opening_id, activity_tu_seq_no";
  static final String CHILD_PRIME_CBOA = "SELECT cut_block_open_admin_id FROM the.cut_block_open_admin"
      + " WHERE opening_id = :child AND opening_prime_licence_ind = 'Y'";

  // ── MERGE_LAND_STATUS (530-679) ────────────────────────────────────────
  static final String MAX_NEW_LAND_STATUS = "SELECT TRUNC(MAX(opening_land_status_date))"
      + " FROM the.opening_land_status WHERE opening_id = :newId";
  private static final String AREA_COLUMNS[] = {"np_unn_area", "np_nat_area", "np_for_area", "nsr_npl_area",
      "nsr_nat_area", "nsr_pl_area", "sr_art_area", "sr_nat_area", "mat_area", "fg_norm_area", "nc_br_area"};
  /**
   * The INSERT ... SELECT, verbatim: one row per distinct child status date before the new opening's latest
   * ({@code Pkg_Sil_Date_Conversion.CONVERT_TO_CHAR_TRUNC_TIME}, i.e. per distinct date-time), each area the sum
   * over children of their latest row at or before that date. {@code :maxDate} is NULL for SYSDATE.
   */
  static final String INSERT_LAND_STATUS = buildLandStatusInsert();
  static final String FCMI_KEYS = "SELECT RAWTOHEX(forest_cover_map_image_guid) FROM the.forest_cover_map_image"
      + " WHERE opening_id IN (" + CHILDREN + ")";
  static final String DELETE_FCMI = "DELETE FROM the.forest_cover_map_image WHERE opening_id IN (" + CHILDREN + ")";
  static final String DELETE_CHILD_LAND_STATUS = "DELETE FROM the.opening_land_status"
      + " WHERE opening_id IN (" + CHILDREN + ")";

  // ── MERGE_AUDIT_AND_AMENDMENTS (682-815) ───────────────────────────────
  static final String AMENDMENTS = "SELECT opening_id, opening_amendment_number, DENSE_RANK() OVER"
      + " (PARTITION BY opening_id ORDER BY opening_id, opening_amendment_number) rank_amends"
      + " FROM the.opening_amendment_history WHERE opening_id IN (" + CHILDREN + ")"
      + " ORDER BY DECODE(opening_id, :primary, 1, 2), opening_id, opening_amendment_number";
  static final String COPY_AMENDMENT = "INSERT INTO the.opening_amendment_history (opening_id,"
      + " opening_amendment_number, amendment_userid, amendment_date, submitted_by_userid, submitted_date,"
      + " app_ent_by_userid, approve_date, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count) SELECT :newId, :newNo, amendment_userid, amendment_date, submitted_by_userid,"
      + " submitted_date, app_ent_by_userid, approve_date, entry_userid, entry_timestamp, update_userid,"
      + " update_timestamp, revision_count FROM the.opening_amendment_history"
      + " WHERE opening_id = :child AND opening_amendment_number = :oldNo";
  static final String MOVE_RELIEF = "UPDATE the.silv_relief_application SET amendment_opening_id = :newId,"
      + " opening_amendment_number = :newNo WHERE amendment_opening_id = :child"
      + " AND opening_amendment_number = :oldNo";
  private static final String SEH_OF_AMENDMENT = "SELECT stocking_event_history_id FROM the.stocking_event_history"
      + " WHERE opening_id = :child AND opening_amendment_number = :oldNo";
  static final String MOVE_SSU_ARCHIVE = "UPDATE the.stocking_standard_unit_archive SET opening_id = :newId"
      + " WHERE opening_id = :child AND stocking_event_history_id IN (" + SEH_OF_AMENDMENT + ")";
  static final String MOVE_SE_ARCHIVE = "UPDATE the.stocking_ecology_archive SET opening_id = :newId"
      + " WHERE opening_id = :child AND stocking_event_history_id IN (" + SEH_OF_AMENDMENT + ")";
  static final String MOVE_SL_ARCHIVE = "UPDATE the.stocking_layer_archive SET opening_id = :newId"
      + " WHERE opening_id = :child AND stocking_event_history_id IN (" + SEH_OF_AMENDMENT + ")";
  /** Every SEH row of the child, not only this amendment's (legacy defect kept, see the class report). */
  static final String MOVE_SEH = "UPDATE the.stocking_event_history SET opening_id = :newId,"
      + " opening_amendment_id = :newId, opening_amendment_number = :newNo WHERE opening_id = :child";
  static final String DELETE_OLD_AMENDMENT = "DELETE FROM the.opening_amendment_history"
      + " WHERE opening_id = :child AND opening_amendment_number = :oldNo";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final AtuReader atus;
  private final AtuStore atuStore;
  private final CboaMaintenance cboa;

  public AmalgamationMergeSteps(NamedParameterJdbcTemplate jdbc, AuditService audit, AtuReader atus,
      AtuStore atuStore, CboaMaintenance cboa) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.atus = atus;
    this.atuStore = atuStore;
    this.cboa = cboa;
  }

  /** One child of the amalgamation and its revision. */
  public record Child(long openingId, long revisionCount) {}

  /** The children, primary first ({@code curr_opening_ids}). */
  public List<Child> childrenPrimaryFirst(long newOpeningId) {
    return jdbc.queryForList(CHILDREN_PRIMARY_FIRST, newId(newOpeningId)).stream()
        .map(r -> new Child(((Number) r.get("OPENING_ID")).longValue(),
            ((Number) r.get("REVISION_COUNT")).longValue()))
        .toList();
  }

  // ── descriptions ──────────────────────────────────────────────────────

  /**
   * {@code AMALG_AUDIT_DESCRIPTION(child)}. A child without a prime tenure raised NO_DATA_FOUND, which MAINLINE
   * turned into the unexpected-error key; kept.
   */
  String amalgAuditDescription(long openingId) {
    List<Map<String, Object>> rows = jdbc.queryForList(AMALG_DESCRIPTION, new MapSqlParameterSource("id", openingId));
    if (rows.isEmpty()) {
      throw new BusinessRuleException(AmalgamationErrors.unexpected("100", "ORA-01403: no data found"));
    }
    return describe(rows.get(0));
  }

  /** {@code AUDIT_DESCRIPTION(new)}: the APP event text, cut to 2000 characters. */
  String auditDescription(long newOpeningId) {
    StringBuilder sb = new StringBuilder("Amalgamation approved: ");
    for (Map<String, Object> r : jdbc.queryForList(AUDIT_DESCRIPTION, newId(newOpeningId))) {
      sb.append("***Opening amalgamated : ").append(describe(r)).append(".   ");
    }
    return sb.length() > 2000 ? sb.substring(0, 2000) : sb.toString();
  }

  /** The per-opening text both builders share (Oracle NULLs concatenate as nothing). */
  static String describe(Map<String, Object> r) {
    String subQuad = s(r.get("MAPSHEET_SUB_QUAD"));
    return "Opening ID = " + s(r.get("OPENING_ID"))
        + " Opening No. = " + s(r.get("MAPSHEET_GRID")) + s(r.get("MAPSHEET_LETTER")) + " "
        + s(r.get("MAPSHEET_SQUARE")) + " " + s(r.get("MAPSHEET_QUAD")) + (subQuad.isEmpty() ? "" : ".") + subQuad
        + " " + s(r.get("OPENING_NUMBER"))
        + ", Admin District = " + s(r.get("ORG_UNIT_CODE"))
        + ", Licensee = " + s(r.get("CLIENT_NUMBER")) + " " + s(r.get("CLIENT_LOCN_CODE"))
        + ", Licence = " + s(r.get("FOREST_FILE_ID"))
        + ", Cutting Permit = " + s(r.get("CUTTING_PERMIT_ID"))
        + ", Timber Mark = " + s(r.get("TIMBER_MARK"))
        + ", Cut Block = " + s(r.get("CUT_BLOCK_ID"));
  }

  // ── MERGE_TENURE ──────────────────────────────────────────────────────

  /**
   * {@code MERGE_TENURE(new, primary, user, submission_ind)}: the primary's prime tenure (else the child tenure with
   * the largest disturbance area) becomes the only prime row; the gross area to reconcile is the children's prime
   * areas (online) or the area submitted with the new opening (ESF); the new opening's own tenure rows (the online
   * dummy row, or the ESF-submitted rows) are deleted; per child, primary first, a DEL audit event
   * ("Opening is deleted : ...", status AMG) then auditing back off, then its tenures move; then {@code RECONCILE}.
   */
  void mergeTenure(long newOpeningId, Long primaryOpeningId, UserContext user, boolean esf) {
    Long primaryCboa = first(jdbc.queryForList(PRIMARY_CBOA,
        new MapSqlParameterSource("primary", primaryOpeningId), Long.class));
    if (primaryCboa == null) {
      primaryCboa = first(jdbc.queryForList(LARGEST_CBOA, newId(newOpeningId), Long.class));
    }
    BigDecimal gross = jdbc.queryForObject(esf ? GROSS_ESF : GROSS_ONLINE, newId(newOpeningId), BigDecimal.class);
    jdbc.update(DELETE_NEW_CBOA, newId(newOpeningId));
    for (Child child : childrenPrimaryFirst(newOpeningId)) {
      String description = "Opening is deleted : " + amalgAuditDescription(child.openingId());
      audit.startEvent(AuditEventRequest.forOpening(child.openingId(), "DEL", description, user.userId())
          .withOpeningStatus("AMG"));
      // "Reset auditing to what it was on the way in" (off).
      audit.stop();
      jdbc.update(MOVE_CBOA, newId(newOpeningId).addValue("primaryCboa", primaryCboa)
          .addValue("user", user.userId()).addValue("child", child.openingId()));
    }
    cboa.reconcile(newOpeningId, gross, user);
  }

  // ── MERGE_ACTIVITIES ──────────────────────────────────────────────────

  /**
   * {@code MERGE_ACTIVITIES(new, primary, user)}: each child activity (primary's first) through
   * {@code RESULTS_ATU.change} with the new opening id, and a DN activity without a tenure gets its child's prime
   * tenure. Legacy also called {@code set_activity_tu_seq_no(n)}, but {@code change} never writes
   * {@code ACTIVITY_TU_SEQ_NO}, so the renumbering had no effect (kept: the sequence numbers are not changed).
   * The ATU port's post-save may switch the audit event (project status); auditing is stopped again afterwards
   * because MERGE intended it off.
   */
  void mergeActivities(long newOpeningId, Long primaryOpeningId, UserContext user) {
    MapSqlParameterSource p = newId(newOpeningId).addValue("primary", primaryOpeningId);
    for (Map<String, Object> atu : jdbc.queryForList(CHILD_ATUS, p)) {
      long atuId = ((Number) atu.get("ACTIVITY_TREATMENT_UNIT_ID")).longValue();
      long child = ((Number) atu.get("OPENING_ID")).longValue();
      AtuDraft d = atus.find(atuId).map(AtuDraft::of)
          .orElseGet(() -> AtuDraft.create().activityTreatmentUnitId(atuId));
      if ("DN".equals(atu.get("SILV_BASE_CODE")) && atu.get("CUT_BLOCK_OPEN_ADMIN_ID") == null) {
        d.set(AtuColumn.CUT_BLOCK_OPEN_ADMIN_ID,
            first(jdbc.queryForList(CHILD_PRIME_CBOA, new MapSqlParameterSource("child", child), Long.class)));
      }
      d.set(AtuColumn.OPENING_ID, newOpeningId);
      d.revisionCount(((Number) atu.get("REVISION_COUNT")).longValue());
      atuStore.change(d, user);
    }
    audit.stop();
  }

  // ── MERGE_LAND_STATUS ─────────────────────────────────────────────────

  /**
   * {@code MERGE_LAND_STATUS(new, user)}: the summed land-status history of the children before the new opening's
   * latest status date, then the children's forest cover map images (FK {@code FCMI_OLS_FK}) and land status are
   * deleted.
   *
   * @return object keys of the deleted forest cover map images (the table now holds S3 GUIDs; drift note in the
   *         catalog): the caller removes them after commit
   */
  List<String> mergeLandStatus(long newOpeningId, UserContext user) {
    MapSqlParameterSource p = newId(newOpeningId);
    java.sql.Timestamp maxDate = jdbc.queryForObject(MAX_NEW_LAND_STATUS, p, java.sql.Timestamp.class);
    jdbc.update(INSERT_LAND_STATUS, newId(newOpeningId).addValue("maxDate", maxDate).addValue("user", user.userId()));
    List<String> keys = new ArrayList<>(jdbc.queryForList(FCMI_KEYS, p, String.class));
    jdbc.update(DELETE_FCMI, p);
    jdbc.update(DELETE_CHILD_LAND_STATUS, p);
    return keys;
  }

  private static String buildLandStatusInsert() {
    StringBuilder cols = new StringBuilder();
    StringBuilder sums = new StringBuilder();
    StringBuilder picks = new StringBuilder();
    String latest = "FIRST_VALUE(ols.opening_land_status_date) OVER (PARTITION BY dts.opening_land_status_date,"
        + " ols.opening_id ORDER BY ols.opening_land_status_date DESC ROWS UNBOUNDED PRECEDING)";
    for (String c : AREA_COLUMNS) {
      cols.append(", ").append(c);
      sums.append(", SUM(").append(c).append(") ").append(c);
      picks.append(", DECODE(ols.opening_land_status_date, ").append(latest).append(", ols.").append(c)
          .append(", 0) ").append(c);
    }
    String truncTime = "CASE WHEN TRUNC(opening_land_status_date) = opening_land_status_date"
        + " THEN TO_CHAR(opening_land_status_date, 'YYYY-MM-DD')"
        + " ELSE TO_CHAR(opening_land_status_date, 'YYYY-MM-DD HH:MI:SS AM') END";
    return "INSERT INTO the.opening_land_status (opening_id, opening_land_status_date" + cols
        + ", entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
        + " SELECT :newId, opening_land_status_date" + sums
        + ", MAX(:user), MAX(SYSDATE), MAX(:user), MAX(SYSDATE), MAX(1)"
        + " FROM (SELECT dts.opening_land_status_date" + picks
        + " FROM (SELECT " + truncTime + " day_text, MAX(opening_land_status_date) opening_land_status_date"
        + " FROM the.opening_land_status WHERE opening_id IN (" + CHILDREN + ")"
        + " AND opening_land_status_date < NVL(:maxDate, SYSDATE)"
        + " GROUP BY " + truncTime + ") dts, the.opening_land_status ols"
        + " WHERE ols.opening_id IN (" + CHILDREN + ")"
        + " AND ols.opening_land_status_date <= dts.opening_land_status_date)"
        + " GROUP BY opening_land_status_date";
  }

  // ── MERGE_AUDIT_AND_AMENDMENTS ────────────────────────────────────────

  /**
   * {@code MERGE_AUDIT_AND_AMENDMENTS}: the children's amendments are copied to the new opening numbered 1.. for the
   * first child, then 20.., 30.. for each later child (offset 9 + 10 per child), with their s.108 applications and
   * the archive rows of that amendment's stocking events; the child's stocking event history moves to the new
   * opening (all of it, on its first amendment: legacy defect kept); the old amendment row is deleted.
   */
  void mergeAuditAndAmendments(long newOpeningId, Long primaryOpeningId) {
    List<Map<String, Object>> rows = jdbc.queryForList(AMENDMENTS,
        newId(newOpeningId).addValue("primary", primaryOpeningId));
    long index = 0;
    long offset = 9;
    boolean firstOpening = true;
    for (Map<String, Object> r : rows) {
      long rank = ((Number) r.get("RANK_AMENDS")).longValue();
      if (rank == 1 && firstOpening) {
        firstOpening = false;
        index = 1;
      } else if (rank == 1) {
        offset += 10;
        index = rank + offset;
      } else {
        index++;
      }
      MapSqlParameterSource p = newId(newOpeningId).addValue("newNo", index)
          .addValue("child", ((Number) r.get("OPENING_ID")).longValue())
          .addValue("oldNo", ((Number) r.get("OPENING_AMENDMENT_NUMBER")).longValue());
      jdbc.update(COPY_AMENDMENT, p);
      jdbc.update(MOVE_RELIEF, p);
      jdbc.update(MOVE_SSU_ARCHIVE, p);
      jdbc.update(MOVE_SE_ARCHIVE, p);
      jdbc.update(MOVE_SL_ARCHIVE, p);
      jdbc.update(MOVE_SEH, p);
      RevisionCheck.requireOneRow(jdbc.update(DELETE_OLD_AMENDMENT, p));
    }
  }

  // ── helpers ───────────────────────────────────────────────────────────

  static MapSqlParameterSource newId(long newOpeningId) {
    return new MapSqlParameterSource("newId", newOpeningId);
  }

  static <T> T first(List<T> rows) {
    return rows == null || rows.isEmpty() ? null : rows.get(0);
  }

  static String s(Object v) {
    if (v == null) return "";
    if (v instanceof BigDecimal b) return b.toPlainString();
    return v.toString();
  }
}
