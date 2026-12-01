package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * TREATMENT_REGIME SQL: {@code RESULTS_530_TREATMENT_REGIME.get} and the entity package
 * {@code RESULTS_TREATMENT_REGIME} add / change / validate_ri / remove (nr-mof-db PACKAGE_BODIES
 * V9.00839, V9.00899; docs/legacy/plsql-catalog.md "RESULTS_TREATMENT_REGIME"). The table has no audit
 * trigger, so nothing is audited (legacy: "No audit, no triggers").
 */
@Repository
public class Trt530Dao {

  static final String LIST = "SELECT tr.treatment_regime_id, tr.treatment_regime_name, tr.org_unit_no,"
      + " tr.bgc_zone_code, tr.bgc_subzone_code, tr.bgc_variant, tr.bgc_phase,"
      + " tr.bec_site_series AS bec_site_series_cd, tr.bec_site_type AS bec_site_series_phase_cd, tr.bec_seral,"
      + " CASE WHEN COUNT(tra.treatment_regime_id) = 0 THEN 'N' ELSE 'Y' END AS has_activity_ind,"
      + " tr.revision_count"
      + " FROM the.treatment_regime tr"
      + " LEFT JOIN the.treatment_regime_activity tra ON tra.treatment_regime_id = tr.treatment_regime_id"
      + " WHERE tr.org_unit_no = :org"
      + " GROUP BY tr.treatment_regime_id, tr.treatment_regime_name, tr.org_unit_no, tr.bgc_zone_code,"
      + " tr.bgc_subzone_code, tr.bgc_variant, tr.bgc_phase, tr.bec_site_series, tr.bec_site_type, tr.bec_seral,"
      + " tr.revision_count"
      // Legacy ordered by name only; the id is a tie-breaker so equal names list in a stable order (R21).
      + " ORDER BY tr.treatment_regime_name, tr.treatment_regime_id";

  private final NamedParameterJdbcTemplate jdbc;

  public Trt530Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** {@code RESULTS_530_TREATMENT_REGIME.get(p_org_unit_no)}. */
  public List<Trt530Regime> list(long orgUnitNo) {
    return jdbc.query(LIST, new MapSqlParameterSource("org", orgUnitNo), (rs, i) -> regime(rs));
  }

  /** The stored org unit of a regime, or null when it no longer exists. */
  public Long orgUnitOf(long regimeId) {
    List<Long> l = jdbc.queryForList("SELECT org_unit_no FROM the.treatment_regime WHERE treatment_regime_id = :id",
        new MapSqlParameterSource("id", regimeId), Long.class);
    return l.isEmpty() ? null : l.get(0);
  }

  /** {@code RESULTS_TREATMENT_REGIME.add}: {@code treg_seq.NEXTVAL}, all columns, revision 1; returns the id. */
  public long insert(String name, long orgUnitNo, BecFields b, UserContext user) {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.treg_seq.NEXTVAL FROM dual", Long.class);
    MapSqlParameterSource p = bec(AuditColumns.forInsert(user), b).addValue("id", id).addValue("name", name)
        .addValue("org", orgUnitNo);
    jdbc.update("INSERT INTO the.treatment_regime (treatment_regime_id, treatment_regime_name, org_unit_no,"
        + " bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series, bec_site_type, bec_seral, "
        + AuditColumns.INSERT_COLUMNS + ") VALUES (:id, :name, :org, :zone, :subzone, :variant, :phase, :series,"
        + " :seriesPhase, :seral, " + AuditColumns.INSERT_VALUES + ")", p);
    return id;
  }

  /**
   * {@code RESULTS_TREATMENT_REGIME.change}: SAVE set every column (all {@code gb_x = 'Y'}), so name, org unit and
   * the seven BEC values are all written; {@code revision_count = :rc}, else {@code record.modified2}.
   */
  public void update(long regimeId, long revisionCount, String name, long orgUnitNo, BecFields b,
      UserContext user) {
    LockedWrite.update("the.treatment_regime")
        .set("treatment_regime_name", name)
        .set("org_unit_no", orgUnitNo)
        .set("bgc_zone_code", n(b.bgcZoneCode()))
        .set("bgc_subzone_code", n(b.bgcSubzoneCode()))
        .set("bgc_variant", n(b.bgcVariant()))
        .set("bgc_phase", n(b.bgcPhase()))
        .set("bec_site_series", n(b.becSiteSeriesCd()))
        .set("bec_site_type", n(b.becSiteSeriesPhaseCd()))
        .set("bec_seral", n(b.becSeral()))
        .where("treatment_regime_id", regimeId)
        .revision(revisionCount)
        .by(user)
        .execute(jdbc);
  }

  /** {@code validate_ri}: number of TREATMENT_REGIME_ACTIVITY rows of the regime. */
  public long activityCount(long regimeId) {
    Long c = jdbc.queryForObject("SELECT COUNT(*) FROM the.treatment_regime_activity WHERE treatment_regime_id = :id",
        new MapSqlParameterSource("id", regimeId), Long.class);
    return c == null ? 0 : c;
  }

  /** {@code RESULTS_TREATMENT_REGIME.remove}: DELETE with the revision check ({@code record.modified2}). */
  public void delete(long regimeId, long revisionCount) {
    LockedWrite.delete("the.treatment_regime").where("treatment_regime_id", regimeId).revision(revisionCount)
        .execute(jdbc);
  }

  private static MapSqlParameterSource bec(MapSqlParameterSource p, BecFields b) {
    return p.addValue("zone", n(b.bgcZoneCode())).addValue("subzone", n(b.bgcSubzoneCode()))
        .addValue("variant", n(b.bgcVariant())).addValue("phase", n(b.bgcPhase()))
        .addValue("series", n(b.becSiteSeriesCd())).addValue("seriesPhase", n(b.becSiteSeriesPhaseCd()))
        .addValue("seral", n(b.becSeral()));
  }

  /** Oracle: '' is NULL. */
  static String n(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  static String s(ResultSet rs, String col) throws SQLException {
    String v = rs.getString(col);
    return v == null ? "" : v.trim();
  }

  private static Trt530Regime regime(ResultSet rs) throws SQLException {
    long orgNo = rs.getLong("org_unit_no");
    Long org = rs.wasNull() ? null : orgNo;
    return new Trt530Regime(rs.getLong("treatment_regime_id"), s(rs, "treatment_regime_name"), org, s(rs, "bgc_zone_code"), s(rs, "bgc_subzone_code"), s(rs, "bgc_variant"),
        s(rs, "bgc_phase"), s(rs, "bec_site_series_cd"), s(rs, "bec_site_series_phase_cd"), s(rs, "bec_seral"),
        s(rs, "has_activity_ind"), rs.getLong("revision_count"));
  }
}
