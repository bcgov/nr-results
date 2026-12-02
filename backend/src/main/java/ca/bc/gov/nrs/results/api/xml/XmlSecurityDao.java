package ca.bc.gov.nrs.results.api.xml;

import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Database facts for the submission-level steps and the per-opening security check (docs/legacy/esf-submissions.md
 * §3.1, §12.5). Each query is the legacy function named on it, read directly from THE tables. <b>SQL unverified
 * against Oracle.</b>
 */
@Repository
public class XmlSecurityDao {

  private final NamedParameterJdbcTemplate jdbc;

  public XmlSecurityDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** {@code RESULTS_ORG_UNIT_NO_GET(districtCode)}: ORG_UNIT_NO by case-insensitive code, or null (legacy: error). */
  public Long orgUnitNo(String code) {
    if (code == null) return null;
    List<Long> v = jdbc.queryForList(
        "SELECT org_unit_no FROM the.org_unit WHERE UPPER(org_unit_code) = UPPER(:code)",
        new MapSqlParameterSource("code", code), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /**
   * {@code SIL_GET_REGION_NO(districtCode)} then {@code SIL_GET_ORG_UNIT_CODE}: the code of the district's region.
   * Both SIL functions are external (not in any repo); this uses {@code ORG_UNIT.ROLLUP_REGION_NO}, as
   * {@code USER_CAN_UPDATE_OPENING} does.
   */
  public String regionCode(String districtCode) {
    if (districtCode == null) return null;
    List<String> v = jdbc.queryForList(
        "SELECT r.org_unit_code FROM the.org_unit d JOIN the.org_unit r ON r.org_unit_no = d.rollup_region_no"
            + " WHERE UPPER(d.org_unit_code) = UPPER(:code)",
        new MapSqlParameterSource("code", districtCode), String.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code RESULTS_GET_TSO_CODE(opening)}: the single BCTS org unit code of the prime licence, else null. */
  public String tsoCode(long openingId) {
    List<String> v = jdbc.queryForList(
        "SELECT DISTINCT ou.org_unit_code FROM the.cut_block_open_admin cboa"
            + " JOIN the.harvest_sale s ON cboa.forest_file_id = s.forest_file_id"
            + " JOIN the.org_unit ou ON s.bcts_org_unit = ou.org_unit_no"
            + " WHERE cboa.opening_id = :id AND cboa.opening_prime_licence_ind = 'Y'",
        new MapSqlParameterSource("id", openingId), String.class);
    // Legacy: WHEN OTHERS (no row, too many rows) -> NULL.
    return v.size() == 1 ? v.get(0) : null;
  }

  /** {@code RESULTS_OPENING.IS_P87(opening)}: the stored category is P87. */
  public boolean isP87(long openingId) {
    Integer n = jdbc.queryForObject(
        "SELECT COUNT(*) FROM the.opening WHERE opening_id = :id AND open_category_code = 'P87'",
        new MapSqlParameterSource("id", openingId), Integer.class);
    return n != null && n > 0;
  }
}
