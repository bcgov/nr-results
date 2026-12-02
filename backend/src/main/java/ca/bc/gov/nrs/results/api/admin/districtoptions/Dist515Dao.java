package ca.bc.gov.nrs.results.api.admin.districtoptions;

import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * RESULTS_DISTRICT_PROFILE SQL of {@code RESULTS_DISTRICT_OPTIONS} get / add / change (nr-results
 * database/ddl/pkg/RESULTS_DISTRICT_OPTIONS.PKS; docs/legacy/plsql-catalog.md #51). No trigger, no audit table:
 * nothing is audited. SQL unverified against Oracle (no database in this environment).
 */
@Repository
public class Dist515Dao {

  static final String PKG = "results_district_options";
  static final String TABLE = "RESULTS_DISTRICT_PROFILE";

  private final NamedParameterJdbcTemplate jdbc;

  public Dist515Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The org unit ({@code ORG_UNIT_NO = :no AND EXPIRY_DATE > SYSDATE}): {code, name}, or null. */
  public String[] orgUnit(long orgUnitNo) {
    List<String[]> l = jdbc.query("SELECT org_unit_code, org_unit_name FROM the.org_unit WHERE org_unit_no = :no"
            + " AND expiry_date > SYSDATE", new MapSqlParameterSource("no", orgUnitNo),
        (rs, i) -> new String[] {nz(rs.getString(1)), nz(rs.getString(2))});
    return l.isEmpty() ? null : l.get(0);
  }

  /** The profile row: {gen_opening_number_ind, inbox_notifier_email_address, revision_count}, or null. */
  public Object[] profile(long orgUnitNo) {
    List<Object[]> l = jdbc.query("SELECT gen_opening_number_ind, inbox_notifier_email_address, revision_count"
            + " FROM the.results_district_profile WHERE org_unit_no = :no", new MapSqlParameterSource("no", orgUnitNo),
        (rs, i) -> new Object[] {nz(rs.getString(1)), nz(rs.getString(2)), rs.getLong(3)});
    return l.isEmpty() ? null : l.get(0);
  }

  /** {@code add}: revision 1. */
  public void insert(long orgUnitNo, String genInd, String email, UserContext user) {
    jdbc.update("INSERT INTO the.results_district_profile (org_unit_no, gen_opening_number_ind,"
            + " inbox_notifier_email_address, " + AuditColumns.INSERT_COLUMNS + ") VALUES (:no, :gen, :email, "
            + AuditColumns.INSERT_VALUES + ")",
        AuditColumns.forInsert(user).addValue("no", orgUnitNo).addValue("gen", genInd).addValue("email", n(email)));
  }

  /**
   * {@code change}: both options, {@code AND revision_count = :rc}; no row is
   * {@code record.modified:results_district_options,CHANGE,RESULTS_DISTRICT_PROFILE}.
   */
  public void update(long orgUnitNo, long revisionCount, String genInd, String email, UserContext user) {
    LockedWrite.update("the.results_district_profile")
        .set("gen_opening_number_ind", genInd)
        .set("inbox_notifier_email_address", n(email))
        .where("org_unit_no", orgUnitNo)
        .revision(revisionCount)
        .by(user)
        .onConflict(RevisionCheck.modified(PKG, "CHANGE", TABLE))
        .execute(jdbc);
  }

  static String n(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
