package ca.bc.gov.nrs.results.api.opening.write;

import ca.bc.gov.nrs.results.api.security.UserContext;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * The legacy row audit columns. No RESULTS trigger maintains them
 * (docs/legacy/plsql-catalog.md, cross-cutting rule 2), so every write sets
 * them: {@code ENTRY_/UPDATE_USERID} = {@link UserContext#userId()}
 * ({@code IDIR\USER} / {@code BCEID\USER}), timestamps = database
 * {@code SYSDATE}, {@code REVISION_COUNT} = 1 on insert and +1 on update.
 *
 * <p>Insert:
 * <pre>{@code
 * "INSERT INTO the.x (x_id, a, " + AuditColumns.INSERT_COLUMNS + ") VALUES (:id, :a, " + AuditColumns.INSERT_VALUES + ")"
 * params = AuditColumns.forInsert(user).addValue("id", id).addValue("a", a)
 * }</pre>
 * Update: {@code "UPDATE the.x SET a = :a, " + AuditColumns.UPDATE_SET + " WHERE ..."} with
 * {@link #forUpdate}; or use {@link LockedWrite}, which adds them.
 */
public final class AuditColumns {

  public static final String ENTRY_USERID = "entryUserid";
  public static final String UPDATE_USERID = "updateUserid";

  /** Column list for an INSERT. */
  public static final String INSERT_COLUMNS =
      "entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count";

  /** Values matching {@link #INSERT_COLUMNS}. */
  public static final String INSERT_VALUES =
      ":" + ENTRY_USERID + ", SYSDATE, :" + UPDATE_USERID + ", SYSDATE, 1";

  /** SET fragment for an UPDATE (bumps the revision). */
  public static final String UPDATE_SET =
      "update_userid = :" + UPDATE_USERID + ", update_timestamp = SYSDATE, revision_count = revision_count + 1";

  private AuditColumns() {}

  /** Binds for {@link #INSERT_VALUES}. */
  public static MapSqlParameterSource forInsert(UserContext user) {
    return new MapSqlParameterSource(ENTRY_USERID, user.userId()).addValue(UPDATE_USERID, user.userId());
  }

  /** Binds for {@link #UPDATE_SET}. */
  public static MapSqlParameterSource forUpdate(UserContext user) {
    return new MapSqlParameterSource(UPDATE_USERID, user.userId());
  }
}
