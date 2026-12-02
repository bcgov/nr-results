package ca.bc.gov.nrs.results.api.opening.tombstone;

import ca.bc.gov.nrs.results.api.security.OpeningAccessDao;
import ca.bc.gov.nrs.results.api.security.OpeningAccessRules;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Loads {@link OpeningAccessRules.EditFacts} for legacy
 * {@code BaseButtonManager.getOpeningSecurity}: the functions it called through
 * {@code BasicStore}, as table reads. Only the lookups the rule can reach for
 * this user are run, as legacy did.
 */
@Repository
public class OpeningEditFactsDao {

  private final NamedParameterJdbcTemplate jdbc;
  private final OpeningAccessDao access;

  public OpeningEditFactsDao(NamedParameterJdbcTemplate jdbc, OpeningAccessDao access) {
    this.jdbc = jdbc;
    this.access = access;
  }

  /**
   * Facts for an opening as the tombstone shows it ({@code OpeningHeader}:
   * {@code p_opening_id}, {@code p_client_number}, {@code p_org_unit_no}) and
   * the licence number the screen passes (usually the tombstone's).
   */
  public OpeningAccessRules.EditFacts facts(Long openingId, String openingClientNumber, Long openingOrgUnitNo,
      String licenceNumber, UserContext user) {
    Long rollup = user.ministry() && "R".equalsIgnoreCase(user.orgLevel()) && openingOrgUnitNo != null
        ? orgRollup(openingOrgUnitNo) : null;
    Long bcts = user.bctsTso() && openingId != null ? access.bctsOrgUnitNo(openingId) : null;
    String category = openingId == null ? null : openCategory(openingId);
    return new OpeningAccessRules.EditFacts(openingId == null ? "" : openingId.toString(),
        openingClientNumber == null ? "" : openingClientNumber, openingOrgUnitNo,
        licenceNumber == null ? "" : licenceNumber, rollup, bcts, category);
  }

  /**
   * {@code SIL_GET_USER_ORG_ROLLUP(p_user_org_no)}: the ORG_UNIT_NO of the
   * org's rollup district, else its rollup region, else the org whose code is
   * the first 3 characters of its own code (HQ). Any error gives NULL.
   * Source: {@code nr-mof-db FUNCTIONS/V10.01688__SIL_GET_USER_ORG_ROLLUP.sql}.
   */
  public Long orgRollup(long orgUnitNo) {
    try {
      List<Long> v = jdbc.queryForList(
          "SELECT org_unit_no FROM the.org_unit WHERE org_unit_code ="
              + " (SELECT NVL(NVL(TRIM(rollup_dist_code), TRIM(rollup_region_code)), SUBSTR(org_unit_code, 1, 3))"
              + "    FROM the.org_unit WHERE org_unit_no = :org)",
          new MapSqlParameterSource("org", orgUnitNo), Long.class);
      return v.size() == 1 ? v.get(0) : null;
    } catch (RuntimeException e) {
      return null;
    }
  }

  /**
   * {@code RESULTS_GET_OPEN_CATEGORY(p_opening_id)}. Legacy raised NO_DATA_FOUND
   * for an unknown opening; here that is null, which the rule treats as "not an
   * always-allowed category".
   */
  public String openCategory(long openingId) {
    List<String> v = jdbc.queryForList("SELECT open_category_code FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), String.class);
    return v.isEmpty() ? null : v.get(0);
  }
}
