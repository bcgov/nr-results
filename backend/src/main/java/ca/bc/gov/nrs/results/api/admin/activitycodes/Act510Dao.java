package ca.bc.gov.nrs.results.api.admin.activitycodes;

import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SILV_ACTIVITY_XREF SQL of {@code RESULTS_510_ACTIVITY_MAINT} (nr-results database/ddl/pkg/
 * RESULTS_510_ACTIVITY_MAINT.pks; docs/legacy/plsql-catalog.md #42). The table has no trigger and no audit table,
 * and the package switched RESULTS auditing off ({@code set_auditing_enabled_ind('N')}): nothing is audited.
 * SQL unverified against Oracle (no database in this environment).
 */
@Repository
public class Act510Dao {

  /** {@code get}: the description is the three code descriptions joined by " / " (outer joins). */
  static final String LIST = "SELECT sax.silv_activity_xref_id, sax.silv_base_code, sax.silv_technique_code,"
      + " sax.silv_method_code, sax.silv_activity_measurement_code AS silv_activity_measure_code,"
      + " sbc.description || CASE WHEN stc.description IS NULL THEN NULL ELSE ' / ' END || stc.description"
      + " || CASE WHEN smc.description IS NULL THEN NULL ELSE ' / ' END || smc.description AS description,"
      + " sax.estimated_unit_cost, sax.revision_count"
      + " FROM the.silv_activity_xref sax"
      + " LEFT JOIN the.silv_base_code sbc ON sbc.silv_base_code = sax.silv_base_code"
      + " LEFT JOIN the.silv_technique_code stc ON stc.silv_technique_code = sax.silv_technique_code"
      + " LEFT JOIN the.silv_method_code smc ON smc.silv_method_code = sax.silv_method_code";

  static final String ORDER = " ORDER BY sax.silv_base_code, sax.silv_technique_code NULLS FIRST,"
      + " sax.silv_method_code NULLS FIRST";

  private final NamedParameterJdbcTemplate jdbc;

  public Act510Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** {@code get(p_silv_base_code, p_silv_technique_code)}: a blank technique lists every technique of the base. */
  public List<Act510Xref> list(String base, String technique) {
    MapSqlParameterSource p = new MapSqlParameterSource("base", base);
    String sql = LIST + " WHERE sax.silv_base_code = :base";
    if (technique != null && !technique.isEmpty()) {
      sql += " AND sax.silv_technique_code = :tech";
      p.addValue("tech", technique);
    }
    return jdbc.query(sql + ORDER, p, (rs, i) -> row(rs));
  }

  /** One row by key, or null when it no longer exists. */
  public Act510Xref find(long xrefId) {
    List<Act510Xref> l = jdbc.query(LIST + " WHERE sax.silv_activity_xref_id = :id",
        new MapSqlParameterSource("id", xrefId), (rs, i) -> row(rs));
    return l.isEmpty() ? null : l.get(0);
  }

  /**
   * {@code ADD} cursor {@code c_exists}: same base and {@code NVL(x,' ')} technique and method (SAX_UK on
   * (base, technique, method) backs it up against a concurrent add).
   */
  public boolean comboExists(String base, String technique, String method) {
    Long c = jdbc.queryForObject("SELECT COUNT(*) FROM the.silv_activity_xref WHERE silv_base_code = :base"
            + " AND NVL(silv_technique_code, ' ') = NVL(:tech, ' ') AND NVL(silv_method_code, ' ') = NVL(:method, ' ')",
        new MapSqlParameterSource("base", base).addValue("tech", n(technique)).addValue("method", n(method)),
        Long.class);
    return c != null && c > 0;
  }

  /** {@code ADD}: {@code sax_seq.NEXTVAL}, revision 1; returns the id. */
  public long insert(String base, String technique, String method, String uom, BigDecimal cost, UserContext user) {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.sax_seq.NEXTVAL FROM dual", Long.class);
    jdbc.update("INSERT INTO the.silv_activity_xref (silv_activity_xref_id, silv_base_code, silv_technique_code,"
            + " silv_method_code, silv_activity_measurement_code, estimated_unit_cost, " + AuditColumns.INSERT_COLUMNS
            + ") VALUES (:id, :base, :tech, :method, :uom, :cost, " + AuditColumns.INSERT_VALUES + ")",
        AuditColumns.forInsert(user).addValue("id", id).addValue("base", base).addValue("tech", n(technique))
            .addValue("method", n(method)).addValue("uom", uom).addValue("cost", cost));
    return id;
  }

  /**
   * {@code CHANGE}: only the unit cost (and the audit columns) is updated, {@code AND revision_count = :rc}; a row
   * count other than 1 is {@code record.modified2}.
   */
  public void updateCost(long xrefId, long revisionCount, BigDecimal cost, UserContext user) {
    LockedWrite.update("the.silv_activity_xref")
        .set("estimated_unit_cost", cost)
        .where("silv_activity_xref_id", xrefId)
        .revision(revisionCount)
        .by(user)
        .execute(jdbc);
  }

  static String n(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  private static String s(ResultSet rs, String col) throws SQLException {
    String v = rs.getString(col);
    return v == null ? "" : v.trim();
  }

  private static Act510Xref row(ResultSet rs) throws SQLException {
    BigDecimal cost = rs.getBigDecimal("estimated_unit_cost");
    return new Act510Xref(rs.getLong("silv_activity_xref_id"), s(rs, "silv_base_code"),
        s(rs, "silv_technique_code"), s(rs, "silv_method_code"), s(rs, "silv_activity_measure_code"),
        costText(cost), s(rs, "description"), rs.getLong("revision_count"));
  }

  /** Oracle's default NUMBER-to-VARCHAR2 text (the legacy cursor column was read as a string): 1.50 is "1.5". */
  static String costText(BigDecimal cost) {
    if (cost == null) return "";
    String t = cost.stripTrailingZeros().toPlainString();
    if (t.startsWith("0.")) return t.substring(1);
    return t;
  }
}
