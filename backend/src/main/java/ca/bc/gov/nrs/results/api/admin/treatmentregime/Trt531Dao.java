package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@code RESULTS_531_TRMT_REG_ACT} reads (get, c_disturb, copy's activity cursor, {@code RESULTS_OPENING.GET_NAR_AREA})
 * and the TREATMENT_REGIME_ACTIVITY writes of {@code RESULTS_TREAT_REGIME_ACTIVITY} add / change / remove (nr-mof-db
 * PACKAGE_BODIES V9.00840, V9.00900). TREATMENT_REGIME_ACTIVITY has no audit trigger: nothing is audited.
 */
@Repository
public class Trt531Dao {

  /** The header (V9.00840 body 59-81): TREATMENT_REGIME joined to ORG_UNIT. */
  record Header(long treatmentRegimeId, String treatmentRegimeName, Long orgUnitNo, String orgUnitDesc,
      String bgcZoneCode, String bgcSubzoneCode, String bgcVariant, String bgcPhase, String becSiteSeriesCd,
      String becSiteSeriesPhaseCd, String becSeral, long revisionCount) {}

  /** One TREATMENT_REGIME_ACTIVITY row with the xref unit cost. */
  record Row(long treatmentRegimeActivityId, long treatmentRegimeId, Integer offsetYears, String base,
      String technique, String method, String objective1, String objective2, String objective3, long revisionCount,
      BigDecimal estimatedUnitCost) {}

  static final String HEADER = "SELECT tr.treatment_regime_id, tr.treatment_regime_name, tr.org_unit_no,"
      + " o.org_unit_code || ' - ' || o.org_unit_name AS org_unit_desc, tr.bgc_zone_code, tr.bgc_subzone_code,"
      + " tr.bgc_variant, tr.bgc_phase, tr.bec_site_series AS bec_site_series_cd,"
      + " tr.bec_site_type AS bec_site_series_phase_cd, tr.bec_seral, tr.revision_count"
      + " FROM the.treatment_regime tr, the.org_unit o"
      + " WHERE tr.treatment_regime_id = :id AND o.org_unit_no = tr.org_unit_no";

  /** {@code p_trmt_act_cursor}: INNER join to the xref (activities without an xref row are not listed). */
  static final String ACTIVITIES = "SELECT tra.treatment_regime_activity_id, tra.treatment_regime_id,"
      + " tra.activity_start_offset_years, tra.silv_base_code, tra.silv_method_code, tra.silv_objective_code_1,"
      + " tra.silv_objective_code_2, tra.silv_objective_code_3, tra.silv_technique_code, tra.revision_count,"
      + " cst.estimated_unit_cost"
      + " FROM the.treatment_regime_activity tra, the.silv_activity_xref cst"
      + " WHERE tra.treatment_regime_id = :id AND cst.silv_base_code = tra.silv_base_code"
      + " AND NVL(cst.silv_technique_code, ' ') = NVL(tra.silv_technique_code, ' ')"
      + " AND NVL(cst.silv_method_code, ' ') = NVL(tra.silv_method_code, ' ')"
      // Legacy: ORDER BY offset, base; the id is a tie-breaker for a stable order (R21).
      + " ORDER BY tra.activity_start_offset_years, tra.silv_base_code, tra.treatment_regime_activity_id";

  /** {@code copy}'s {@code c_treat_act}: every activity of the regime, no xref join. */
  static final String COPY_ACTIVITIES = "SELECT tra.treatment_regime_activity_id, tra.treatment_regime_id,"
      + " tra.activity_start_offset_years, tra.silv_base_code, tra.silv_method_code, tra.silv_objective_code_1,"
      + " tra.silv_objective_code_2, tra.silv_objective_code_3, tra.silv_technique_code, tra.revision_count,"
      + " NULL AS estimated_unit_cost FROM the.treatment_regime_activity tra WHERE tra.treatment_regime_id = :id"
      // Legacy had no ORDER BY (database order); creation order is used so ACTIVITY_TU_SEQ_NO is deterministic.
      + " ORDER BY tra.treatment_regime_activity_id";

  /** {@code c_disturb} (V9.00840 body 8-23). */
  static final String DISTURB = "SELECT max_disturb_start_date, atu_completion_date AS max_disturb_end_date,"
      + " atu_start_date AS matching_disturb_start_date FROM ("
      + " SELECT ROW_NUMBER() OVER (ORDER BY atu_completion_date DESC NULLS LAST, activity_treatment_unit_id) rn,"
      + " MAX(atu_start_date) OVER () max_disturb_start_date, atu_completion_date, atu_start_date"
      + " FROM the.activity_treatment_unit WHERE opening_id = :opening AND silv_base_code = 'DN') WHERE rn = 1";

  private final NamedParameterJdbcTemplate jdbc;

  public Trt531Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The header row, or null (legacy: an empty bean and "No records found."). */
  public Header header(long regimeId) {
    List<Header> l = jdbc.query(HEADER, id(regimeId), (rs, i) -> {
      long orgNo = rs.getLong("org_unit_no");
      Long org = rs.wasNull() ? null : orgNo;
      return new Header(rs.getLong("treatment_regime_id"), Trt530Dao.s(rs, "treatment_regime_name"), org,
          Trt530Dao.s(rs, "org_unit_desc"), Trt530Dao.s(rs, "bgc_zone_code"), Trt530Dao.s(rs, "bgc_subzone_code"),
          Trt530Dao.s(rs, "bgc_variant"), Trt530Dao.s(rs, "bgc_phase"), Trt530Dao.s(rs, "bec_site_series_cd"),
          Trt530Dao.s(rs, "bec_site_series_phase_cd"), Trt530Dao.s(rs, "bec_seral"), rs.getLong("revision_count"));
    });
    return l.isEmpty() ? null : l.get(0);
  }

  /** The listed activities (xref inner join, ordered). */
  public List<Row> activities(long regimeId) {
    return jdbc.query(ACTIVITIES, id(regimeId), (rs, i) -> row(rs));
  }

  /** Every activity of the regime, as COPY reads them. */
  public List<Row> activitiesForCopy(long regimeId) {
    return jdbc.query(COPY_ACTIVITIES, id(regimeId), (rs, i) -> row(rs));
  }

  /** One activity of the regime (scoped to the regime), or null. */
  public Map<String, Object> activityRow(long regimeId, long activityId) {
    List<Map<String, Object>> l = jdbc.queryForList("SELECT * FROM the.treatment_regime_activity"
        + " WHERE treatment_regime_activity_id = :aid AND treatment_regime_id = :id",
        id(regimeId).addValue("aid", activityId));
    return l.isEmpty() ? null : l.get(0);
  }

  /** {@code c_disturb} for an opening: {@link Trt531Dates.Disturbance#NONE} when it has no DN activity. */
  public Trt531Dates.Disturbance disturbance(long openingId) {
    List<Trt531Dates.Disturbance> l = jdbc.query(DISTURB, new MapSqlParameterSource("opening", openingId),
        (rs, i) -> Trt531Dates.Disturbance.of(date(rs, "max_disturb_end_date"), date(rs,
            "matching_disturb_start_date"), date(rs, "max_disturb_start_date")));
    return l.isEmpty() ? Trt531Dates.Disturbance.NONE : l.get(0);
  }

  /** {@code RESULTS_OPENING.GET_NAR_AREA}: NVL(SUM(stocking_standard_unit.net_area), 0). */
  public BigDecimal narArea(long openingId) {
    BigDecimal v = jdbc.queryForObject("SELECT NVL(SUM(net_area), 0) FROM the.stocking_standard_unit"
        + " WHERE opening_id = :id", id(openingId), BigDecimal.class);
    return v == null ? BigDecimal.ZERO : v;
  }

  /** {@code RESULTS_TREAT_REGIME_ACTIVITY.add}: {@code trega_seq.NEXTVAL}, revision 1. */
  public long insert(long regimeId, int offset, String base, String technique, String method, String o1, String o2,
      String o3, UserContext user) {
    Long aid = jdbc.getJdbcTemplate().queryForObject("SELECT the.trega_seq.NEXTVAL FROM dual", Long.class);
    jdbc.update("INSERT INTO the.treatment_regime_activity (treatment_regime_activity_id, treatment_regime_id,"
            + " activity_start_offset_years, silv_base_code, silv_technique_code, silv_method_code,"
            + " silv_objective_code_1, silv_objective_code_2, silv_objective_code_3, " + AuditColumns.INSERT_COLUMNS
            + ") VALUES (:aid, :id, :offset, :base, :tech, :method, :o1, :o2, :o3, " + AuditColumns.INSERT_VALUES
            + ")",
        AuditColumns.forInsert(user).addValue("aid", aid).addValue("id", regimeId).addValue("offset", offset)
            .addValue("base", base).addValue("tech", technique).addValue("method", method).addValue("o1", o1)
            .addValue("o2", o2).addValue("o3", o3));
    return aid;
  }

  /**
   * {@code RESULTS_TREAT_REGIME_ACTIVITY.change}: SAVE set every column, so all are written; revision checked
   * ({@code record.modified2}). Scoped to the regime (legacy updated by activity id only).
   */
  public void update(long regimeId, long activityId, long revisionCount, int offset, String base, String technique,
      String method, String o1, String o2, String o3, UserContext user) {
    LockedWrite.update("the.treatment_regime_activity")
        .set("activity_start_offset_years", offset)
        .set("silv_base_code", base)
        .set("silv_technique_code", technique)
        .set("silv_method_code", method)
        .set("silv_objective_code_1", o1)
        .set("silv_objective_code_2", o2)
        .set("silv_objective_code_3", o3)
        .where("treatment_regime_activity_id", activityId)
        .where("treatment_regime_id", regimeId)
        .revision(revisionCount)
        .by(user)
        .execute(jdbc);
  }

  /** {@code RESULTS_TREAT_REGIME_ACTIVITY.remove}: DELETE with the revision check, scoped to the regime. */
  public void delete(long regimeId, long activityId, long revisionCount) {
    LockedWrite.delete("the.treatment_regime_activity")
        .where("treatment_regime_activity_id", activityId)
        .where("treatment_regime_id", regimeId)
        .revision(revisionCount)
        .execute(jdbc);
  }

  /** {@code TO_CHAR(n,'FM$9,999,990.00')}: NULL is ""; rounds half away from zero; too wide is all '#'. */
  static String unitCost(BigDecimal v) {
    if (v == null) return "";
    BigDecimal r = v.setScale(2, RoundingMode.HALF_UP);
    if (r.abs().compareTo(new BigDecimal("9999999.99")) > 0) return "#".repeat(14);
    DecimalFormat f = new DecimalFormat("$#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT));
    f.setRoundingMode(RoundingMode.HALF_UP);
    return f.format(r);
  }

  private static Row row(ResultSet rs) throws SQLException {
    int off = rs.getInt("activity_start_offset_years");
    Integer offset = rs.wasNull() ? null : off;
    return new Row(rs.getLong("treatment_regime_activity_id"), rs.getLong("treatment_regime_id"), offset,
        Trt530Dao.s(rs, "silv_base_code"), Trt530Dao.s(rs, "silv_technique_code"), Trt530Dao.s(rs,
            "silv_method_code"), Trt530Dao.s(rs, "silv_objective_code_1"), Trt530Dao.s(rs, "silv_objective_code_2"),
        Trt530Dao.s(rs, "silv_objective_code_3"), rs.getLong("revision_count"), rs.getBigDecimal("estimated_unit_cost"));
  }

  private static LocalDate date(ResultSet rs, String col) throws SQLException {
    Date d = rs.getDate(col);
    return d == null ? null : d.toLocalDate();
  }

  private static MapSqlParameterSource id(long id) {
    return new MapSqlParameterSource("id", id);
  }
}
