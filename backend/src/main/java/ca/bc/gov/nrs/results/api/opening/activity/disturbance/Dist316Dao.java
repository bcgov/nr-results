package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Table-level SQL of {@code RESULTS_316_DISTURB_RSLTS} (nr-mof-db {@code PACKAGE_BODIES/V9.00811}),
 * {@code RESULTS_ACTIVITY.edit_disturbance} / {@code is_dup_activity} ({@code V9.00847} 75-157, 252-731) and the
 * standalone routines they call ({@code PROCEDURES/V7.02426 RESULTS_GET_PRIME_LICENCE},
 * {@code FUNCTIONS/V10.01461 RESULTS_GET_CBOA_ID}, {@code V10.01477 RESULTS_GET_SILV_SYS_XREF_ID}). No decisions.
 */
@Component
public class Dist316Dao {

  /** {@code get} (316 body 50-86): the ATU of the opening with its tenure. */
  static final String GET = "SELECT a.activity_licensee_id, a.silv_base_code, a.silv_technique_code,"
      + " a.silv_system_code, a.atu_completion_date, a.treatment_amount, a.results_ind, a.silv_system_variant_code,"
      + " a.silv_cut_phase_code, a.atu_start_date, a.disturbance_code, a.disturbance_completed_ind,"
      + " cboa.forest_file_id, cboa.cutting_permit_id, cboa.cut_block_id, a.revision_count"
      + " FROM the.activity_treatment_unit a, the.cut_block_open_admin cboa"
      + " WHERE a.opening_id = :opening AND a.activity_treatment_unit_id = :id"
      + " AND cboa.cut_block_open_admin_id(+) = a.cut_block_open_admin_id";
  static final String BASE_DESC = "SELECT description FROM the.silv_base_code WHERE silv_base_code = :code";
  /** 316 body 107-115: any link row (the comments themselves are not checked, unlike RESULTS_GET_COMMENT). */
  static final String COMMENT_LINKS =
      "SELECT COUNT(*) FROM the.activity_tu_comment_link WHERE activity_treatment_unit_id = :id";
  static final String OPENING_REVISION = "SELECT revision_count FROM the.opening WHERE opening_id = :id";
  static final String OPENING = "SELECT admin_district_no, open_category_code FROM the.opening WHERE opening_id = :id";
  /** {@code RESULTS_GET_PRIME_LICENCE}: the prime CBOA row (NO_DATA_FOUND handled, TOO_MANY_ROWS not). */
  static final String PRIME_LICENCE = "SELECT forest_file_id, cutting_permit_id, cut_block_id, timber_mark"
      + " FROM the.cut_block_open_admin WHERE opening_id = :id AND opening_prime_licence_ind = 'Y'";
  /** {@code RESULTS_GET_CBOA_ID}: NULL for no row or too many; a NULL block matches nothing. */
  static final String CBOA_ID = "SELECT cut_block_open_admin_id FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :file AND cut_block_id = :block AND cutting_permit_id = NVL(:cp, ' ')"
      + " AND opening_id = :opening";
  /** edit_disturbance rule 2. */
  static final String PROV_FOREST_USE = "SELECT COUNT('X') FROM the.prov_forest_use WHERE forest_file_id = :file";
  /** edit_disturbance rule 4 (the RESULTS_ACCUMU_TENURE_TEMP fallback is ESF-only: empty online). */
  static final String TENURE_COUNT = "SELECT COUNT('X') FROM the.cut_block_open_admin WHERE forest_file_id = :file"
      + " AND cut_block_id = :block AND cutting_permit_id = NVL(:cp, ' ') AND opening_id = :opening";
  /** edit_disturbance rule 7. */
  static final String XREF_TECHNIQUE = "SELECT COUNT(1) FROM the.silv_activity_xref"
      + " WHERE silv_base_code = :base AND silv_technique_code = :tech";
  /** {@code RESULTS_GET_SILV_SYS_XREF_ID}: variant null-safe, phase plain {@code =} (NULL never matches). */
  static final String SILV_SYS_XREF = "SELECT silv_system_xref_id FROM the.silv_system_xref"
      + " WHERE silv_system_code = :system AND NVL(silv_system_variant_code, '!') = NVL(:variant, '!')"
      + " AND silv_cut_phase_code = :phase";
  /** {@code is_dup_activity} online count (V9.00847 120-132), method NULL as edit_disturbance passes it. */
  static final String DUP_BASE = "SELECT COUNT('X') FROM the.activity_treatment_unit"
      + " WHERE opening_id = :opening AND silv_base_code = :base AND silv_method_code IS NULL";

  private final NamedParameterJdbcTemplate jdbc;

  public Dist316Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The 316 GET row (upper-case keys), or null. */
  public Map<String, Object> get(long openingId, long atuId) {
    List<Map<String, Object>> v =
        jdbc.queryForList(GET, new MapSqlParameterSource("opening", openingId).addValue("id", atuId));
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code SILV_BASE_CODE.description} (NO_DATA_FOUND unhandled in legacy: null here). */
  public String baseDescription(String base) {
    List<String> v = jdbc.queryForList(BASE_DESC, new MapSqlParameterSource("code", base), String.class);
    return v.isEmpty() ? null : v.get(0);
  }

