package ca.bc.gov.nrs.results.api.opening.annualsilv;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.Row;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@code RESULTS_341_ANNUAL_SILV_ACCOMP} SQL (docs/legacy/plsql-catalog.md "RESULTS_341_ANNUAL_SILV_ACCOMP"; nr-results
 * {@code scripts/4.33.0/database-prod/pkg/RESULTS_341_ANNUAL_SILV_ACCOMP.PKS}). {@code SILV_ACTIVITY_SUMMARY} has no
 * audit trigger and the package wrote no audit event. SQL unverified against Oracle.
 */
@Repository
public class Annual341Dao {

  /**
   * {@code is_user_authorized.cur_file} and {@code get.cur_file} (the first row of either): the licence's 'A' client,
   * {@code harvest_sale.bcts_org_unit} / {@code sb_fund_ind}, region and acronym.
   */
  static final String FILE = "SELECT l.forest_file_id, l.client_number, l.client_locn_code, s.bcts_org_unit,"
      + " NVL(a.client_acronym, l.client_number) client_acronym, p.forest_region, s.sb_fund_ind"
      + " FROM the.forest_file_client l, the.prov_forest_use p, the.harvest_sale s, the.client_acronym a"
      + " WHERE p.forest_file_id = :file AND p.forest_file_id = l.forest_file_id"
      + " AND p.forest_file_id = s.forest_file_id (+) AND l.client_number = a.client_number (+)"
      + " AND l.forest_file_client_type_code = 'A'";

  /** {@code get}'s detail cursor. */
  static final String ROWS = "SELECT s.silv_base_code, s.silv_technique_code, s.silv_method_code,"
      + " s.silv_fund_srce_code,"
      + " s.silv_base_code || NVL2(b.description, ' - ', NULL) || b.description silv_base_code_desc,"
      + " s.silv_technique_code || NVL2(t.description, ' - ', NULL) || t.description silv_technique_code_desc,"
      + " s.silv_method_code || NVL2(m.description, ' - ', NULL) || m.description silv_method_code_desc,"
      + " s.silv_fund_srce_code || NVL2(f.description, ' - ', NULL) || f.description silv_fund_srce_code_desc,"
      + " s.treatment_area area, s.silv_activity_summary_id, s.revision_count"
      + " FROM the.silv_activity_summary s, the.silv_base_code b, the.silv_technique_code t,"
      + " the.silv_method_code m, the.silv_fund_srce_code f"
      + " WHERE s.fiscal_year = :fy AND s.forest_file_id = :file AND s.org_unit_no = :org"
      + " AND s.silv_base_code = b.silv_base_code (+) AND s.silv_technique_code = t.silv_technique_code (+)"
      + " AND s.silv_method_code = m.silv_method_code (+) AND s.silv_fund_srce_code = f.silv_fund_srce_code (+)"
      + " ORDER BY s.silv_base_code, s.silv_technique_code, s.silv_method_code, s.silv_fund_srce_code";

  /** One stored row (Update's code-expiry exemption, Delete's button rule and re-GET). */
  static final String ROW = "SELECT silv_activity_summary_id, org_unit_no, forest_file_id, fiscal_year,"
      + " silv_base_code, silv_technique_code, silv_method_code, silv_fund_srce_code, revision_count"
      + " FROM the.silv_activity_summary WHERE silv_activity_summary_id = :id";

  /** {@code validate_duplicates.cur_summ} (org unit not compared, as legacy). */
  static final String DUP_SUMMARY = "SELECT COUNT(1) FROM the.silv_activity_summary"
      + " WHERE forest_file_id = :file AND fiscal_year = :fy AND silv_base_code = :base"
      + " AND NVL(silv_technique_code, '!') = NVL(:tech, '!') AND NVL(silv_method_code, '!') = NVL(:method, '!')"
      + " AND silv_fund_srce_code = :fund AND silv_activity_summary_id != NVL(:id, -9999)";

