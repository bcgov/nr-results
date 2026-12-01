package ca.bc.gov.nrs.results.api.opening.write;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * One optimistic-locked UPDATE or DELETE of a single row, the legacy way:
 * <pre>
 * UPDATE the.t SET c1 = :c1, ..., update_userid = :updateUserid, update_timestamp = SYSDATE,
 *        revision_count = revision_count + 1
 *  WHERE pk = :pk AND revision_count = :revisionCount
 * </pre>
 * and a row count other than 1 throws {@code results.web.usr.database.record.modified2}
 * (register R7 fixed: never a silent no-op).
 *
 * <pre>{@code
 * LockedWrite.update("the.cut_block_open_admin")
 *     .set("opening_gross_area", area)
 *     .where("cut_block_open_admin_id", cboaId)
 *     .revision(revisionCount)
 *     .by(user)
 *     .execute(jdbc);
 * }</pre>
 *
 * Table and column names are identifiers written by the developer (validated
 * against {@code [A-Za-z_][A-Za-z0-9_$.]*}); every value is a bind variable.
 * Without {@link #revision} the statement is not locked (for the few legacy
 * writes that had no revision check, e.g. "set prime N on all rows");
 * {@link #expectAnyRows()} then accepts any count.
 */
public final class LockedWrite {

  private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_$.]*");

  private final boolean delete;
  private final String table;
  private final List<String> sets = new ArrayList<>();
  private final List<String> wheres = new ArrayList<>();
  private final MapSqlParameterSource params = new MapSqlParameterSource();
  private Long revision;
  private UserContext user;
  private RuleViolation onConflict = RevisionCheck.modified2();
  private boolean anyRows;
  private int n;

  private LockedWrite(boolean delete, String table) {
    this.delete = delete;
    this.table = ident(table);
  }

  public static LockedWrite update(String table) {
    return new LockedWrite(false, table);
  }

  public static LockedWrite delete(String table) {
    return new LockedWrite(true, table);
  }

  /** {@code column = :value}. */
  public LockedWrite set(String column, Object value) {
    String p = "v" + (n++);
    sets.add(ident(column) + " = :" + p);
    params.addValue(p, value);
    return this;
  }

  /** {@code column = <sql expression>} for SYSDATE and similar; the expression must be a constant. */
  public LockedWrite setSql(String column, String constantExpression) {
    sets.add(ident(column) + " = " + constantExpression);
    return this;
  }

  /** {@code AND column = :value} (the primary key, or extra legacy predicates such as a status). */
  public LockedWrite where(String column, Object value) {
    String p = "w" + (n++);
    wheres.add(ident(column) + " = :" + p);
    params.addValue(p, value);
    return this;
  }

  /** The revision count the client loaded: adds {@code AND revision_count = :rc} (and +1 on update). */
  public LockedWrite revision(long revisionCount) {
    this.revision = revisionCount;
    return this;
  }

  /** Sets {@code update_userid} and {@code update_timestamp = SYSDATE} (update only). */
  public LockedWrite by(UserContext user) {
    this.user = user;
    return this;
  }

  /** The violation for a row count other than 1 (default {@code record.modified2}). */
  public LockedWrite onConflict(RuleViolation v) {
    this.onConflict = v;
    return this;
  }

  /** Accept any row count (legacy writes without a revision check). */
  public LockedWrite expectAnyRows() {
    this.anyRows = true;
    return this;
  }

  /** The SQL that {@link #execute} runs (for tests and logging). */
  public String sql() {
    if (wheres.isEmpty()) throw new IllegalStateException("LockedWrite on " + table + " without a WHERE");
    StringBuilder b = new StringBuilder();
    if (delete) {
      b.append("DELETE FROM ").append(table);
    } else {
      List<String> all = new ArrayList<>(sets);
      if (user != null) {
        all.add("update_userid = :" + AuditColumns.UPDATE_USERID);
        all.add("update_timestamp = SYSDATE");
      }
      if (revision != null) all.add("revision_count = revision_count + 1");
      if (all.isEmpty()) throw new IllegalStateException("LockedWrite update of " + table + " sets nothing");
      b.append("UPDATE ").append(table).append(" SET ").append(String.join(", ", all));
    }
    b.append(" WHERE ").append(String.join(" AND ", wheres));
    if (revision != null) b.append(" AND revision_count = :revisionCount");
    return b.toString();
  }

  /** The bind values of {@link #sql()}. */
  public MapSqlParameterSource params() {
    if (user != null && !delete) params.addValue(AuditColumns.UPDATE_USERID, user.userId());
    if (revision != null) params.addValue("revisionCount", revision);
    return params;
  }

  /** Runs the statement; throws the conflict violation unless exactly one row was written. */
  public int execute(NamedParameterJdbcTemplate jdbc) {
    int rows = jdbc.update(sql(), params());
    if (!anyRows) RevisionCheck.requireOneRow(rows, onConflict);
    return rows;
  }

  private static String ident(String s) {
    if (s == null || !IDENT.matcher(s).matches()) throw new IllegalArgumentException("Bad SQL identifier: " + s);
    return s;
  }
}