  public boolean hasCommentLinks(long atuId) {
    return count(COMMENT_LINKS, new MapSqlParameterSource("id", atuId)) >= 1;
  }

  public Long openingRevision(long openingId) {
    List<Long> v = jdbc.queryForList(OPENING_REVISION, new MapSqlParameterSource("id", openingId), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** The opening's org unit (tombstone {@code p_new_org_unit_no}) and category; null when it does not exist. */
  public record OpeningInfo(Long orgUnitNo, String openCategoryCode) {}

  public OpeningInfo opening(long openingId) {
    List<OpeningInfo> v = jdbc.query(OPENING, new MapSqlParameterSource("id", openingId), (rs, i) -> {
      BigDecimal org = rs.getBigDecimal(1);
      return new OpeningInfo(org == null ? null : org.longValue(), rs.getString(2));
    });
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code RESULTS_GET_PRIME_LICENCE}: [file, cp, block] or null; two prime rows raise. */
  public String[] primeLicence(long openingId) {
    List<String[]> v = jdbc.query(PRIME_LICENCE, new MapSqlParameterSource("id", openingId),
        (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)});
    if (v.size() > 1) throw new IncorrectResultSizeDataAccessException(1, v.size());
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code RESULTS_GET_CBOA_ID(opening, file, cp, block)}. */
  public Long cboaId(long openingId, String file, String cp, String block) {
    if (file == null || block == null) return null;
    List<Long> v = jdbc.queryForList(CBOA_ID, tenure(openingId, file, cp, block), Long.class);
    return v.size() == 1 ? v.get(0) : null;
  }

  public boolean licenceExists(String file) {
    return count(PROV_FOREST_USE, new MapSqlParameterSource("file", file)) > 0;
  }

  /** Rule 4: {@code forest_file_id = :file AND cut_block_id = :block}: a NULL file or block counts 0. */
  public long tenureCount(long openingId, String file, String cp, String block) {
    if (file == null || block == null) return 0;
    return count(TENURE_COUNT, tenure(openingId, file, cp, block));
  }

  public boolean techniqueInXref(String base, String technique) {
    if (base == null) return false;
    return count(XREF_TECHNIQUE, new MapSqlParameterSource("base", base).addValue("tech", technique)) > 0;
  }

  /** {@code effective_date <= SYSDATE AND expiry_date >= SYSDATE} on one code table. */
  public boolean codeEffective(String table, String column, String code) {
    if (!List.of("disturbance_code", "silv_system_code", "silv_system_variant_code", "silv_cut_phase_code")
        .contains(table) || !table.equals(column)) {
      throw new IllegalArgumentException("Unknown code table " + table);
    }
    String sql = "SELECT COUNT('X') FROM the." + table + " WHERE " + column + " = :code"
        + " AND effective_date <= SYSDATE AND expiry_date >= SYSDATE";
    return count(sql, new MapSqlParameterSource("code", code)) > 0;
  }

  /** {@code RESULTS_GET_SILV_SYS_XREF_ID(...) IS NOT NULL}; NO_DATA_FOUND handled, TOO_MANY_ROWS raises. */
  public boolean silvSystemXrefExists(String system, String variant, String phase) {
    if (system == null || phase == null) return false;
    List<Long> v = jdbc.queryForList(SILV_SYS_XREF, new MapSqlParameterSource("system", system)
        .addValue("variant", variant).addValue("phase", phase), Long.class);
    if (v.size() > 1) throw new IncorrectResultSizeDataAccessException(1, v.size());
    return !v.isEmpty();
  }

  /**
   * {@code is_dup_activity}'s count of current ATUs: null-safe technique, amount and completion date (the
   * completion branch also requires {@code results_ind = :ind}); only the actual columns are compared.
   */
  public long duplicateCount(long openingId, String base, String technique, BigDecimal amount,
      LocalDate completion, String resultsInd) {
    return count(duplicateSql(technique == null, amount == null, completion == null),
        new MapSqlParameterSource("opening", openingId).addValue("base", base).addValue("tech", technique)
            .addValue("amount", amount).addValue("completion", completion == null ? null : Date.valueOf(completion))
            .addValue("ind", resultsInd));
  }

  static String duplicateSql(boolean techniqueNull, boolean amountNull, boolean completionNull) {
    return DUP_BASE
        + (techniqueNull ? " AND silv_technique_code IS NULL" : " AND silv_technique_code = :tech")
        + (amountNull ? " AND treatment_amount IS NULL" : " AND treatment_amount = :amount")
        + (completionNull ? " AND atu_completion_date IS NULL"
            : " AND atu_completion_date = :completion AND results_ind = :ind");
  }

  private static MapSqlParameterSource tenure(long openingId, String file, String cp, String block) {
    return new MapSqlParameterSource("opening", openingId).addValue("file", file).addValue("cp", cp)
        .addValue("block", block);
  }

  private long count(String sql, MapSqlParameterSource p) {
    List<Long> v = jdbc.queryForList(sql, p, Long.class);
    return v.isEmpty() || v.get(0) == null ? 0 : v.get(0);
  }
}
