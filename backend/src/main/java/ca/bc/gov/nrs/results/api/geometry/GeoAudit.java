package ca.bc.gov.nrs.results.api.geometry;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The three BEFORE-row geometry audit triggers ({@code RESULTS_OG_AR_IUD_TRG}, {@code RESULTS_ATUG_AR_IUD_TRG},
 * {@code RESULTS_SSG_AR_IUD_TRG}; docs/legacy/plsql-catalog.md "Audit triggers") with
 * {@code RESULTS_AUDIT.INSERT_AUDIT_GEOM_DETAIL} and {@code RESULTS_AUDIT_GEOM.add} (docs/audit.md).
 *
 * <p>Gate: {@code auditing_enabled = 'Y'} only (EN), i.e. an event is active in the transaction
 * ({@link AuditService#current()}); no opening-status filter. Each audited change writes one
 * {@code RESULTS_AUDIT_DETAIL} row (column {@code GEOMETRY}, values {@code 'Spatial'}: U old and new, I new only,
 * D old only) and one {@code RESULTS_AUDIT_GEOMETRY} snapshot of the row, copied server-side with
 * {@code INSERT ... SELECT} so the geometry never leaves the database. The snapshot takes the row's
 * {@code update_userid} / {@code update_timestamp} as both entry and update values, as the triggers passed them.
 *
 * <p>Call points (the triggers fired BEFORE the row change):
 * <ul>
 *   <li>{@link #inserted}: right after the INSERT (the snapshot reads the :NEW row);</li>
 *   <li>{@link #updated}: right after the UPDATE, with the attributes read before and after and whether the
 *       geometry changed (computed in SQL before the UPDATE, {@code SDO_GEOM.RELATE(old,'EQUAL',new,0.0005)});</li>
 *   <li>{@link #beforeDelete}: right before the DELETE (the snapshot reads the :OLD row).</li>
 * </ul>
 * The snapshot reads the stored row, so when the validate-and-fix trigger ({@code *_BR_IU_TRG}) rectified the
 * geometry the snapshot holds the rectified one; legacy's firing order between the two triggers was undefined.
 */
@Component
public class GeoAudit {

  /** The trigger's {@code v_comp_date} for {@code NVL(observation_date, ...)}. */
  static final LocalDateTime COMP_DATE = LocalDateTime.of(8765, 4, 3, 0, 0);

  public static final String NEXT_DETAIL_ID = "SELECT the.rad_seq.NEXTVAL FROM dual";
  public static final String INSERT_DETAIL = "INSERT INTO the.results_audit_detail (results_audit_detail_id,"
      + " results_audit_event_id, table_name, column_name, business_identifier, old_value, new_value, entry_userid,"
      + " entry_timestamp) VALUES (:detail, :event, :tbl, 'GEOMETRY', :bid, :old, :new, :userId, SYSDATE)";
  static final String SNAPSHOT = "INSERT INTO the.results_audit_geometry (results_audit_detail_id, geometry,"
      + " feature_area, feature_perimeter, capture_method_code, data_source_code, feature_class_skey,"
      + " observation_date, data_quality_comment, entry_userid, entry_timestamp, update_userid, update_timestamp,"
      + " revision_count) SELECT :detail, g.geometry, g.feature_area, g.feature_perimeter, g.capture_method_code,"
      + " g.data_source_code, g.feature_class_skey, g.observation_date, g.data_quality_comment, g.update_userid,"
      + " g.update_timestamp, g.update_userid, g.update_timestamp, g.revision_count FROM %s g WHERE g.%s = :key";
  static final String ATTRIBUTES = "SELECT %2$s, feature_area, feature_perimeter, feature_class_skey,"
      + " capture_method_code, data_source_code, observation_date, data_quality_comment FROM %1$s WHERE %2$s = :key";

  static final String SPATIAL = "Spatial";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;

  public GeoAudit(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  /** The EN gate: an audit event is active, so the geometry triggers would write. */
  public boolean active() {
    return audit.current() != null;
  }

  /** The INSERTING branch, after the INSERT: detail (new 'Spatial') + snapshot of the new row. */
  public void inserted(GeoTable t, long key) {
    AuditContext ctx = audit.current();
    if (ctx == null) return;
    write(ctx, t, key, "I", null, SPATIAL);
  }

  /** The DELETING branch, before the DELETE: detail (old 'Spatial') + snapshot of the row still there. */
  public void beforeDelete(GeoTable t, long key) {
    AuditContext ctx = audit.current();
    if (ctx == null) return;
    write(ctx, t, key, "D", SPATIAL, null);
  }

  /**
   * The UPDATING branch, after the UPDATE: audited when the key, area, perimeter, feature class, capture method,
   * data source, observation date or comment changed (NVL compares: 0, '~', 8765-04-03, so NULL vs the sentinel is
   * no change), or {@code geometryChanged}.
   *
   * @param before {@link #attributes} read before the UPDATE
   * @param after  {@link #attributes} read after it
   */
  public void updated(GeoTable t, long key, Map<String, Object> before, Map<String, Object> after,
      boolean geometryChanged) {
    AuditContext ctx = audit.current();
    if (ctx == null) return;
    if (!geometryChanged && !attributesChanged(t, before, after)) return;
    write(ctx, t, key, "U", SPATIAL, SPATIAL);
  }

  /** The non-geometry columns the UPDATING branch compares (upper-case names), or null when there is no row. */
  public Map<String, Object> attributes(GeoTable t, long key) {
    List<Map<String, Object>> rows = jdbc.queryForList(String.format(ATTRIBUTES, t.qualified(), t.keyColumn()),
        new MapSqlParameterSource("key", key));
    return rows.isEmpty() ? null : rows.get(0);
  }

  static boolean attributesChanged(GeoTable t, Map<String, Object> o, Map<String, Object> n) {
    String keyCol = t.keyColumn().toUpperCase(java.util.Locale.ROOT);
    return numberChanged(get(n, keyCol), get(o, keyCol))
        || numberChanged(get(n, "FEATURE_AREA"), get(o, "FEATURE_AREA"))
        || numberChanged(get(n, "FEATURE_PERIMETER"), get(o, "FEATURE_PERIMETER"))
        || numberChanged(get(n, "FEATURE_CLASS_SKEY"), get(o, "FEATURE_CLASS_SKEY"))
        || textChanged(get(n, "CAPTURE_METHOD_CODE"), get(o, "CAPTURE_METHOD_CODE"))
        || textChanged(get(n, "DATA_SOURCE_CODE"), get(o, "DATA_SOURCE_CODE"))
        || dateChanged(get(n, "OBSERVATION_DATE"), get(o, "OBSERVATION_DATE"))
        || textChanged(get(n, "DATA_QUALITY_COMMENT"), get(o, "DATA_QUALITY_COMMENT"));
  }

  // ── internals ────────────────────────────────────────────────────────

  private void write(AuditContext ctx, GeoTable t, long key, String op, String oldValue, String newValue) {
    Long detailId = jdbc.queryForList(NEXT_DETAIL_ID, new MapSqlParameterSource(), Long.class).get(0);
    jdbc.update(INSERT_DETAIL, new MapSqlParameterSource("detail", detailId)
        .addValue("event", ctx.eventId())
        .addValue("tbl", t.name())
        .addValue("bid", t.identifier(op, key))
        .addValue("old", oldValue)
        .addValue("new", newValue)
        .addValue("userId", ctx.userId()));
    int rows = jdbc.update(String.format(SNAPSHOT, t.qualified(), t.keyColumn()),
        new MapSqlParameterSource("detail", detailId).addValue("key", key));
    if (rows != 1) {
      throw new IllegalStateException("Geometry audit snapshot copied " + rows + " rows from " + t.name()
          + " for key " + key + " (expected 1)");
    }
  }

  private static Object get(Map<String, Object> row, String col) {
    return row == null ? null : row.get(col);
  }

  /** {@code NVL(:NEW.x, 0) != NVL(:OLD.x, 0)}. */
  static boolean numberChanged(Object n, Object o) {
    return decimal(n).compareTo(decimal(o)) != 0;
  }

  /** {@code NVL(:NEW.x, '~') != NVL(:OLD.x, '~')}. */
  static boolean textChanged(Object n, Object o) {
    return !Objects.equals(n == null ? "~" : n.toString(), o == null ? "~" : o.toString());
  }

  /** {@code NVL(:NEW.x, v_comp_date) != NVL(:OLD.x, v_comp_date)} (full date and time). */
  static boolean dateChanged(Object n, Object o) {
    return !Objects.equals(dateTime(n), dateTime(o));
  }

  private static BigDecimal decimal(Object v) {
    if (v == null) return BigDecimal.ZERO;
    if (v instanceof BigDecimal b) return b;
    return new BigDecimal(v.toString());
  }

  private static LocalDateTime dateTime(Object v) {
    if (v == null) return COMP_DATE;
    if (v instanceof LocalDateTime l) return l;
    if (v instanceof LocalDate d) return d.atStartOfDay();
    if (v instanceof Timestamp ts) return ts.toLocalDateTime();
    if (v instanceof java.util.Date d) return new Timestamp(d.getTime()).toLocalDateTime();
    return LocalDateTime.parse(v.toString());
  }
}
