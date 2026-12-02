package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_108_FRPA_APP} (nr-mof-db PACKAGE_BODIES V202610091457.22, the S3-key version),
 * {@code RESULTS_108_FRPA_AMENDMENTS} (V9.00785) and the two opening code lists of {@code RESULTS_CODE_LISTS}
 * (V9.00855 {@code get_frpa_disturbance_list}, {@code get_for_cvr_obs_date}). None of these tables has an audit
 * trigger. SQL is unverified against Oracle (no database in this phase).
 *
 * <p>{@code Sil_Date_Conversion.CONVERT_TO_CHAR(d)} is {@code TO_CHAR(d,'YYYY-MM-DD')};
 * {@code CONVERT_TO_DATE('YYYY-MM-DD')} is {@code TO_DATE(:x,'YYYY-MM-DD')}.
 */
@Repository
public class Frpa108Dao {

  /** One {@code SILV_RELIEF_APPLICATION} with the GET detail columns. */
  public record AppRow(
      long applicationId,
      long applicationNo,
      String statusCode,
      String statusDesc,
      long atuId,
      long openingId,
      String disBaseCode,
      String disTechCode,
      String disDistDesc,
      String disSystemCode,
      String disVariantCode,
      String disPhase,
      String disStartDate,
      String disCompletionDate,
      String disArea,
      Long disMapImageId,
      String preEventDate,
      String postEventDate,
      Long amendmentOpeningId,
      Long openingAmendmentNumber,
      String obligationReliefInd,
      String obligationMetInd,
      String causeDamageInd,
      String officiallyInducedErrorInd,
      String dueDiligenceInd,
      String authorizationCheckedInd,
      String submittedDate,
      String submittedByUserid,
      String approvedDate,
      String approvedByUserid,
      String rejectComment,
      long revisionCount) {}

  /** The writable columns of {@code SILV_RELIEF_APPLICATION} (insert_app / update_app parameters). */
  public record AppValues(
      long atuId,
      String statusCode,
      String preEventDate,
      String postEventDate,
      Long amendmentOpeningId,
      Long openingAmendmentNumber,
      String obligationReliefInd,
      String obligationMetInd,
      String causeDamageInd,
      String officiallyInducedErrorInd,
      String dueDiligenceInd,
      String authorizationCheckedInd,
      String submittedDate,
      String submittedByUserid,
      String approvedDate,
      String approvedByUserid,
      String rejectComment) {

    /** The row's current values (for a status change that keeps everything else, e.g. APPROVE / REJECT). */
    public static AppValues of(AppRow r) {
      return new AppValues(r.atuId(), r.statusCode(), r.preEventDate(), r.postEventDate(), r.amendmentOpeningId(),
          r.openingAmendmentNumber(), r.obligationReliefInd(), r.obligationMetInd(), r.causeDamageInd(),
          r.officiallyInducedErrorInd(), r.dueDiligenceInd(), r.authorizationCheckedInd(), r.submittedDate(),
          r.submittedByUserid(), r.approvedDate(), r.approvedByUserid(), r.rejectComment());
    }

    public AppValues withStatus(String s) {
      return new AppValues(atuId, s, preEventDate, postEventDate, amendmentOpeningId, openingAmendmentNumber,
          obligationReliefInd, obligationMetInd, causeDamageInd, officiallyInducedErrorInd, dueDiligenceInd,
          authorizationCheckedInd, submittedDate, submittedByUserid, approvedDate, approvedByUserid, rejectComment);
    }

    public AppValues withAmendment(Long openingId, Long number) {
      return new AppValues(atuId, statusCode, preEventDate, postEventDate, openingId, number, obligationReliefInd,
          obligationMetInd, causeDamageInd, officiallyInducedErrorInd, dueDiligenceInd, authorizationCheckedInd,
          submittedDate, submittedByUserid, approvedDate, approvedByUserid, rejectComment);
    }

    public AppValues withSubmitted(String date, String userId) {
      return new AppValues(atuId, statusCode, preEventDate, postEventDate, amendmentOpeningId, openingAmendmentNumber,
          obligationReliefInd, obligationMetInd, causeDamageInd, officiallyInducedErrorInd, dueDiligenceInd,
          authorizationCheckedInd, date, userId, approvedDate, approvedByUserid, rejectComment);
    }

    public AppValues withApproved(String date, String userId) {
      return new AppValues(atuId, statusCode, preEventDate, postEventDate, amendmentOpeningId, openingAmendmentNumber,
          obligationReliefInd, obligationMetInd, causeDamageInd, officiallyInducedErrorInd, dueDiligenceInd,
          authorizationCheckedInd, submittedDate, submittedByUserid, date, userId, rejectComment);
    }

    public AppValues withRejectComment(String c) {
      return new AppValues(atuId, statusCode, preEventDate, postEventDate, amendmentOpeningId, openingAmendmentNumber,
          obligationReliefInd, obligationMetInd, causeDamageInd, officiallyInducedErrorInd, dueDiligenceInd,
          authorizationCheckedInd, submittedDate, submittedByUserid, approvedDate, approvedByUserid, c);
    }
  }

  /** One {@code SILV_RELIEF_ATU_REGIME} row as the GET cursor returned it, plus the raw codes. */
  public record RegimeRow(
      long regimeId,
      long applicationId,
      String baseCode,
      String techniqueCode,
      String methodCode,
      String fundSourceCode,
      String base,
      String technique,
      String method,
      String fundSource,
      BigDecimal treatmentAmount,
      BigDecimal plannedTreatmentCost,
      String activityLicenseeId,
      String entryUserid,
      String updateUserid,
      long revisionCount,
      String updateTimestamp) {}

