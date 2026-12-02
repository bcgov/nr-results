package ca.bc.gov.nrs.results.api.opening.write;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Shared steps of every opening write (see docs/opening-writes.md for the
 * full template). Call from inside the screen service's {@code @Transactional}
 * method, after the controller's {@code @PreAuthorize("@webade.can('<SCREEN>/<Button>')")}:
 *
 * <pre>{@code
 * @Transactional
 * public Result save(long openingId, SaveRequest req, UserContext user) {
 *   OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);   // key changed, write fence
 *   if (Set.of("RET", "AMG").contains(op.openingStatusCode())) throw ...;       // the screen's status locks
 *   Map<String, Object> before = writes.lockRow("the.x", "x_id", req.id());     // SELECT * ... FOR UPDATE
 *   audit.startEvent(AuditEventRequest.forOpening(openingId, "UPD", "...", user.userId()));
 *   LockedWrite.update("the.x").set(...).where("x_id", req.id()).revision(req.revisionCount()).by(user).execute(jdbc);
 *   audit.record("X", "U", before, writes.readRow("the.x", "x_id", req.id()));
 *   return load(openingId, user);                                               // fresh data
 * }
 * }</pre>
 */
@Component
public class OpeningWriteSupport {

  /** "The opening status has been modified by another user. Please reselect data." */
  public static final String STATUS_CHANGED = "results.web.usr.database.opening.status.changed";

  private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_$.]*");

  private final ResultsAccessGuard guard;
  private final NamedParameterJdbcTemplate jdbc;

  public OpeningWriteSupport(ResultsAccessGuard guard, NamedParameterJdbcTemplate jdbc) {
    this.guard = guard;
    this.jdbc = jdbc;
  }

  /** The opening as the write sees it after {@link #begin}. */
  public record OpeningWriteContext(long openingId, String openingStatusCode, long openingRevisionCount,
      UserContext user) {}

  /**
   * Template steps 3-4, in legacy order: the key-changed test (action layer,
   * before the package call), then {@code USER_CAN_UPDATE_OPENING} (the write
   * fence; legacy key {@code results.error.opening.licensee}), then reads the
   * opening's status and revision count for the screen's status locks.
   * An opening that no longer exists is "record modified".
   */
  public OpeningWriteContext begin(long openingId, TombstoneKeyCheck keyCheck, UserContext user) {
    KeyChangedGuard.assertUnchanged(openingId, keyCheck);
    guard.assertCanUpdateOpening(openingId, user);
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT opening_status_code, revision_count FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId));
    if (rows.isEmpty()) throw new BusinessRuleException(RevisionCheck.modified2());
    Map<String, Object> r = rows.get(0);
    return new OpeningWriteContext(openingId, (String) r.get("OPENING_STATUS_CODE"),
        ((Number) r.get("REVISION_COUNT")).longValue(), user);
  }

  /**
   * {@code RESULTS_OPENING.UPDATE_AUDIT_INFO(id, user, rc)}: stamps the opening
   * as updated and bumps its revision; 0 rows gives
   * {@code results.web.usr.database.record.modified:RESULTS_OPENING,UPDATE_AUDIT_INFO,OPENING}.
   */
  public void touchOpening(long openingId, long revisionCount, UserContext user) {
    LockedWrite.update("the.opening")
        .where("opening_id", openingId)
        .revision(revisionCount)
        .by(user)
        .onConflict(RevisionCheck.modified("RESULTS_OPENING", "UPDATE_AUDIT_INFO", "OPENING"))
        .execute(jdbc);
  }

  /**
   * The status overload of {@code UPDATE_AUDIT_INFO}: also requires the status
   * to be unchanged; on 0 rows, a different current status gives
   * {@code results.web.usr.database.opening.status.changed}, anything else
   * (including a deleted opening) the record-modified key.
   */
  public void touchOpening(long openingId, long revisionCount, String expectedStatus, UserContext user) {
    int rows = LockedWrite.update("the.opening")
        .where("opening_id", openingId)
        .where("opening_status_code", expectedStatus)
        .revision(revisionCount)
        .by(user)
        .expectAnyRows()
        .execute(jdbc);
    if (rows == 1) return;
    List<String> current = jdbc.queryForList("SELECT opening_status_code FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), String.class);
    String status = current.isEmpty() ? null : current.get(0);
    if (status != null && !status.equals(expectedStatus)) {
      throw new BusinessRuleException(RuleViolation.error(STATUS_CHANGED));
    }
    throw new BusinessRuleException(RevisionCheck.modified("RESULTS_OPENING", "UPDATE_AUDIT_INFO", "OPENING"));
  }

  /**
   * {@code SELECT * FROM table WHERE pk = :pk FOR UPDATE}: locks the row for
   * the transaction and returns it (upper-case column names) as the audit
   * "before" image. A missing row is "record modified" (deleted meanwhile).
   */
  public Map<String, Object> lockRow(String table, String pkColumn, Object pk) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT * FROM " + ident(table) + " WHERE " + ident(pkColumn) + " = :pk FOR UPDATE",
        new MapSqlParameterSource("pk", pk));
    if (rows.isEmpty()) throw new BusinessRuleException(RevisionCheck.modified2());
    return rows.get(0);
  }

  /** The full row after the DML (audit "after" image), or null when it no longer exists. */
  public Map<String, Object> readRow(String table, String pkColumn, Object pk) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT * FROM " + ident(table) + " WHERE " + ident(pkColumn) + " = :pk",
        new MapSqlParameterSource("pk", pk));
    return rows.isEmpty() ? null : rows.get(0);
  }

  private static String ident(String s) {
    if (s == null || !IDENT.matcher(s).matches()) throw new IllegalArgumentException("Bad SQL identifier: " + s);
    return s;
  }
}
