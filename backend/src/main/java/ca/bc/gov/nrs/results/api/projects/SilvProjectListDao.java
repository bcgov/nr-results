package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The project lists of RESULTS520 (search) and RESULTS521 (the projects of one opening), as table SQL. The
 * contractor name is {@code sil_get_client_name(p.client_number)} ({@link ClientDao#clientName}). SQL unverified
 * against Oracle.
 */
@Repository
public class SilvProjectListDao {

  /**
   * {@code RESULTS_521_OPENING_PROJ_LIST.get_list} (nr-mof-db {@code PACKAGE_BODIES/V9.00836}): DISTINCT projects
   * having an ATU on the opening, {@code ORDER BY 5, 2} (the start date text, then the project id). The project id
   * uses the org-unit-number overload of {@code build_project_id}: NULL unless base, year, org unit number and
   * sequence are all set; a missing org unit code just drops out of the text.
   */
  static final String OPENING_LIST = "SELECT DISTINCT p.silviculture_project_id,"
      + " CASE WHEN p.silv_base_code IS NOT NULL AND p.fiscal_year IS NOT NULL AND p.org_unit_no IS NOT NULL"
      + " AND p.project_sequence IS NOT NULL"
      + " THEN p.silv_base_code || TO_CHAR(p.fiscal_year) || o.org_unit_code || p.project_sequence END AS project_id,"
      + " p.project_location, p.dist_admin_zone, TO_CHAR(p.start_date, 'YYYY-MM-DD') AS start_date,"
      + " TO_CHAR(" + SilvProjectSql.COMPLETION_DATE + ", 'YYYY-MM-DD') AS completion_date,"
      + " p.silv_project_status_code AS project_status_code,"
      + " NVL(a.client_acronym, p.client_number) AS client_number, p.client_number AS client_number_raw,"
      + " " + SilvProjectSql.TOTAL_BID_PRICE + " AS total_bid_price"
      + " FROM the.silviculture_project p"
      + " LEFT JOIN the.org_unit o ON o.org_unit_no = p.org_unit_no"
      + " LEFT JOIN the.client_acronym a ON a.client_number = p.client_number"
      + " JOIN the.activity_treatment_unit atu ON atu.silviculture_project_id = p.silviculture_project_id"
      + " JOIN the.opening op ON op.opening_id = atu.opening_id"
      + " WHERE op.opening_id = :openingId"
      + " ORDER BY 5, 2";

  private final NamedParameterJdbcTemplate jdbc;
  private final ClientDao clients;

  public SilvProjectListDao(NamedParameterJdbcTemplate jdbc, ClientDao clients) {
    this.jdbc = jdbc;
    this.clients = clients;
  }

  /** Runs a RESULTS520 query ({@link Proj520Query}). */
  public List<SilvProjectRow> search(Proj520Query.Query q) {
    return jdbc.query(q.sql(), q.params(), (rs, i) -> row(rs));
  }

  /** RESULTS521: the projects with an activity on the opening. */
  public List<SilvProjectRow> forOpening(long openingId) {
    return jdbc.query(OPENING_LIST, new MapSqlParameterSource("openingId", openingId), (rs, i) -> row(rs));
  }

  private SilvProjectRow row(ResultSet rs) throws SQLException {
    String raw = rs.getString("client_number_raw");
    String name = raw == null ? null : clients.clientName(raw);
    BigDecimal bid = rs.getBigDecimal("total_bid_price");
    return new SilvProjectRow(rs.getLong("silviculture_project_id"), nz(rs.getString("project_id")),
        nz(rs.getString("project_location")), nz(rs.getString("dist_admin_zone")), nz(rs.getString("start_date")),
        nz(rs.getString("completion_date")), nz(rs.getString("project_status_code")),
        nz(rs.getString("client_number")), nz(name), bid == null ? "" : bid.stripTrailingZeros().toPlainString());
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }
}