  /** One {@code RESULTS_FRPA_ATTACHMENT} row; the GUID as the 32 hex digits of RAWTOHEX. */
  public record AttachmentRow(long attachmentId, long applicationId, String name, String description,
      String mimeTypeCode, String updateUserid, long revisionCount, String guid) {}

  /** A dropdown entry. */
  public record CodeRow(String code, String description) {}

  /** {@code RESULTS_108_FRPA_AMENDMENTS.GET} row. */
  public record AmendedSuRow(String standardsUnitId, long stockingStandardUnitId, String amendUpdatedInd) {}

  /** The DN, results_ind = 'Y' ATUs of an opening (insert_app / find_dup_applications subquery). */
  static final String DN_ATUS = "SELECT activity_treatment_unit_id FROM the.activity_treatment_unit"
      + " WHERE opening_id = :openingId AND silv_base_code = 'DN' AND results_ind = 'Y'";

  /**
   * The GET detail columns. Two legacy faults are not reproduced: the misplaced {@code (+)} on DISTURBANCE_CODE
   * made it an inner join (an application whose DN activity had no disturbance code could not be shown), and the
   * outer join to ACTIVITY_TU_MAP_IMAGE raised TOO_MANY_ROWS when the activity had several map images; the latest
   * image is taken, as {@code get_disturbance} did.
   */
  static final String APP_SELECT = "SELECT sra.silv_relief_application_id, sra.silv_relief_application_no,"
      + " sra.silv_relief_appl_status_code, srasa.description AS status_desc, sra.activity_treatment_unit_id,"
      + " atu.opening_id, atu.silv_base_code, atu.silv_technique_code, dc.description AS dist_desc,"
      + " atu.silv_system_code, atu.silv_system_variant_code, atu.silv_cut_phase_code,"
      + " TO_CHAR(atu.atu_start_date, 'YYYY-MM-DD') AS atu_start_date,"
      + " TO_CHAR(atu.atu_completion_date, 'YYYY-MM-DD') AS atu_completion_date,"
      + " TO_CHAR(atu.treatment_amount) AS treatment_amount,"
      + " (SELECT MAX(m.activity_tu_map_image_id) KEEP (DENSE_RANK FIRST ORDER BY m.entry_timestamp DESC)"
      + "    FROM the.activity_tu_map_image m WHERE m.activity_treatment_unit_id = atu.activity_treatment_unit_id)"
      + "   AS map_image_id,"
      + " TO_CHAR(sra.pre_event_forest_cover_date, 'YYYY-MM-DD') AS pre_date,"
      + " TO_CHAR(sra.post_event_forest_cover_date, 'YYYY-MM-DD') AS post_date,"
      + " sra.amendment_opening_id, sra.opening_amendment_number, sra.obligation_relief_ind, sra.obligation_met_ind,"
      + " sra.cause_damage_ind, sra.officially_induced_error_ind, sra.due_diligence_ind,"
      + " sra.authorization_checked_ind, TO_CHAR(sra.submitted_date, 'YYYY-MM-DD') AS submitted_date,"
      + " sra.submitted_by_userid, TO_CHAR(sra.approved_date, 'YYYY-MM-DD') AS approved_date,"
      + " sra.approved_by_userid, sra.reject_comment, sra.revision_count"
      + " FROM the.silv_relief_application sra"
      + " JOIN the.silv_relief_appl_status_code srasa"
      + "   ON srasa.silv_relief_appl_status_code = sra.silv_relief_appl_status_code"
      + " JOIN the.activity_treatment_unit atu ON atu.activity_treatment_unit_id = sra.activity_treatment_unit_id"
      + " LEFT JOIN the.disturbance_code dc ON dc.disturbance_code = atu.disturbance_code";

  /** Regime cursor of GET_SILV_APP (ordered by silv_base_code DESC), plus the codes and entry/update users. */
  static final String REGIME_SELECT = "SELECT srar.silv_relief_atu_regime_id, srar.silv_relief_application_id,"
      + " srar.silv_base_code, srar.silv_technique_code, srar.silv_method_code, srar.silv_fund_srce_code,"
      + " srar.silv_base_code || ' - ' || sbc.description AS silv_base,"
      + " NVL2(srar.silv_technique_code, srar.silv_technique_code || ' - ' || stc.description, '') AS silv_technique,"
      + " NVL2(srar.silv_method_code, srar.silv_method_code || ' - ' || smc.description, '') AS silv_method,"
      + " NVL2(srar.silv_fund_srce_code, srar.silv_fund_srce_code || ' - ' || sfsc.description, '')"
      + "   AS silv_fund_source,"
      + " srar.treatment_amount, srar.planned_treatment_cost, srar.activity_licensee_id, srar.entry_userid,"
      + " srar.update_userid, srar.revision_count, TO_CHAR(srar.update_timestamp, 'YYYY-MM-DD') AS update_ts"
      + " FROM the.silv_relief_atu_regime srar"
      + " JOIN the.silv_base_code sbc ON sbc.silv_base_code = srar.silv_base_code"
      + " LEFT JOIN the.silv_technique_code stc ON stc.silv_technique_code = srar.silv_technique_code"
      + " LEFT JOIN the.silv_method_code smc ON smc.silv_method_code = srar.silv_method_code"
      + " LEFT JOIN the.silv_fund_srce_code sfsc ON sfsc.silv_fund_srce_code = srar.silv_fund_srce_code";

  static final String ATTACHMENT_SELECT = "SELECT results_frpa_attachment_id, silv_relief_application_id,"
      + " attachment_name, attachment_description, mime_type_code, update_userid, revision_count,"
      + " RAWTOHEX(results_frpa_attachment_guid) AS guid FROM the.results_frpa_attachment";

