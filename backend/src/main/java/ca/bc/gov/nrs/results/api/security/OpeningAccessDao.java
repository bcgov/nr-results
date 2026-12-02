package ca.bc.gov.nrs.results.api.security;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Loads the facts {@link OpeningAccessRules} needs, straight from the THE
 * tables. Each query is a translation of the legacy PL/SQL function named on
 * it (docs/legacy/plsql-catalog.md), so the rules see the same data the
 * procs did.
 */
@Repository
public class OpeningAccessDao {

  private final NamedParameterJdbcTemplate jdbc;

  public OpeningAccessDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Facts for RESULTS_OPENING.USER_CAN_UPDATE_OPENING. */
  public OpeningAccessRules.UpdateFacts updateFacts(long openingId, UserContext user) {
    // Step 2: OPENING row (no row -> all null).
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT admin_district_no, open_category_code, opening_status_code"
            + " FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId));
    Long district = null;
    String category = null;
    String status = null;
    if (!rows.isEmpty()) {
      Map<String, Object> r = rows.get(0);
      district = toLong(r.get("ADMIN_DISTRICT_NO"));
      category = (String) r.get("OPEN_CATEGORY_CODE");
      status = (String) r.get("OPENING_STATUS_CODE");
    }
    boolean viewable = category != null && viewableCategory(openingId, category);
    boolean ownsFile = user.hasClient() && clientOwnsFile(openingId, user.clientNumber());
    Long bcts = bctsOrgUnitNo(openingId);
    boolean regionOrHq = user.orgUnitNo() != null && district != null
        && userIsRegionOrHq(user.orgUnitNo(), district);
    return new OpeningAccessRules.UpdateFacts(district, viewable, ownsFile, bcts, regionOrHq);
  }

  /** USER_CAN_UPDATE_OPENING step 3: OPEN_VIEWABLE_CATEGORY match. */
  boolean viewableCategory(long openingId, String category) {
    Integer n = jdbc.queryForObject(
        "SELECT COUNT(*) FROM the.opening o, the.open_viewable_category ovc"
            + " WHERE o.open_category_code = ovc.open_category_code"
            + "   AND o.opening_id = :id AND o.open_category_code = :cat"
            + "   AND ((o.opening_status_code = ovc.opening_status_code AND ovc.viewable_ind = 'Y')"
            + "     OR (ovc.opening_status_code IS NULL AND ovc.viewable_ind = 'Y'))",
        new MapSqlParameterSource("id", openingId).addValue("cat", category), Integer.class);
    return n != null && n != 0;
  }

  /**
   * USER_CAN_UPDATE_OPENING {@code cur_file}: the client is an 'A' licensee of
   * any of the opening's files, or an 'O'/'R' client of any of its cut blocks.
   * (Legacy wrote this as a cross join with OR; this is its effective meaning.)
   */
  boolean clientOwnsFile(long openingId, String clientNumber) {
    Integer n = jdbc.queryForObject(
        "SELECT CASE WHEN EXISTS ("
            + "  SELECT 1 FROM the.cut_block_open_admin cboa, the.forest_file_client ffc"
            + "   WHERE cboa.opening_id = :id AND ffc.forest_file_id = cboa.forest_file_id"
            + "     AND ffc.client_number = :client AND ffc.forest_file_client_type_code = 'A')"
            + " OR EXISTS ("
            + "  SELECT 1 FROM the.cut_block_open_admin cboa, the.cut_block_client cbc"
            + "   WHERE cboa.opening_id = :id AND cbc.cb_skey = cboa.cb_skey"
            + "     AND cbc.client_number = :client AND cbc.cut_block_client_type_code IN ('O','R'))"
            + " THEN 1 ELSE 0 END FROM dual",
        new MapSqlParameterSource("id", openingId).addValue("client", clientNumber), Integer.class);
    return n != null && n == 1;
  }

  /** RESULTS_GET_BCTS_ORG_UNIT_NO: the single DISTINCT BCTS org unit of the prime licence, else null. */
  public Long bctsOrgUnitNo(long openingId) {
    List<Long> v = jdbc.queryForList(
        "SELECT DISTINCT hs.bcts_org_unit FROM the.harvest_sale hs"
            + " JOIN the.cut_block_open_admin cboa ON cboa.forest_file_id = hs.forest_file_id"
            + "  AND cboa.opening_prime_licence_ind = 'Y'"
            + " WHERE cboa.opening_id = :id",
        new MapSqlParameterSource("id", openingId), Long.class);
    // Legacy: any exception (no row / too many rows) -> NULL.
    return v.size() == 1 ? v.get(0) : null;
  }

  /** USER_CAN_UPDATE_OPENING {@code cur_org}: user's org is the district's rollup region, or HQ. */
  boolean userIsRegionOrHq(long userOrgUnitNo, long adminDistrictNo) {
    Integer n = jdbc.queryForObject(
        "SELECT COUNT(*) FROM the.org_unit"
            + " WHERE (rollup_region_no = :userOrg AND org_unit_no = :district)"
            + "    OR (org_unit_no = :userOrg AND org_level_code = 'H')",
        new MapSqlParameterSource("userOrg", userOrgUnitNo).addValue("district", adminDistrictNo),
        Integer.class);
    return n != null && n > 0;
  }

  private static Long toLong(Object o) {
    return o == null ? null : ((Number) o).longValue();
  }
}