  /**
   * {@code validate_duplicates.cur_atu}: a RESULTS ATU on any opening of the licence completed between Apr 1 of FY-1
   * and Mar 31 of FY (midnight, inclusive bounds as the BETWEEN).
   */
  static final String DUP_ATU = "SELECT COUNT(1) FROM the.cut_block_open_admin cboa, the.activity_treatment_unit a"
      + " WHERE cboa.forest_file_id = :file AND a.opening_id = cboa.opening_id AND a.results_ind = 'Y'"
      + " AND a.atu_completion_date BETWEEN :fyStart AND :fyEnd AND a.silv_base_code = :base"
      + " AND NVL(a.silv_technique_code, '!') = NVL(:tech, '!') AND NVL(a.silv_method_code, '!') = NVL(:method, '!')"
      + " AND a.silv_fund_srce_code = :fund";

  static final String NEXT_ID = "SELECT the.sas_seq.NEXTVAL FROM dual";

  /** {@code add}. */
  static final String INSERT = "INSERT INTO the.silv_activity_summary (silv_activity_summary_id, org_unit_no,"
      + " forest_file_id, fiscal_year, silv_base_code, silv_technique_code, silv_method_code, silv_fund_srce_code,"
      + " treatment_area, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
      + " VALUES (:id, :org, :file, :fy, :base, :tech, :method, :fund, :area, :user, SYSDATE, :user, SYSDATE, 1)";

  /**
   * {@code modify}. Hardened: the row must also belong to the screen's licence, district and fiscal year (the button
   * rule was evaluated for those); legacy matched the id and revision only.
   */
  static final String UPDATE = "UPDATE the.silv_activity_summary SET silv_base_code = :base,"
      + " silv_technique_code = :tech, silv_method_code = :method, silv_fund_srce_code = :fund,"
      + " treatment_area = :area, update_userid = :user, update_timestamp = SYSDATE,"
      + " revision_count = revision_count + 1"
      + " WHERE silv_activity_summary_id = :id AND revision_count = :rc"
      + " AND forest_file_id = :file AND org_unit_no = :org AND fiscal_year = :fy";

  /** {@code remove}. */
  static final String DELETE = "DELETE FROM the.silv_activity_summary"
      + " WHERE silv_activity_summary_id = :id AND revision_count = :rc";

  /** {@code RESULTS_GET_ACT_XREF_ID(base, technique, method)}: NULL technique / method match only NULL. */
  static final String ACT_XREF = "SELECT COUNT(1) FROM the.silv_activity_xref WHERE silv_base_code = :base";

  /** {@code RESULTS_VALID_BASE_FUND(base, fund)}. */
  static final String BASE_FUND = "SELECT COUNT(1) FROM the.silv_base_funding_xref"
      + " WHERE silv_base_code = :base AND silv_fund_srce_code = :fund";

  /** The licence's first 'A' client row, or null when the licence is not found. */
  public record FileFacts(String clientNumber, String clientLocnCode, String bctsOrgUnit, String clientAcronym,
      String forestRegion, String sbFundInd) {}

  /** A stored summary row. */
  public record StoredRow(long id, long orgUnitNo, String forestFileId, long fiscalYear, String baseCode,
      String techniqueCode, String methodCode, String fundSourceCode, long revisionCount) {}

  private final NamedParameterJdbcTemplate jdbc;

  public Annual341Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public FileFacts file(String forestFileId) {
    List<Map<String, Object>> rows = jdbc.queryForList(FILE, new MapSqlParameterSource("file", forestFileId));
    if (rows.isEmpty()) return null;
    Map<String, Object> r = rows.get(0);
    return new FileFacts(str(r.get("CLIENT_NUMBER")), str(r.get("CLIENT_LOCN_CODE")), str(r.get("BCTS_ORG_UNIT")),
        str(r.get("CLIENT_ACRONYM")), str(r.get("FOREST_REGION")), str(r.get("SB_FUND_IND")));
  }

  public List<Row> rows(long orgUnitNo, String forestFileId, long fiscalYear) {
    return jdbc.queryForList(ROWS, new MapSqlParameterSource("fy", fiscalYear).addValue("file", forestFileId)
        .addValue("org", orgUnitNo)).stream().map(r -> new Row(
            ((Number) r.get("SILV_ACTIVITY_SUMMARY_ID")).longValue(),
            nv(r.get("SILV_BASE_CODE")), nv(r.get("SILV_TECHNIQUE_CODE")), nv(r.get("SILV_METHOD_CODE")),
            nv(r.get("SILV_FUND_SRCE_CODE")), nv(r.get("SILV_BASE_CODE_DESC")),
            nv(r.get("SILV_TECHNIQUE_CODE_DESC")), nv(r.get("SILV_METHOD_CODE_DESC")),
            nv(r.get("SILV_FUND_SRCE_CODE_DESC")), nv(area(r.get("AREA"))),
            ((Number) r.get("REVISION_COUNT")).longValue()))
        .toList();
  }