  private final NamedParameterJdbcTemplate jdbc;

  public Frpa108Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // ---------------------------------------------------------------- applications (read)

  /** GET_SILV_APP's {@code curr_silv_apps}: the opening's application ids, {@code silv_relief_application_no DESC}. */
  public List<Long> applicationIds(long openingId) {
    return jdbc.queryForList("SELECT sra.silv_relief_application_id FROM the.activity_treatment_unit atu"
            + " JOIN the.silv_relief_application sra ON sra.activity_treatment_unit_id = atu.activity_treatment_unit_id"
            + " WHERE atu.opening_id = :openingId"
            + " ORDER BY sra.silv_relief_application_no DESC, sra.silv_relief_application_id DESC",
        new MapSqlParameterSource("openingId", openingId), Long.class);
  }

  /** The application by id within the opening (GET from the inbox: by id AND opening). */
  public AppRow find(long openingId, long applicationId) {
    List<AppRow> r = jdbc.query(APP_SELECT + " WHERE sra.silv_relief_application_id = :id AND atu.opening_id = :openingId",
        new MapSqlParameterSource("id", applicationId).addValue("openingId", openingId), (rs, i) -> app(rs));
    return r.isEmpty() ? null : r.get(0);
  }

  /** The application by id alone (the inbox approve path; the opening comes from its activity). */
  public AppRow find(long applicationId) {
    List<AppRow> r = jdbc.query(APP_SELECT + " WHERE sra.silv_relief_application_id = :id",
        new MapSqlParameterSource("id", applicationId), (rs, i) -> app(rs));
    return r.isEmpty() ? null : r.get(0);
  }

  /** {@code SELECT ... FOR UPDATE} of the application row: serialises writes on one application. */
  public Long lockRevision(long applicationId) {
    List<Long> r = jdbc.queryForList("SELECT revision_count FROM the.silv_relief_application"
            + " WHERE silv_relief_application_id = :id FOR UPDATE",
        new MapSqlParameterSource("id", applicationId), Long.class);
    return r.isEmpty() ? null : r.get(0);
  }

  /** {@code find_dup_applications}: another application of the opening on the same DN activity. */
  public boolean duplicateApplication(Long applicationId, long atuId, long openingId) {
    Long n = jdbc.queryForObject("SELECT COUNT(sra.silv_relief_application_id) FROM the.silv_relief_application sra"
            + " WHERE sra.activity_treatment_unit_id IN (" + DN_ATUS + ")"
            + " AND sra.activity_treatment_unit_id = :atuId"
            + (applicationId == null ? "" : " AND sra.silv_relief_application_id != :id"),
        new MapSqlParameterSource("openingId", openingId).addValue("atuId", atuId).addValue("id", applicationId),
        Long.class);
    return n != null && n > 0;
  }

  /** approve step 4: the opening's applications still SUB. */
  public long submittedCount(long openingId) {
    Long n = jdbc.queryForObject("SELECT COUNT(sra.silv_relief_application_no) FROM the.silv_relief_application sra"
            + " WHERE sra.activity_treatment_unit_id IN (" + DN_ATUS + ")"
            + " AND sra.silv_relief_appl_status_code = 'SUB'",
        new MapSqlParameterSource("openingId", openingId), Long.class);
    return n == null ? 0 : n;
  }

  /** True when the ATU is one of the opening's DN, results_ind = 'Y' activities (the disturbance list). */
  public boolean isOpeningDisturbance(long openingId, long atuId) {
    Long n = jdbc.queryForObject("SELECT COUNT(1) FROM (" + DN_ATUS + ") WHERE activity_treatment_unit_id = :atuId",
        new MapSqlParameterSource("openingId", openingId).addValue("atuId", atuId), Long.class);
    return n != null && n > 0;
  }

  // ---------------------------------------------------------------- applications (write)

  /**
   * {@code insert_app}: number = COUNT of the opening's applications + 1 (count-based, not MAX: numbers can repeat
   * after a delete, kept), {@code sra_seq}, revision 1. Returns the new id (legacy did not return it).
   */
  public long insert(long openingId, AppValues v, UserContext user) {
    Long no = jdbc.queryForObject("SELECT COUNT(sra.silv_relief_application_no) + 1 FROM the.silv_relief_application sra"
            + " WHERE sra.activity_treatment_unit_id IN (" + DN_ATUS + ")",
        new MapSqlParameterSource("openingId", openingId), Long.class);
    Long id = jdbc.queryForObject("SELECT the.sra_seq.NEXTVAL FROM dual", new MapSqlParameterSource(), Long.class);
    if (id == null || no == null) throw new IllegalStateException("sra_seq returned no value");
    jdbc.update("INSERT INTO the.silv_relief_application (silv_relief_application_id, silv_relief_application_no,"
            + " activity_treatment_unit_id, silv_relief_appl_status_code, pre_event_forest_cover_date,"
            + " post_event_forest_cover_date, amendment_opening_id, opening_amendment_number, obligation_relief_ind,"
            + " obligation_met_ind, cause_damage_ind, officially_induced_error_ind, due_diligence_ind,"
            + " authorization_checked_ind, submitted_date, submitted_by_userid, approved_date, approved_by_userid,"
            + " reject_comment, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
            + " VALUES (:id, :no, :atuId, :status, TO_DATE(:pre, 'YYYY-MM-DD'), TO_DATE(:post, 'YYYY-MM-DD'),"
            + " :amdOpeningId, :amdNo, :relief, :met, :cause, :induced, :diligence, :auth,"
            + " TO_DATE(:submittedDate, 'YYYY-MM-DD'), :submittedBy, TO_DATE(:approvedDate, 'YYYY-MM-DD'),"
            + " :approvedBy, :reject, :userid, SYSDATE, :userid, SYSDATE, 1)",
        values(v).addValue("id", id).addValue("no", no).addValue("userid", user.userId()));
    return id;
  }

