package ca.bc.gov.nrs.results.api.opening.amalgamation;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationView.OpeningRow;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Reads of {@code RESULTS_210_AMALG_APP} ({@code GET}, {@code GET_MILESTONE_INFORMATION}, the APPROVE tail; nr-mof-db
 * {@code PACKAGE_BODIES/V9.00795__RESULTS_210_AMALG_APP.sql}), keyed by the amalgamation id instead of an opening id.
 */
@Component
public class AmalgamationDao {

  /**
   * The header from the new opening (legacy GET's "opening is the new opening" branch): amalgamation, new opening,
   * its district and prime tenure (the dummy row of an online request).
   */
  static final String HEADER = "SELECT oa.opening_amalgamation_id, oa.opening_id new_opening_id,"
      + " oa.xml_submission_ind, TO_CHAR(o.entry_timestamp, 'YYYY-MM-DD') submission_date,"
      + " o.entry_userid submitted_by, o.opening_status_code, ou.org_unit_no, ou.org_unit_code, ou.org_unit_name,"
      + " TO_CHAR(cboa.disturbance_start_date, 'YYYY-MM-DD') act_harv_start_dt"
      + " FROM the.opening_amalgamation oa, the.opening o, the.org_unit ou, the.cut_block_open_admin cboa"
      + " WHERE oa.opening_amalgamation_id = :id AND o.opening_id = oa.opening_id"
      + " AND ou.org_unit_no (+) = o.geo_district_no"
      + " AND cboa.opening_id (+) = oa.opening_id AND cboa.opening_prime_licence_ind (+) = 'Y'"
      + " ORDER BY cboa.cut_block_open_admin_id";
  /** {@code p_amg_opening_gross_area}: every tenure row (prime or not) of every child. */
  static final String GROSS_AREA = "SELECT SUM(NVL(cboa.opening_gross_area, 0))"
      + " FROM the.cut_block_open_admin cboa, the.amalgamated_opening ao"
      + " WHERE cboa.opening_id = ao.opening_id AND ao.opening_amalgamation_id = :id";
  /** The {@code p_results} cursor: children with a prime tenure, primary first. */
  static final String CHILDREN = "SELECT cboa.opening_id, ao.primary_opening_ind,"
      + " NVL(cboa.opening_gross_area, 0) opening_gross_area, cboa.disturbance_start_date"
      + " FROM the.cut_block_open_admin cboa, the.amalgamated_opening ao"
      + " WHERE ao.opening_amalgamation_id = :id AND cboa.opening_id = ao.opening_id"
      + " AND cboa.opening_prime_licence_ind = 'Y' ORDER BY ao.primary_opening_ind DESC, cboa.opening_id";
  /** {@code GET_MILESTONE_INFORMATION}'s aggregate, all three types at once. */
  static final String MILESTONES = "SELECT sm.silv_milestone_type_code type_code, COUNT(sm.declared_date) declared,"
      + " COUNT(1) total, MAX(sm.declared_date) max_declared, MAX(sm.due_late_date) max_due_late,"
      + " MAX(sm.late_offset_years) max_late_offset"
      + " FROM the.stocking_standard_unit ssu, the.stocking_milestone sm"
      + " WHERE ssu.opening_id = :id AND ssu.stocking_standard_unit_id = sm.stocking_standard_unit_id"
      + " AND sm.silv_milestone_type_code IN ('PH', 'RG', 'FG') GROUP BY sm.silv_milestone_type_code";
  /** APPROVE: {@code p_licence_no / p_cutting_permit / p_cut_block} of the new opening's prime tenure. */
  static final String PRIME_TENURE = "SELECT forest_file_id, cutting_permit_id, cut_block_id"
      + " FROM the.cut_block_open_admin WHERE opening_id = :id AND opening_prime_licence_ind = 'Y'";
  /** APPROVE / EMAIL: {@code MAX(results_audit_event_id)} of an opening. */
  static final String LATEST_EVENT = "SELECT MAX(results_audit_event_id) FROM the.results_audit_event"
      + " WHERE opening_id = :id";

  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
  private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");

  private final NamedParameterJdbcTemplate jdbc;

  public AmalgamationDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The header row (upper-case columns), or null when the amalgamation no longer exists. */
  public Map<String, Object> header(long amalgamationId) {
    List<Map<String, Object>> rows = jdbc.queryForList(HEADER, id(amalgamationId));
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** {@code TO_CHAR(SUM(...))}; null with no tenure rows. */
  public String grossArea(long amalgamationId) {
    return OracleText.number(jdbc.queryForObject(GROSS_AREA, id(amalgamationId), BigDecimal.class));
  }

  /** The "Amalgamation List". */
  public List<OpeningRow> children(long amalgamationId) {
    return jdbc.queryForList(CHILDREN, id(amalgamationId)).stream().map(r -> {
      long openingId = ((Number) r.get("OPENING_ID")).longValue();
      Map<String, String> ms = milestoneInformation(openingId);
      return new OpeningRow(openingId, OracleText.number((BigDecimal) r.get("OPENING_GROSS_AREA")),
          day(r.get("DISTURBANCE_START_DATE")), ms.get("PH"), ms.get("RG"), ms.get("FG"),
          (String) r.get("PRIMARY_OPENING_IND"));
    }).toList();
  }

  /**
   * {@code GET_MILESTONE_INFORMATION(opening, type)} for PH, RG and FG: the latest declared date when every SU has
   * it declared; otherwise (RG / FG only) the latest due-late date as {@code YYYY-MM}, else the latest late offset.
   * No milestone of a type gives null.
   */
  public Map<String, String> milestoneInformation(long openingId) {
    Map<String, String> out = new HashMap<>();
    for (Map<String, Object> r : jdbc.queryForList(MILESTONES, id(openingId))) {
      String type = (String) r.get("TYPE_CODE");
      out.put(type, milestoneText(type, ((Number) r.get("DECLARED")).longValue(),
          ((Number) r.get("TOTAL")).longValue(), r.get("MAX_DECLARED"), r.get("MAX_DUE_LATE"),
          r.get("MAX_LATE_OFFSET")));
    }
    return out;
  }

  static String milestoneText(String type, long declared, long total, Object maxDeclared, Object maxDueLate,
      Object maxLateOffset) {
    if (total == declared) return day(maxDeclared);
    if ("PH".equals(type)) return null;
    if (maxDueLate != null) return format(maxDueLate, MONTH);
    return maxLateOffset == null ? null : OracleText.number(new BigDecimal(maxLateOffset.toString()));
  }

  /** The new opening's prime tenure for the e-mail (legacy ignored errors: null values). */
  public Map<String, Object> primeTenure(long openingId) {
    List<Map<String, Object>> rows = jdbc.queryForList(PRIME_TENURE, id(openingId));
    return rows.size() == 1 ? rows.get(0) : Map.of();
  }

  /** {@code MAX(results_audit_event_id)} of the opening, or null. */
  public Long latestAuditEvent(long openingId) {
    return jdbc.queryForObject(LATEST_EVENT, id(openingId), Long.class);
  }

  static String day(Object date) {
    return format(date, DAY);
  }

  private static String format(Object date, DateTimeFormatter f) {
    if (date == null) return null;
    if (date instanceof Timestamp t) return t.toLocalDateTime().format(f);
    if (date instanceof java.sql.Date d) return d.toLocalDate().format(f);
    if (date instanceof java.time.temporal.TemporalAccessor t) return f.format(t);
    return date.toString();
  }

  private static MapSqlParameterSource id(long id) {
    return new MapSqlParameterSource("id", id);
  }
}