  public StoredRow row(long id) {
    List<Map<String, Object>> rows = jdbc.queryForList(ROW, new MapSqlParameterSource("id", id));
    if (rows.isEmpty()) return null;
    Map<String, Object> r = rows.get(0);
    return new StoredRow(id, ((Number) r.get("ORG_UNIT_NO")).longValue(), str(r.get("FOREST_FILE_ID")),
        ((Number) r.get("FISCAL_YEAR")).longValue(), nv(r.get("SILV_BASE_CODE")),
        nv(r.get("SILV_TECHNIQUE_CODE")), nv(r.get("SILV_METHOD_CODE")), nv(r.get("SILV_FUND_SRCE_CODE")),
        ((Number) r.get("REVISION_COUNT")).longValue());
  }

  /** The activity values of a save, NULL for blanks (legacy passed "" which Oracle stores as NULL). */
  public record Activity(String base, String technique, String method, String fund, BigDecimal area) {}

  public boolean summaryDuplicate(String forestFileId, long fiscalYear, Activity a, Long id) {
    return count(DUP_SUMMARY, activity(a).addValue("file", forestFileId).addValue("fy", fiscalYear)
        .addValue("id", id)) > 0;
  }

  public boolean atuDuplicate(String forestFileId, long fiscalYear, Activity a) {
    return count(DUP_ATU, activity(a).addValue("file", forestFileId)
        .addValue("fyStart", Date.valueOf(LocalDate.of((int) fiscalYear - 1, 4, 1)))
        .addValue("fyEnd", Date.valueOf(LocalDate.of((int) fiscalYear, 3, 31)))) > 0;
  }

  public long insert(long orgUnitNo, String forestFileId, long fiscalYear, Activity a, String userId) {
    Long id = jdbc.getJdbcTemplate().queryForObject(NEXT_ID, Long.class);
    jdbc.update(INSERT, activity(a).addValue("id", id).addValue("org", orgUnitNo).addValue("file", forestFileId)
        .addValue("fy", fiscalYear).addValue("user", userId));
    return id;
  }

  public int update(long id, long revisionCount, long orgUnitNo, String forestFileId, long fiscalYear, Activity a,
      String userId) {
    return jdbc.update(UPDATE, activity(a).addValue("id", id).addValue("rc", revisionCount)
        .addValue("org", orgUnitNo).addValue("file", forestFileId).addValue("fy", fiscalYear)
        .addValue("user", userId));
  }

  public int delete(long id, long revisionCount) {
    return jdbc.update(DELETE, new MapSqlParameterSource("id", id).addValue("rc", revisionCount));
  }

  public boolean activityXrefExists(String base, String technique, String method) {
    StringBuilder sql = new StringBuilder(ACT_XREF);
    sql.append(technique == null ? " AND silv_technique_code IS NULL" : " AND silv_technique_code = :tech");
    sql.append(method == null ? " AND silv_method_code IS NULL" : " AND silv_method_code = :method");
    return count(sql.toString(), new MapSqlParameterSource("base", base).addValue("tech", technique)
        .addValue("method", method)) > 0;
  }

  public boolean baseFundValid(String base, String fund) {
    return count(BASE_FUND, new MapSqlParameterSource("base", base).addValue("fund", fund)) > 0;
  }

  private long count(String sql, MapSqlParameterSource p) {
    Number n = jdbc.queryForObject(sql, p, Number.class);
    return n == null ? 0 : n.longValue();
  }

  private static MapSqlParameterSource activity(Activity a) {
    return new MapSqlParameterSource("base", a.base()).addValue("tech", a.technique())
        .addValue("method", a.method()).addValue("fund", a.fund()).addValue("area", a.area());
  }

  private static String area(Object v) {
    if (v == null) return null;
    return OracleText.number(v instanceof BigDecimal b ? b : new BigDecimal(v.toString()));
  }

  private static String str(Object v) {
    return v == null ? null : v.toString();
  }

  private static String nv(Object v) {
    return v == null ? "" : v.toString();
  }
}