  /**
   * {@code update_app}: every writable column, user, SYSDATE, revision + 1. Register R7 (Fix): legacy had no
   * revision predicate (last writer won); here {@code WHERE revision_count = :rc}, 0 rows is the legacy keyed
   * {@code record.modified:RESULTS_108_FRPAAPP,SAVE,SILV_RELIEF_APPLICATION}.
   */
  public void update(long applicationId, long revisionCount, AppValues v, UserContext user) {
    int n = jdbc.update("UPDATE the.silv_relief_application SET activity_treatment_unit_id = :atuId,"
            + " silv_relief_appl_status_code = :status,"
            + " pre_event_forest_cover_date = TO_DATE(:pre, 'YYYY-MM-DD'),"
            + " post_event_forest_cover_date = TO_DATE(:post, 'YYYY-MM-DD'),"
            + " amendment_opening_id = :amdOpeningId, opening_amendment_number = :amdNo,"
            + " obligation_relief_ind = :relief, obligation_met_ind = :met, cause_damage_ind = :cause,"
            + " officially_induced_error_ind = :induced, due_diligence_ind = :diligence,"
            + " authorization_checked_ind = :auth, submitted_date = TO_DATE(:submittedDate, 'YYYY-MM-DD'),"
            + " submitted_by_userid = :submittedBy, approved_date = TO_DATE(:approvedDate, 'YYYY-MM-DD'),"
            + " approved_by_userid = :approvedBy, reject_comment = :reject, update_userid = :userid,"
            + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE silv_relief_application_id = :id AND revision_count = :rc",
        values(v).addValue("id", applicationId).addValue("rc", revisionCount).addValue("userid", user.userId()));
    RevisionCheck.requireOneRow(n, RevisionCheck.modified("RESULTS_108_FRPAAPP", "SAVE", "SILV_RELIEF_APPLICATION"));
  }

