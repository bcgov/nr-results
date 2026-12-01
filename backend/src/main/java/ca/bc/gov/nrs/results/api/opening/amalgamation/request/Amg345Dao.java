package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationDao;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.Opening;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads of {@code RESULTS_345_OPEN_AMALG.get} (nr-results {@code scripts/4.33.0/database-prod/pkg/RESULTS_345_OPEN_AMALG.PKS};
 * docs/legacy/plsql-catalog.md "RESULTS_345_OPEN_AMALG"). The milestone texts reuse the RESULTS210 port of the same
 * aggregate ({@link AmalgamationDao#milestoneInformation}). SQL unverified against Oracle.
 */
@Repository
public class Amg345Dao {

  /** The opening's admin district (the tombstone's {@code p_org_unit_no}) and status. */
  static final String OPENING = "SELECT opening_id, admin_district_no, opening_status_code FROM the.opening"
      + " WHERE opening_id = :id";

  /** {@code get}: {@code disturbance_start_date, NVL(opening_gross_area, 0)} of the prime tenure. */
  static final String PRIME = "SELECT disturbance_start_date, NVL(opening_gross_area, 0) opening_gross_area"
      + " FROM the.cut_block_open_admin WHERE opening_id = :id AND opening_prime_licence_ind = 'Y'";

  /** Submit: the listed openings, locked for the rest of the transaction. */
  static final String LOCK = "SELECT opening_id, admin_district_no, opening_status_code FROM the.opening"
      + " WHERE opening_id IN (:ids) FOR UPDATE";

  /** An opening's district and status. */
  public record Facts(long openingId, Long adminDistrictNo, String statusCode) {}

  private final NamedParameterJdbcTemplate jdbc;
  private final AmalgamationDao amalgamations;

  public Amg345Dao(NamedParameterJdbcTemplate jdbc, AmalgamationDao amalgamations) {
    this.jdbc = jdbc;
    this.amalgamations = amalgamations;
  }

  /** The opening's district and status, or null when it no longer exists. */
  public Facts facts(long openingId) {
    List<Map<String, Object>> rows = jdbc.queryForList(OPENING, new MapSqlParameterSource("id", openingId));
    return rows.isEmpty() ? null : facts(rows.get(0));
  }

  /** {@code SELECT ... FOR UPDATE} of the openings, by id. */
  public Map<Long, Facts> lock(List<Long> openingIds) {
    Map<Long, Facts> out = new LinkedHashMap<>();
    for (Map<String, Object> r : jdbc.queryForList(LOCK, new MapSqlParameterSource("ids", openingIds))) {
      Facts f = facts(r);
      out.put(f.openingId(), f);
    }
    return out;
  }

  /**
   * {@code MAINLINE('GET')} after the tombstone: the opening's row for the grid. Legacy's {@code SELECT ... INTO} of
   * the prime tenure raised NO_DATA_FOUND (an Oracle error page) for an opening without one; here the area and date
   * are blank.
   */
  public Opening opening(Facts f) {
    List<Map<String, Object>> prime = jdbc.queryForList(PRIME, new MapSqlParameterSource("id", f.openingId()));
    String area = null;
    String start = null;
    if (!prime.isEmpty()) {
      Object a = prime.get(0).get("OPENING_GROSS_AREA");
      area = a == null ? null : OracleText.number(a instanceof BigDecimal b ? b : new BigDecimal(a.toString()));
      start = day(prime.get(0).get("DISTURBANCE_START_DATE"));
    }
    Map<String, String> ms = amalgamations.milestoneInformation(f.openingId());
    return new Opening(f.openingId(), f.adminDistrictNo(), f.statusCode(), area, start, ms.get("PH"), ms.get("RG"),
        ms.get("FG"));
  }

  private static Facts facts(Map<String, Object> r) {
    Object d = r.get("ADMIN_DISTRICT_NO");
    return new Facts(((Number) r.get("OPENING_ID")).longValue(), d == null ? null : ((Number) d).longValue(),
        (String) r.get("OPENING_STATUS_CODE"));
  }

  /** {@code CONVERT_TO_CHAR(date)} for a date-only value: {@code YYYY-MM-DD}. */
  static String day(Object date) {
    if (date == null) return null;
    if (date instanceof Timestamp t) return t.toLocalDateTime().toLocalDate().toString();
    if (date instanceof java.sql.Date d) return d.toLocalDate().toString();
    if (date instanceof java.time.LocalDateTime t) return t.toLocalDate().toString();
    if (date instanceof java.time.LocalDate d) return d.toString();
    return date.toString();
  }
}
