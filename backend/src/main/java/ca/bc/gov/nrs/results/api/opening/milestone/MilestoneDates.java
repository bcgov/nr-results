package ca.bc.gov.nrs.results.api.opening.milestone;

import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * {@code RESULTS_MILESTONES.CALCULATE_DATA} (nr-mof-db {@code PACKAGE_BODIES/V9.00869__RESULTS_MILESTONES.sql}
 * lines 421-571): the anchor (offset) date of the opening category's compliance-date rule, and the due dates from
 * it and the milestone's early/late offset years with Oracle {@code ADD_MONTHS}. Shared by every caller of
 * CALCULATE_DATA (301 OPENING_CATEGORY, RESULTS_DELETE_OPENING's UPDATE_OPENING_MILESTONES, 311 milestones).
 */
public final class MilestoneDates {

  /** The opening's category. */
  public static final String OPEN_CATEGORY = "SELECT open_category_code FROM the.opening WHERE opening_id = :id";
  /** The category's compliance-date rule: the first RESULTS_OPEN_CTGRY_MLSTNE_XRF row (no ORDER BY, as legacy). */
  public static final String DATE_RULE =
      "SELECT results_cmplnce_date_rule_id FROM the.results_open_ctgry_mlstne_xrf"
          + " WHERE open_category_code = :category";
  /** {@code c_harvest}: the first RESULTS disturbance start. */
  public static final String ANCHOR_HARVEST =
      "SELECT TO_CHAR(MIN(a.atu_start_date), 'YYYY-MM-DD') FROM the.activity_treatment_unit a"
          + " WHERE a.opening_id = :id AND a.silv_base_code = 'DN' AND a.results_ind = 'Y'";
  /** {@code c_harvest_nr} / {@code c_handover}: the last RESULTS disturbance completion. */
  public static final String ANCHOR_HARVEST_NR =
      "SELECT TO_CHAR(MAX(a.atu_completion_date), 'YYYY-MM-DD') FROM the.activity_treatment_unit a"
          + " WHERE a.opening_id = :id AND a.silv_base_code = 'DN' AND a.results_ind = 'Y'";
  /** {@code c_approve}: the opening's approval date. */
  public static final String ANCHOR_APPROVE =
      "SELECT TO_CHAR(approve_date, 'YYYY-MM-DD') FROM the.opening WHERE opening_id = :id";
  /** {@code c_non_su}: the first non-SU activity completed after 1995-06-15 (any results_ind). */
  public static final String ANCHOR_NON_SU =
      "SELECT TO_CHAR(MIN(atu_completion_date), 'YYYY-MM-DD') FROM the.activity_treatment_unit"
          + " WHERE opening_id = :id AND silv_base_code <> 'SU' AND atu_completion_date > DATE '1995-06-15'";

  private MilestoneDates() {}

  /** The two due dates; either may be null. */
  public record Due(LocalDate early, LocalDate late) {}

  /**
   * The anchor query of each compliance-date rule (cursors c_harvest, c_harvest_nr, c_handover, c_approve,
   * c_non_su); HARVEST uses the last completion for NR. Null for no / an unknown rule.
   */
  public static String anchorSql(String rule, String type) {
    if (rule == null) return null;
    return switch (rule) {
      case "HARVEST" -> "NR".equals(type) ? ANCHOR_HARVEST_NR : ANCHOR_HARVEST;
      case "HANDOVER" -> ANCHOR_HARVEST_NR;
      case "APPROVE" -> ANCHOR_APPROVE;
      case "NON-SU" -> ANCHOR_NON_SU;
      default -> null;
    };
  }

  /**
   * CALCULATE_DATA's anchor: the opening's category, its first date rule, the rule's date (the day; the anchor
   * query runs for PH too, as legacy). Null when any step finds nothing.
   */
  public static LocalDate anchorDate(NamedParameterJdbcTemplate jdbc, long openingId, String type) {
    MapSqlParameterSource id = new MapSqlParameterSource("id", openingId);
    String category = first(jdbc.queryForList(OPEN_CATEGORY, id, String.class));
    String rule = category == null ? null
        : first(jdbc.queryForList(DATE_RULE, new MapSqlParameterSource("category", category), String.class));
    String sql = anchorSql(rule, type);
    String text = sql == null ? null : first(jdbc.queryForList(sql, id, String.class));
    return text == null ? null : LocalDate.parse(text);
  }

  /**
   * Offset date NULL: both NULL. PH: both NULL. RG: no early date, late = offset + late years.
   * Any other type (FG, NR): early = offset + early years, late = offset + late years.
   * A NULL number of years gives a NULL date ({@code ADD_MONTHS(d, NULL)}).
   */
  public static Due due(String type, LocalDate offset, Integer earlyYears, Integer lateYears) {
    if (offset == null) return new Due(null, null);
    if ("PH".equals(type)) return new Due(null, null);
    if ("RG".equals(type)) return new Due(null, addYears(offset, lateYears));
    return new Due(addYears(offset, earlyYears), addYears(offset, lateYears));
  }

  /** {@code ADD_MONTHS(d, years * 12)}; NULL date or years give NULL. */
  public static LocalDate addYears(LocalDate d, Integer years) {
    return d == null || years == null ? null : addMonths(d, years * 12);
  }

  /**
   * Oracle {@code ADD_MONTHS}: when {@code d} is the last day of its month the result is
   * the last day of the target month (2019-02-28 + 12 = 2020-02-29); otherwise the same
   * day, clamped to the target month's length.
   */
  public static LocalDate addMonths(LocalDate d, int months) {
    LocalDate r = d.plusMonths(months);
    if (d.getDayOfMonth() == d.lengthOfMonth()) return r.withDayOfMonth(r.lengthOfMonth());
    return r;
  }

  private static <T> T first(List<T> l) {
    return l == null || l.isEmpty() ? null : l.get(0);
  }
}