  /**
   * {@code remove}: the attachment rows, the regimes, then the application. Register R7 (Fix): the application
   * delete is revision-checked (legacy had none and swallowed errors into {@code record.modified:...,REMOVE}).
   * Also removes the application's RESULTS_INBOX_PREVIEW row, whose FK made legacy's delete fail.
   */
  public void remove(long applicationId, long revisionCount) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", applicationId);
    jdbc.update("DELETE FROM the.results_frpa_attachment WHERE silv_relief_application_id = :id", p);
    jdbc.update("DELETE FROM the.silv_relief_atu_regime WHERE silv_relief_application_id = :id", p);
    jdbc.update("DELETE FROM the.results_inbox_preview WHERE silv_relief_application_id = :id", p);
    int n = jdbc.update("DELETE FROM the.silv_relief_application WHERE silv_relief_application_id = :id"
        + " AND revision_count = :rc", new MapSqlParameterSource("id", applicationId).addValue("rc", revisionCount));
    RevisionCheck.requireOneRow(n, RevisionCheck.modified("RESULTS_108_FRPAAPP", "REMOVE", "SILV_RELIEF_APPLICATION"));
  }

  /** APPROVE and REJECT: {@code DELETE RESULTS_INBOX_PREVIEW WHERE silv_relief_application_id = :id}. */
  public void deletePreview(long applicationId) {
    jdbc.update("DELETE FROM the.results_inbox_preview WHERE silv_relief_application_id = :id",
        new MapSqlParameterSource("id", applicationId));
  }

  /** GET_SILV_APP step 5: {@code RESULTS_INBOX_PREVIEW_ID} of the application (any error: none). */
  public Long previewId(long applicationId) {
    List<Long> r = jdbc.queryForList("SELECT results_inbox_preview_id FROM the.results_inbox_preview"
        + " WHERE silv_relief_application_id = :id", new MapSqlParameterSource("id", applicationId), Long.class);
    return r.size() == 1 ? r.get(0) : null;
  }

  // ---------------------------------------------------------------- opening facts

  /** OPENING.OPENING_STATUS_CODE and ADMIN_DISTRICT_NO (the tombstone's org unit). */
  public record OpeningFacts(String statusCode, Long adminDistrictNo, long revisionCount) {}

  public OpeningFacts opening(long openingId) {
    List<OpeningFacts> r = jdbc.query("SELECT opening_status_code, admin_district_no, revision_count"
            + " FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), (rs, i) -> new OpeningFacts(rs.getString(1),
            (Long) rs.getObject(2, Long.class), rs.getLong(3)));
    return r.isEmpty() ? null : r.get(0);
  }

  /**
   * GET_SILV_APP step 6: {@code SELECT MAX(opening_amendment_number) FROM OPENING_AMENDMENT_HISTORY WHERE opening_id
   * GROUP BY opening_id} (no rows: none).
   */
  public Long currentAmendmentNumber(long openingId) {
    List<Long> r = jdbc.queryForList("SELECT MAX(opening_amendment_number) FROM the.opening_amendment_history"
        + " WHERE opening_id = :id GROUP BY opening_id", new MapSqlParameterSource("id", openingId), Long.class);
    return r.isEmpty() ? null : r.get(0);
  }

  // ---------------------------------------------------------------- disturbance and code lists

  /**
   * {@code get_disturbance}: the latest map image ({@code ORDER BY atmi.entry_timestamp DESC}, first row). The
   * disturbance code join is a real outer join here (legacy's misplaced (+) returned no row without a code).
   */
  public Frpa108Views.Disturbance disturbance(long atuId) {
    List<Frpa108Views.Disturbance> r = jdbc.query("SELECT atu.activity_treatment_unit_id, atu.silv_base_code,"
            + " atu.silv_technique_code, dc.description, atu.silv_system_code, atu.silv_system_variant_code,"
            + " atu.silv_cut_phase_code, TO_CHAR(atu.atu_start_date, 'YYYY-MM-DD'),"
            + " TO_CHAR(DECODE(atu.results_ind, 'Y', atu.atu_completion_date, 'N', atu.planned_date), 'YYYY-MM-DD'),"
            + " TO_CHAR(atu.treatment_amount), atmi.activity_tu_map_image_id"
            + " FROM the.activity_treatment_unit atu"
            + " LEFT JOIN the.activity_tu_map_image atmi"
            + "   ON atmi.activity_treatment_unit_id = atu.activity_treatment_unit_id"
            + " LEFT JOIN the.disturbance_code dc ON dc.disturbance_code = atu.disturbance_code"
            + " WHERE atu.activity_treatment_unit_id = :id ORDER BY atmi.entry_timestamp DESC NULLS LAST",
        new MapSqlParameterSource("id", atuId), (rs, i) -> new Frpa108Views.Disturbance(rs.getLong(1),
            nz(rs.getString(2)), nz(rs.getString(3)), nz(rs.getString(4)), nz(rs.getString(5)), nz(rs.getString(6)),
            nz(rs.getString(7)), nz(rs.getString(8)), nz(rs.getString(9)), nz(rs.getString(10)),
            (Long) rs.getObject(11, Long.class)));
    return r.isEmpty() ? null : r.get(0);
  }

  /** {@code get_frpa_disturbance_list}: "id - disturbance - system - start date - amount". */
  public List<CodeRow> disturbanceList(long openingId) {
    return jdbc.query("SELECT activity_treatment_unit_id, activity_treatment_unit_id || ' - '"
            + " || NVL(disturbance_code, '') || ' - ' || NVL(silv_system_code, '') || ' - '"
            + " || TO_CHAR(atu_start_date, 'YYYY-MM-DD') || ' - ' || TO_CHAR(NVL(treatment_amount, ''))"
            + " FROM the.activity_treatment_unit"
            + " WHERE opening_id = :openingId AND silv_base_code = 'DN' AND results_ind = 'Y'"
            + " ORDER BY activity_treatment_unit_id",
        new MapSqlParameterSource("openingId", openingId),
        (rs, i) -> new CodeRow(rs.getString(1), nz(rs.getString(2))));
  }

  /**
   * {@code get_for_cvr_obs_date}: the current forest cover date (MAX update_timestamp) and one date per archive
   * day, ordered; a MAX over no rows gives one NULL row, which legacy listed as an empty option (dropped here).
   */
  public List<CodeRow> forestCoverDates(long openingId) {
    return jdbc.query("SELECT d, d FROM ("
            + " SELECT MAX(TO_CHAR(update_timestamp, 'YYYY-MM-DD')) d FROM the.forest_cover WHERE opening_id = :id"
            + " UNION"
            + " SELECT MAX(TO_CHAR(update_timestamp, 'YYYY-MM-DD')) d FROM the.forest_cover_archive"
            + "  WHERE opening_id = :id GROUP BY TRUNC(archive_date)"
            + ") WHERE d IS NOT NULL ORDER BY 1",
        new MapSqlParameterSource("id", openingId), (rs, i) -> new CodeRow(rs.getString(1), rs.getString(2)));
  }

  /** {@code RESULTS_108_FRPA_AMENDMENTS.get}, verbatim (no ordering in legacy; ordered by SU id here). */
  public List<AmendedSuRow> amendedSus(long openingId) {
    String flag = "CASE WHEN sua.update_timestamp > NVL(su.update_timestamp, TO_DATE('0001-01-01','YYYY-MM-DD'))"
        + " THEN 'Y' ELSE 'N' END";
    String sql = "SELECT standards_unit_id, stocking_standard_unit_id, MAX(amend_updated_ind) amend_updated_ind FROM ("
        + " SELECT NVL(su.standards_unit_id, sua.standards_unit_id) standards_unit_id,"
        + "  NVL(su.stocking_standard_unit_id, sua.stocking_standard_unit_id) stocking_standard_unit_id,"
        + "  " + flag + " amend_updated_ind"
        + "  FROM (SELECT s1.standards_unit_id, s1.stocking_standard_unit_id, sl.stocking_layer_id, sl.update_timestamp"
        + "    FROM the.stocking_standard_unit s1 JOIN the.stocking_layer sl"
        + "      ON s1.stocking_standard_unit_id = sl.stocking_standard_unit_id WHERE s1.opening_id = :id) su"
        + "  FULL OUTER JOIN"
        + "  (SELECT sa.standards_unit_id, sa.stocking_standard_unit_id, sla.stocking_layer_id, sla.update_timestamp"
        + "    FROM the.stocking_standard_unit_amd sa JOIN the.stocking_layer_amd sla"
        + "      ON sa.stocking_standard_unit_id = sla.stocking_standard_unit_id WHERE sa.opening_id = :id) sua"
        + "  ON su.stocking_layer_id = sua.stocking_layer_id"
        + " UNION"
        + " SELECT NVL(su.standards_unit_id, sua.standards_unit_id),"
        + "  NVL(su.stocking_standard_unit_id, sua.stocking_standard_unit_id), " + flag
        + "  FROM (SELECT s.standards_unit_id, s.stocking_standard_unit_id, sl.stocking_layer_id,"
        + "     sls.silv_tree_species_code, sls.update_timestamp"
        + "    FROM the.stocking_standard_unit s JOIN the.stocking_layer sl"
        + "      ON s.stocking_standard_unit_id = sl.stocking_standard_unit_id"
        + "     JOIN the.stocking_layer_species sls ON sls.stocking_layer_id = sl.stocking_layer_id"
        + "    WHERE s.opening_id = :id) su"
        + "  FULL OUTER JOIN"
        + "  (SELECT sa.standards_unit_id, sa.stocking_standard_unit_id, sla.stocking_layer_id,"
        + "     slsa.silv_tree_species_code, slsa.update_timestamp"
        + "    FROM the.stocking_standard_unit_amd sa JOIN the.stocking_layer_amd sla"
        + "      ON sa.stocking_standard_unit_id = sla.stocking_standard_unit_id"
        + "     JOIN the.stocking_layer_species_amd slsa ON slsa.stocking_layer_id = sla.stocking_layer_id"
        + "    WHERE sa.opening_id = :id) sua"
        + "  ON su.stocking_layer_id = sua.stocking_layer_id AND su.silv_tree_species_code = sua.silv_tree_species_code"
        + " UNION"
        + " SELECT NVL(a.standards_unit_id, s.standards_unit_id),"
        + "  NVL(a.stocking_standard_unit_id, s.stocking_standard_unit_id),"
        + "  CASE WHEN a.update_timestamp > NVL(s.update_timestamp, TO_DATE('0001-01-01','YYYY-MM-DD'))"
        + "   THEN 'Y' ELSE 'N' END"
        + "  FROM the.stocking_standard_unit s FULL OUTER JOIN the.stocking_standard_unit_amd a"
        + "   ON s.stocking_standard_unit_id = a.stocking_standard_unit_id"
        + "  WHERE s.opening_id = :id AND a.opening_id = :id"
        + ") GROUP BY standards_unit_id, stocking_standard_unit_id ORDER BY stocking_standard_unit_id";
    return jdbc.query(sql, new MapSqlParameterSource("id", openingId),
        (rs, i) -> new AmendedSuRow(nz(rs.getString(1)), rs.getLong(2), nz(rs.getString(3))));
  }

  // ---------------------------------------------------------------- regimes

  public List<RegimeRow> regimes(long applicationId) {
    return jdbc.query(REGIME_SELECT + " WHERE srar.silv_relief_application_id = :id ORDER BY srar.silv_base_code DESC,"
        + " srar.silv_relief_atu_regime_id", new MapSqlParameterSource("id", applicationId), (rs, i) -> regime(rs));
  }

  /**
   * {@code find_dup_activities}: same application, base, technique and method (NULL = NULL) and treatment amount,
   * another regime when updating.
   */
  public boolean duplicateRegime(long applicationId, Long regimeId, String base, String technique, String method,
      BigDecimal treatmentAmount) {
    Long n = jdbc.queryForObject("SELECT COUNT(srar.silv_relief_atu_regime_id) FROM the.silv_relief_atu_regime srar"
            + " WHERE srar.silv_relief_application_id = :appId AND srar.silv_base_code = :base"
            + " AND NVL(srar.silv_technique_code, 'NULL') = :tech"
            + " AND NVL(srar.silv_method_code, 'NULL') = :method"
            + " AND srar.treatment_amount = :amount"
            + (regimeId == null ? "" : " AND srar.silv_relief_atu_regime_id != :regimeId"),
        new MapSqlParameterSource("appId", applicationId).addValue("base", base).addValue("tech", orNullText(technique))
            .addValue("method", orNullText(method)).addValue("amount", treatmentAmount).addValue("regimeId", regimeId),
        Long.class);
    return n != null && n > 0;
  }

  /** {@code insert_relief_atu_regime}: {@code srar_seq}, user, SYSDATE, revision 1. */
  public long insertRegime(long applicationId, RegimeValues v, UserContext user) {
    Long id = jdbc.queryForObject("SELECT the.srar_seq.NEXTVAL FROM dual", new MapSqlParameterSource(), Long.class);
    if (id == null) throw new IllegalStateException("srar_seq returned no value");
    jdbc.update("INSERT INTO the.silv_relief_atu_regime (silv_relief_atu_regime_id, silv_relief_application_id,"
            + " silv_base_code, silv_technique_code, silv_method_code, silv_fund_srce_code, treatment_amount,"
            + " planned_treatment_cost, activity_licensee_id, entry_userid, entry_timestamp, update_userid,"
            + " update_timestamp, revision_count)"
            + " VALUES (:id, :appId, :base, :tech, :method, :fund, :amount, :cost, :licensee, :userid, SYSDATE,"
            + " :userid, SYSDATE, 1)",
        regimeValues(v).addValue("id", id).addValue("appId", applicationId).addValue("userid", user.userId()));
    return id;
  }

  /**
   * {@code update_relief_atu_regime}: {@code WHERE application AND regime}. Register R7 (Fix): with the regime's
   * revision; 0 rows is {@code record.modified:RESULTS_108_FRPAAPP,SAVE,SILV_RELIEF_ATU_REGIME}.
   */
  public void updateRegime(long applicationId, long regimeId, long revisionCount, RegimeValues v, UserContext user) {
    LockedWrite.update("the.silv_relief_atu_regime")
        .set("silv_base_code", v.base())
        .set("silv_technique_code", blankToNull(v.technique()))
        .set("silv_method_code", blankToNull(v.method()))
        .set("silv_fund_srce_code", blankToNull(v.fund()))
        .set("treatment_amount", v.treatmentAmount())
        .set("planned_treatment_cost", v.cost())
        .set("activity_licensee_id", blankToNull(v.licenseeId()))
        .where("silv_relief_application_id", applicationId)
        .where("silv_relief_atu_regime_id", regimeId)
        .revision(revisionCount)
        .by(user)
        .onConflict(RevisionCheck.modified("RESULTS_108_FRPAAPP", "SAVE", "SILV_RELIEF_ATU_REGIME"))
        .execute(jdbc);
  }

  /**
   * {@code remove_relief_atu_regime}. Register R7 (Fix): also keyed by the application and the revision; 0 rows is
   * {@code record.modified:RESULTS_108_FRPAAPP,DELETE,SILV_RELIEF_ATU_REGIME}.
   */
  public void deleteRegime(long applicationId, long regimeId, long revisionCount) {
    LockedWrite.delete("the.silv_relief_atu_regime")
        .where("silv_relief_atu_regime_id", regimeId)
        .where("silv_relief_application_id", applicationId)
        .revision(revisionCount)
        .onConflict(RevisionCheck.modified("RESULTS_108_FRPAAPP", "DELETE", "SILV_RELIEF_ATU_REGIME"))
        .execute(jdbc);
  }

  /** The writable regime columns. */
  public record RegimeValues(String base, String technique, String method, String fund, BigDecimal treatmentAmount,
      BigDecimal cost, String licenseeId) {}

  // ---------------------------------------------------------------- attachments

  public List<AttachmentRow> attachments(long applicationId) {
    return jdbc.query(ATTACHMENT_SELECT + " WHERE silv_relief_application_id = :id ORDER BY results_frpa_attachment_id",
        new MapSqlParameterSource("id", applicationId), (rs, i) -> attachment(rs));
  }

  public AttachmentRow attachment(long applicationId, long attachmentId) {
    List<AttachmentRow> r = jdbc.query(ATTACHMENT_SELECT
            + " WHERE results_frpa_attachment_id = :aid AND silv_relief_application_id = :id",
        new MapSqlParameterSource("id", applicationId).addValue("aid", attachmentId), (rs, i) -> attachment(rs));
    return r.isEmpty() ? null : r.get(0);
  }

  /**
   * MIME lookup of GET_ATTACHMENT_BLOB_FOR_UPDATE / CHANGE_ATTACHMENT:
   * {@code UPPER(mime_type_code) = UPPER(:code)}, first row, NULL when none.
   */
  public String mimeTypeCode(String code) {
    if (code == null || code.isEmpty()) return null;
    List<String> r = jdbc.queryForList("SELECT mime_type_code FROM the.mime_type_code"
        + " WHERE UPPER(mime_type_code) = UPPER(:c)", new MapSqlParameterSource("c", code), String.class);
    return r.isEmpty() ? null : r.get(0);
  }

  /**
   * GET_ATTACHMENT_BLOB_FOR_UPDATE's insert: {@code RESULTS_FRPA_ATTACHMENT_ID_SEQ}, the GUID (RAW(16) from its hex).
   * Legacy then re-saved the row through CHANGE_ATTACHMENT, leaving revision 2; one insert with revision 1 here.
   */
  public long insertAttachment(long applicationId, String name, String description, String mimeTypeCode, String guid,
      UserContext user) {
    Long id = jdbc.queryForObject("SELECT the.results_frpa_attachment_id_seq.NEXTVAL FROM dual",
        new MapSqlParameterSource(), Long.class);
    if (id == null) throw new IllegalStateException("results_frpa_attachment_id_seq returned no value");
    jdbc.update("INSERT INTO the.results_frpa_attachment (results_frpa_attachment_id, silv_relief_application_id,"
            + " attachment_name, attachment_description, mime_type_code, revision_count, entry_userid, entry_timestamp,"
            + " update_userid, update_timestamp, results_frpa_attachment_guid)"
            + " VALUES (:id, :appId, :name, :descr, :mime, 1, :userid, SYSDATE, :userid, SYSDATE, HEXTORAW(:guid))",
        new MapSqlParameterSource("id", id).addValue("appId", applicationId).addValue("name", name)
            .addValue("descr", blankToNull(description)).addValue("mime", mimeTypeCode).addValue("guid", guid)
            .addValue("userid", user.userId()));
    return id;
  }

  /**
   * CHANGE_ATTACHMENT: name, description, MIME code, (new) GUID, user, SYSDATE, revision + 1
   * {@code WHERE id AND application AND revision}; 0 rows is
   * {@code record.modified:RESULTS_108_FRPA_APP,CHANGE_ATTACHMENT,RESULTS_FRPA_ATTACHMENT}.
   */
  public void updateAttachment(long applicationId, long attachmentId, long revisionCount, String name,
      String description, String mimeTypeCode, String newGuid, UserContext user) {
    LockedWrite w = LockedWrite.update("the.results_frpa_attachment")
        .set("attachment_name", name)
        .set("attachment_description", blankToNull(description))
        .set("mime_type_code", mimeTypeCode);
    // RAW(16) from the 32 hex digits by Oracle's implicit HEXTORAW, as legacy's VARCHAR2 parameter did.
    if (newGuid != null) w.set("results_frpa_attachment_guid", newGuid);
    w.where("results_frpa_attachment_id", attachmentId)
        .where("silv_relief_application_id", applicationId)
        .revision(revisionCount)
        .by(user)
        .onConflict(RevisionCheck.modified("RESULTS_108_FRPA_APP", "CHANGE_ATTACHMENT", "RESULTS_FRPA_ATTACHMENT"))
        .execute(jdbc);
  }

  /**
   * REMOVE_ATTACHMENT: {@code WHERE id AND application AND revision}; 0 rows is
   * {@code record.modified:RESULTS_108_FRPA_APP,REMOVE_ATTACHMENT,RESULTS_FRPA_ATTACHMENT}.
   */
  public void deleteAttachment(long applicationId, long attachmentId, long revisionCount) {
    LockedWrite.delete("the.results_frpa_attachment")
        .where("results_frpa_attachment_id", attachmentId)
        .where("silv_relief_application_id", applicationId)
        .revision(revisionCount)
        .onConflict(RevisionCheck.modified("RESULTS_108_FRPA_APP", "REMOVE_ATTACHMENT", "RESULTS_FRPA_ATTACHMENT"))
        .execute(jdbc);
  }

  // ---------------------------------------------------------------- mapping

  private static MapSqlParameterSource values(AppValues v) {
    return new MapSqlParameterSource("atuId", v.atuId())
        .addValue("status", v.statusCode())
        .addValue("pre", blankToNull(v.preEventDate()))
        .addValue("post", blankToNull(v.postEventDate()))
        .addValue("amdOpeningId", v.amendmentOpeningId())
        .addValue("amdNo", v.openingAmendmentNumber())
        .addValue("relief", v.obligationReliefInd())
        .addValue("met", v.obligationMetInd())
        .addValue("cause", v.causeDamageInd())
        .addValue("induced", v.officiallyInducedErrorInd())
        .addValue("diligence", v.dueDiligenceInd())
        .addValue("auth", v.authorizationCheckedInd())
        .addValue("submittedDate", blankToNull(v.submittedDate()))
        .addValue("submittedBy", blankToNull(v.submittedByUserid()))
        .addValue("approvedDate", blankToNull(v.approvedDate()))
        .addValue("approvedBy", blankToNull(v.approvedByUserid()))
        .addValue("reject", blankToNull(v.rejectComment()));
  }

  private static MapSqlParameterSource regimeValues(RegimeValues v) {
    return new MapSqlParameterSource("base", v.base())
        .addValue("tech", blankToNull(v.technique()))
        .addValue("method", blankToNull(v.method()))
        .addValue("fund", blankToNull(v.fund()))
        .addValue("amount", v.treatmentAmount())
        .addValue("cost", v.cost())
        .addValue("licensee", blankToNull(v.licenseeId()));
  }

  private static AppRow app(ResultSet rs) throws SQLException {
    return new AppRow(rs.getLong("silv_relief_application_id"), rs.getLong("silv_relief_application_no"),
        nz(rs.getString("silv_relief_appl_status_code")), nz(rs.getString("status_desc")),
        rs.getLong("activity_treatment_unit_id"), rs.getLong("opening_id"), nz(rs.getString("silv_base_code")),
        nz(rs.getString("silv_technique_code")), nz(rs.getString("dist_desc")), nz(rs.getString("silv_system_code")),
        nz(rs.getString("silv_system_variant_code")), nz(rs.getString("silv_cut_phase_code")),
        nz(rs.getString("atu_start_date")), nz(rs.getString("atu_completion_date")),
        nz(rs.getString("treatment_amount")), rs.getObject("map_image_id", Long.class),
        nz(rs.getString("pre_date")), nz(rs.getString("post_date")), rs.getObject("amendment_opening_id", Long.class),
        rs.getObject("opening_amendment_number", Long.class), nz(rs.getString("obligation_relief_ind")),
        nz(rs.getString("obligation_met_ind")), nz(rs.getString("cause_damage_ind")),
        nz(rs.getString("officially_induced_error_ind")), nz(rs.getString("due_diligence_ind")),
        nz(rs.getString("authorization_checked_ind")), nz(rs.getString("submitted_date")),
        nz(rs.getString("submitted_by_userid")), nz(rs.getString("approved_date")),
        nz(rs.getString("approved_by_userid")), nz(rs.getString("reject_comment")), rs.getLong("revision_count"));
  }

  private static RegimeRow regime(ResultSet rs) throws SQLException {
    return new RegimeRow(rs.getLong("silv_relief_atu_regime_id"), rs.getLong("silv_relief_application_id"),
        nz(rs.getString("silv_base_code")), nz(rs.getString("silv_technique_code")),
        nz(rs.getString("silv_method_code")), nz(rs.getString("silv_fund_srce_code")), nz(rs.getString("silv_base")),
        nz(rs.getString("silv_technique")), nz(rs.getString("silv_method")), nz(rs.getString("silv_fund_source")),
        rs.getBigDecimal("treatment_amount"), rs.getBigDecimal("planned_treatment_cost"),
        nz(rs.getString("activity_licensee_id")), nz(rs.getString("entry_userid")), nz(rs.getString("update_userid")),
        rs.getLong("revision_count"), nz(rs.getString("update_ts")));
  }

  private static AttachmentRow attachment(ResultSet rs) throws SQLException {
    return new AttachmentRow(rs.getLong("results_frpa_attachment_id"), rs.getLong("silv_relief_application_id"),
        nz(rs.getString("attachment_name")), nz(rs.getString("attachment_description")),
        nz(rs.getString("mime_type_code")), nz(rs.getString("update_userid")), rs.getLong("revision_count"),
        rs.getString("guid"));
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }

  /** {@code DECODE(p, '', 'NULL', p)}. */
  static String orNullText(String s) {
    return s == null || s.isEmpty() ? "NULL" : s;
  }

  static String blankToNull(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
