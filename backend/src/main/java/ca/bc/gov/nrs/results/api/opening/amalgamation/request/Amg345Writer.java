package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_OPENING_AMALGAMATION.SAVE(p_opening_ids_list, p_userid, p_xml_submission_ind, p_amalg_opening_id OUT)}
 * (nr-results {@code scripts/4.33.0/database-prod/pkg/RESULTS_OPENING_AMALGAMATION.PKS} :288-553; docs/legacy/screens.md
 * "RESULTS345 ... Data access"): the amalgamation request that RESULTS210 later approves ({@code MERGE}) or rejects.
 *
 * <p>For the first (primary) id: a new opening ({@code o_seq}) copied from the primary with status AMG, an empty
 * prime tenure row, an {@code OPENING_AMALGAMATION} row; audit {@code UPD} "Opening/Tenure Online Amalgamation Entry"
 * (status APP, before the new opening exists, as legacy) and {@code SUB} "Opening Amalgamation Submission" (AMG).
 * For every id: audit {@code UPD} "Opening ID n Submitted for Amalgamation." (AMG), the opening set to AMG, an
 * {@code AMALGAMATED_OPENING} row (primary 'Y' for the first). An id already in {@code AMALGAMATED_OPENING} is
 * {@code openingAlreadyInAmalgTable:<id>}; it throws, so the whole request rolls back (legacy appended the key and the
 * Java store rolled back). Must run inside the caller's transaction. SQL unverified against Oracle.
 *
 * <p>The audit trigger work of the legacy session (OPENING / CUT_BLOCK_OPEN_ADMIN inserts and updates while an event
 * was set) is {@link AuditService#record}; OPENING_AMALGAMATION and AMALGAMATED_OPENING have no audit trigger.
 */
@Component
public class Amg345Writer {

  /** {@code RESULTS_CONSTANTS.C_DEFAULT_MAX_PERM_ACCESS} (as opening.add.AddOpeningService). */
  static final int DEFAULT_MAX_PERM_ACCESS = 7;

  public static final String ALREADY_IN_AMALGAMATION = "results.web.usr.database.record.openingAlreadyInAmalgTable";
  static final String ENTRY_DESCRIPTION = "Opening/Tenure Online Amalgamation Entry";
  static final String SUBMISSION_DESCRIPTION = "Opening Amalgamation Submission";

  static final String IN_AMALGAMATION = "SELECT COUNT(opening_id) FROM the.amalgamated_opening WHERE opening_id = :id";
  static final String NEXT_OPENING_ID = "SELECT the.o_seq.NEXTVAL FROM dual";
  static final String NEXT_CBOA_ID = "SELECT the.cut_block_open_admin_seq.NEXTVAL FROM dual";
  static final String NEXT_AMALGAMATION_ID = "SELECT the.oamalg_seq.NEXTVAL FROM dual";

  static final String INSERT_OPENING = "INSERT INTO the.opening (opening_id, geo_district_no, admin_district_no,"
      + " mapsheet_grid, mapsheet_letter, mapsheet_square, mapsheet_quad, mapsheet_sub_quad, opening_number,"
      + " opening_locn_name, open_category_code, licensee_opening_id, dist_admin_zone, tsb_number_code,"
      + " opening_status_code, max_allow_permnt_access_pct, prev_age_class_code, prev_site_index,"
      + " prev_site_index_source_code, prev_height_class_code, prev_site_class_code, prev_stocking_class_code,"
      + " prev_stocking_status_code, prev_tree_spp1_code, prev_tree_spp2_code, app_ent_by_userid, approve_date,"
      + " amendment_ind, results_submission_id, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count, org_unit_no)"
      + " SELECT :newId, geo_district_no, admin_district_no, mapsheet_grid, mapsheet_letter, mapsheet_square,"
      + " mapsheet_quad, mapsheet_sub_quad, opening_number, opening_locn_name, open_category_code,"
      + " licensee_opening_id, dist_admin_zone, tsb_number_code, 'AMG',"
      + " DECODE(NVL(max_allow_permnt_access_pct, 0), 0, :defaultPct, max_allow_permnt_access_pct),"
      + " prev_age_class_code, prev_site_index, prev_site_index_source_code, prev_height_class_code,"
      + " prev_site_class_code, prev_stocking_class_code, prev_stocking_status_code, prev_tree_spp1_code,"
      + " prev_tree_spp2_code, app_ent_by_userid, approve_date, amendment_ind, results_submission_id,"
      + " :user, SYSDATE, :user, SYSDATE, 1, org_unit_no FROM the.opening WHERE opening_id = :primary";

  static final String INSERT_CBOA = "INSERT INTO the.cut_block_open_admin (cut_block_open_admin_id, opening_id,"
      + " opening_prime_licence_ind, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:id, :openingId, 'Y', :user, SYSDATE, :user, SYSDATE, 1)";

  static final String INSERT_AMALGAMATION = "INSERT INTO the.opening_amalgamation (opening_amalgamation_id,"
      + " opening_id, xml_submission_ind, submitted_by_userid, submitted_date, approved_by_userid, approved_date,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:id, :openingId, :xml, :user, SYSDATE, NULL, NULL, :user, SYSDATE, :user, SYSDATE, 1)";

  /** No revision check in legacy (row count != 1 appended {@code record.modified2}). */
  static final String SUBMIT_OPENING = "UPDATE the.opening SET opening_status_code = 'AMG', update_userid = :user,"
      + " update_timestamp = SYSDATE, revision_count = revision_count + 1 WHERE opening_id = :id";

  static final String INSERT_AMALGAMATED = "INSERT INTO the.amalgamated_opening (opening_amalgamation_id,"
      + " opening_id, primary_opening_ind, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count) VALUES (:oaId, :id, :primary, :user, SYSDATE, :user, SYSDATE, 1)";

  /** The request written: the new AMG opening and its {@code OPENING_AMALGAMATION} id. */
  public record Saved(long newOpeningId, long amalgamationId) {}

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;
  private final OpeningWriteSupport writes;

  public Amg345Writer(NamedParameterJdbcTemplate jdbc, AuditService audit, OpeningWriteSupport writes) {
    this.jdbc = jdbc;
    this.audit = audit;
    this.writes = writes;
  }

  /**
   * {@code SAVE}. {@code openingIds} holds the primary first; legacy required at least two ids (a list without a
   * comma raised the unhandled {@code e_invalid_opening_list}), the caller checks that.
   *
   * @param xmlSubmissionInd 'N' online (RESULTS345), 'Y' from an ESF submission
   */
  public Saved save(List<Long> openingIds, String userId, String xmlSubmissionInd) {
    if (openingIds.size() < 2) throw new IllegalArgumentException("e_invalid_opening_list: at least two openings");
    long newOpeningId = 0;
    long amalgamationId = 0;
    boolean first = true;
    for (Long id : openingIds) {
      Number n = jdbc.queryForObject(IN_AMALGAMATION, new MapSqlParameterSource("id", id), Number.class);
      if (n != null && n.longValue() > 0) {
        throw new BusinessRuleException(RuleViolation.error(ALREADY_IN_AMALGAMATION, String.valueOf(id)));
      }
      if (first) {
        newOpeningId = jdbc.getJdbcTemplate().queryForObject(NEXT_OPENING_ID, Long.class);
        amalgamationId = createNewOpening(id, newOpeningId, userId, xmlSubmissionInd);
      }
      submitChild(id, amalgamationId, first, userId);
      first = false;
    }
    return new Saved(newOpeningId, amalgamationId);
  }

  /** The primary's steps: the new opening, its empty prime tenure, the amalgamation row. */
  private long createNewOpening(long primaryId, long newOpeningId, String userId, String xmlSubmissionInd) {
    audit.startEvent(AuditEventRequest.forOpening(newOpeningId, "UPD", ENTRY_DESCRIPTION, userId)
        .withOpeningStatus("APP"));
    int rows = jdbc.update(INSERT_OPENING, new MapSqlParameterSource("newId", newOpeningId)
        .addValue("defaultPct", DEFAULT_MAX_PERM_ACCESS).addValue("user", userId).addValue("primary", primaryId));
    RevisionCheck.requireOneRow(rows);
    audit.record("OPENING", "I", null, writes.readRow("the.opening", "opening_id", newOpeningId));

    Long cboaId = jdbc.getJdbcTemplate().queryForObject(NEXT_CBOA_ID, Long.class);
    jdbc.update(INSERT_CBOA, new MapSqlParameterSource("id", cboaId).addValue("openingId", newOpeningId)
        .addValue("user", userId));
    audit.record("CUT_BLOCK_OPEN_ADMIN", "I", null,
        writes.readRow("the.cut_block_open_admin", "cut_block_open_admin_id", cboaId));

    audit.startEvent(AuditEventRequest.forOpening(newOpeningId, "SUB", SUBMISSION_DESCRIPTION, userId)
        .withOpeningStatus("AMG"));
    Long amalgamationId = jdbc.getJdbcTemplate().queryForObject(NEXT_AMALGAMATION_ID, Long.class);
    jdbc.update(INSERT_AMALGAMATION, new MapSqlParameterSource("id", amalgamationId)
        .addValue("openingId", newOpeningId).addValue("xml", xmlSubmissionInd).addValue("user", userId));
    return amalgamationId;
  }

  /** Every listed opening: its UPD event, status AMG, the {@code AMALGAMATED_OPENING} row. */
  private void submitChild(long openingId, long amalgamationId, boolean primary, String userId) {
    audit.startEvent(AuditEventRequest.forOpening(openingId, "UPD",
        "Opening ID " + openingId + " Submitted for Amalgamation.", userId).withOpeningStatus("AMG"));
    Map<String, Object> before = writes.lockRow("the.opening", "opening_id", openingId);
    RevisionCheck.requireOneRow(jdbc.update(SUBMIT_OPENING,
        new MapSqlParameterSource("id", openingId).addValue("user", userId)));
    audit.record("OPENING", "U", before, writes.readRow("the.opening", "opening_id", openingId));
    jdbc.update(INSERT_AMALGAMATED, new MapSqlParameterSource("oaId", amalgamationId).addValue("id", openingId)
        .addValue("primary", primary ? "Y" : "N").addValue("user", userId));
  }
}
