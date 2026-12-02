package ca.bc.gov.nrs.results.api.maps;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The RESULTS335 standards-unit cursor ({@code RESULTS_335_SPMAP.GET} P_RESULTS, nr-mof-db
 * {@code V202610091457.24}): SU id, net area and BGC zone, SUs without a STOCKING_ECOLOGY row left
 * out (inner join, as legacy). Legacy had no ORDER BY (database order); the SU id order is added so
 * the table is stable (as R21). SQL is unverified against Oracle.
 */
@Repository
public class Map335Dao {

  static final String UNITS_SQL = "SELECT ssu.standards_unit_id, ssu.net_area, se.bgc_zone_code"
      + " FROM the.stocking_standard_unit ssu JOIN the.stocking_ecology se"
      + " ON se.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
      + " WHERE ssu.opening_id = :openingId"
      + " ORDER BY ssu.standards_unit_id, ssu.stocking_standard_unit_id";

  private final NamedParameterJdbcTemplate jdbc;

  public Map335Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map335Unit> units(long openingId) {
    return jdbc.query(UNITS_SQL, new MapSqlParameterSource("openingId", openingId),
        (rs, i) -> new Map335Unit(nz(rs.getString("standards_unit_id")), jdbcText(rs.getBigDecimal("net_area")),
            nz(rs.getString("bgc_zone_code"))));
  }

  /** A NUMBER read by the legacy JDBC adaptor with {@code getString}: plain decimal, "" for NULL. */
  static String jdbcText(BigDecimal n) {
    if (n == null) return "";
    if (n.signum() == 0) return "0";
    return n.stripTrailingZeros().toPlainString();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
