package ca.bc.gov.nrs.results.api.inbox;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Current district(s) and status of an inbox item, for the server-side Pre-Approve checks
 * ({@code Results201FieldManager.getPreApprovedIsVisible}). SQL unverified against Oracle.
 */
@Repository
public class Inbox201ActionDao {

  /** An item's districts and status. */
  public record ItemState(List<Long> districts, String status) {}

  static final String OPENING = "SELECT admin_district_no district, opening_status_code status"
      + " FROM the.opening WHERE opening_id = :id";
  static final String AMALGAMATION = "SELECT op.admin_district_no district, op.opening_status_code status"
      + " FROM the.opening op WHERE op.opening_id IN (SELECT oa.opening_id FROM the.opening_amalgamation oa"
      + " WHERE oa.opening_amalgamation_id = :id UNION SELECT ao.opening_id FROM the.amalgamated_opening ao"
      + " WHERE ao.opening_amalgamation_id = :id)";
  static final String STANDARDS = "SELECT srou.org_unit_no district, sr.standards_regime_status_code status"
      + " FROM the.standards_regime sr, the.standards_regime_org_unit srou"
      + " WHERE sr.standards_regime_id = :id AND sr.standards_regime_id = srou.standards_regime_id(+)";
  static final String RELIEF = "SELECT op.admin_district_no district, sra.silv_relief_appl_status_code status"
      + " FROM the.silv_relief_application sra, the.activity_treatment_unit atu, the.opening op"
      + " WHERE sra.silv_relief_application_id = :id AND sra.activity_treatment_unit_id = atu.activity_treatment_unit_id"
      + " AND atu.opening_id = op.opening_id";

  private final NamedParameterJdbcTemplate jdbc;

  public Inbox201ActionDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The item's districts and status; null when it no longer exists. */
  public ItemState state(Inbox201Item item) {
    String sql;
    Long id;
    switch (item.inboxType()) {
      case Inbox201Row.AMENDMENT, Inbox201Row.OPENING -> {
        sql = OPENING;
        id = item.openingId();
      }
      case Inbox201Row.AMALGAMATE -> {
        sql = AMALGAMATION;
        id = item.amalgamationId();
      }
      case Inbox201Row.STANDARDS -> {
        sql = STANDARDS;
        id = item.standardsId();
      }
      case Inbox201Row.RELIEF -> {
        sql = RELIEF;
        id = item.reliefApplicationId();
      }
      default -> {
        return null;
      }
    }
    if (id == null) return null;
    List<Map<String, Object>> rows = jdbc.queryForList(sql, new MapSqlParameterSource("id", id));
    if (rows.isEmpty()) return null;
    List<Long> districts = rows.stream().map(r -> r.get("DISTRICT")).filter(d -> d != null)
        .map(d -> ((Number) d).longValue()).distinct().toList();
    String status = Inbox201Row.AMALGAMATE.equals(item.inboxType())
        ? (rows.stream().anyMatch(r -> "AMG".equals(r.get("STATUS"))) ? "AMG" : (String) rows.get(0).get("STATUS"))
        : (String) rows.get(0).get("STATUS");
    return new ItemState(districts, status);
  }
}
