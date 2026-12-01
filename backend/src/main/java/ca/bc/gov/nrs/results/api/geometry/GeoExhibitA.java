package ca.bc.gov.nrs.results.api.geometry;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_WOODLOT_EXHIBIT_A} (nr-mof-db {@code PACKAGE_BODIES/V9.00902}; docs/legacy/plsql-catalog.md
 * "RESULTS_WOODLOT_EXHIBIT_A"): {@code GET_CUT_BLOCK_GEOMETRY}, then the target geometry package's
 * {@code INIT} + setters + {@code add} (no row) or {@code change} (row found).
 *
 * <p>The geometry never leaves the database: {@code INSERT ... SELECT} / {@code UPDATE ... SET (...) = (SELECT ...)}
 * from {@code CUT_BLOCK_GEOM}, with {@code RESULTS_SPATIAL_UTIL.GET_FEATURE_AREA / PERIMETER} as
 * {@code ROUND(SDO_GEOM.SDO_AREA(g, 0.0005)/10000, 4)} and {@code ROUND(SDO_GEOM.SDO_LENGTH(g, 0.0005), 4)}
 * (tolerance {@code MOF_SPATIAL_VALIDATION.C_BCALBERS_SDO_TOLERANCE}). The {@code *_BR_IU_TRG} triggers still
 * validate / fix the stored geometry. {@code OPENING_GEOMETRY} and {@code STOCKING_STANDARD_GEOMETRY} writes get the
 * geometry audit ({@link GeoAudit}); the forest cover and SU amendment geometry tables have no audit trigger.
 *
 * <p>Decisions:
 * <ul>
 *   <li>The package's own "record modified" on {@code change} was put in its error buffer and dropped (R7): it is
 *       raised here. The revision is the one just read FOR UPDATE, so it cannot be stale in practice.</li>
 *   <li>{@code CREATE_FOREST_COVER_GEOMETRY} never called {@code RESULTS_FOREST_COVER_GEOMETRY.INIT}, so add vs
 *       change (and the change's revision) came from stale package state of an earlier call in the session:
 *       <b>fixed</b>, decided by whether the forest cover already has a geometry row, like the other three.</li>
 * </ul>
 */
@Component
public class GeoExhibitA implements ExhibitASpatial {

  static final String NO_GEOMETRY = "results.web.usr.database.record.ExhibitA.NoGeometry";
  static final String TOO_MANY = "results.web.usr.database.record.ExhibitA.TooManyRecords";

  /** {@code RESULTS_SPATIAL_UTIL.C_FEATURE_CLASS_SKEY_OPENING}. */
  static final long SKEY_OPENING = 2409;
  /** {@code RESULTS_SPATIAL_UTIL.C_FEATURE_CLASS_SKEY_SU}. */
  static final long SKEY_SU = 2408;
  /** {@code RESULTS_SPATIAL_UTIL.C_FEATURE_CLASS_SKEY_FOR_COVER}. */
  static final long SKEY_FOREST_COVER = 2067;

  static final String COMMENT = "Created from Exhibit A";

  /** {@code GET_CUT_BLOCK_GEOMETRY}: the prime block's non-null Exhibit A polygon. */
  static final String SOURCE = " FROM the.cut_block_geom cbg, the.cut_block_open_admin cboa"
      + " WHERE cbg.cb_skey = cboa.cb_skey AND cboa.opening_prime_licence_ind = 'Y'"
      + " AND cboa.opening_id = :opening AND cbg.geometry IS NOT NULL";
  static final String COUNT_SOURCE = "SELECT COUNT(*)" + SOURCE;
  static final String AREA = "ROUND(SDO_GEOM.SDO_AREA(cbg.geometry, 0.0005) / 10000, 4)";
  static final String PERIMETER = "ROUND(SDO_GEOM.SDO_LENGTH(cbg.geometry, 0.0005), 4)";

  /** The trigger's {@code (:NEW.geometry IS NOT NULL AND :OLD.geometry IS NULL) OR RELATE(...) = 'FALSE'}. */
  static final String GEOMETRY_CHANGES = "SELECT CASE WHEN g.geometry IS NULL"
      + " OR SDO_GEOM.RELATE(g.geometry, 'EQUAL', cbg.geometry, 0.0005) = 'FALSE' THEN 'Y' ELSE 'N' END"
      + " FROM %s g, the.cut_block_geom cbg, the.cut_block_open_admin cboa"
      + " WHERE cbg.cb_skey = cboa.cb_skey AND cboa.opening_prime_licence_ind = 'Y'"
      + " AND cboa.opening_id = :opening AND cbg.geometry IS NOT NULL AND g.%s = :key";

  /** One target table of the package. */
  enum Target {
    /** {@code CREATE_OPENING_GEOMETRY}: also capture method, data source, observation date NULL and the comment. */
    OPENING("the.opening_geometry", "opening_id", SKEY_OPENING, true, GeoTable.OPENING_GEOMETRY),
    /** {@code CREATE_SSU_GEOMETRY}. */
    SSU("the.stocking_standard_geometry", "stocking_standard_unit_id", SKEY_SU, false,
        GeoTable.STOCKING_STANDARD_GEOMETRY),
    /** {@code CREATE_SSU_AMEND_GEOMETRY} (no audit trigger). */
    SSU_AMEND("the.stocking_standard_amd_geometry", "stocking_standard_unit_id", SKEY_SU, false, null),
    /** {@code CREATE_FOREST_COVER_GEOMETRY} (no audit trigger). */
    FOREST_COVER("the.forest_cover_geometry", "forest_cover_id", SKEY_FOREST_COVER, false, null);

    final String table;
    final String key;
    final long skey;
    final boolean openingColumns;
    final GeoTable audited;

    Target(String table, String key, long skey, boolean openingColumns, GeoTable audited) {
      this.table = table;
      this.key = key;
      this.skey = skey;
      this.openingColumns = openingColumns;
      this.audited = audited;
    }

    /** The package's {@code INIT(id)}: the existing row's revision count. */
    String init() {
      return "SELECT revision_count FROM " + table + " WHERE " + key + " = :key FOR UPDATE";
    }

    /** {@code add}: every column; the ones the procedure did not set are NULL. */
    String insert() {
      return "INSERT INTO " + table + " (" + key + ", geometry, feature_area, feature_perimeter,"
          + " capture_method_code, data_source_code, feature_class_skey, observation_date, data_quality_comment,"
          + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
          + " SELECT :key, cbg.geometry, " + AREA + ", " + PERIMETER + ", NULL, NULL, :skey, NULL, "
          + (openingColumns ? "'" + COMMENT + "'" : "NULL") + ", :user, SYSDATE, :user, SYSDATE, 1" + SOURCE;
    }

    /** {@code change}: only the columns the procedure set ({@code DECODE(gb_x,'Y',...)}), revision + 1. */
    String update() {
      return "UPDATE " + table + " g SET (geometry, feature_area, feature_perimeter) = (SELECT cbg.geometry, "
          + AREA + ", " + PERIMETER + SOURCE + "),"
          + (openingColumns ? " capture_method_code = NULL, data_source_code = NULL, observation_date = NULL,"
              + " data_quality_comment = '" + COMMENT + "'," : "")
          + " feature_class_skey = :skey, update_userid = :user, update_timestamp = SYSDATE,"
          + " revision_count = revision_count + 1 WHERE g." + key + " = :key AND g.revision_count = :rc";
    }
  }

  private final NamedParameterJdbcTemplate jdbc;
  private final GeoAudit geoAudit;

  public GeoExhibitA(NamedParameterJdbcTemplate jdbc, GeoAudit geoAudit) {
    this.jdbc = jdbc;
    this.geoAudit = geoAudit;
  }

  @Override
  public void createOpeningGeometry(long openingId, String userId) {
    create(Target.OPENING, openingId, openingId, userId);
  }

  @Override
  public void createSsuGeometry(long openingId, long ssuId, String userId) {
    create(Target.SSU, openingId, ssuId, userId);
  }

  @Override
  public void createSsuAmendGeometry(long openingId, long ssuId, String userId) {
    create(Target.SSU_AMEND, openingId, ssuId, userId);
  }

  @Override
  public void createForestCoverGeometry(long openingId, long forestCoverId, String userId) {
    create(Target.FOREST_COVER, openingId, forestCoverId, userId);
  }

  void create(Target t, long openingId, long key, String userId) {
    MapSqlParameterSource p = new MapSqlParameterSource("opening", openingId)
        .addValue("key", key)
        .addValue("user", userId)
        .addValue("skey", t.skey);
    // GET_CUT_BLOCK_GEOMETRY: SELECT ... INTO (NO_DATA_FOUND / TOO_MANY_ROWS).
    Integer n = jdbc.queryForObject(COUNT_SOURCE, p, Integer.class);
    if (n == null || n == 0) throw new BusinessRuleException(RuleViolation.error(NO_GEOMETRY));
    if (n > 1) throw new BusinessRuleException(RuleViolation.error(TOO_MANY));

    List<Long> rc = jdbc.queryForList(t.init(), p, Long.class);
    if (rc.isEmpty() || rc.get(0) == null) {
      jdbc.update(t.insert(), p);
      if (t.audited != null) geoAudit.inserted(t.audited, key);
      return;
    }
    boolean audited = t.audited != null && geoAudit.active();
    Map<String, Object> before = audited ? geoAudit.attributes(t.audited, key) : null;
    boolean geometryChanged = audited && "Y".equals(jdbc.queryForObject(
        String.format(GEOMETRY_CHANGES, t.table, t.key), p, String.class));
    RevisionCheck.requireOneRow(jdbc.update(t.update(), p.addValue("rc", rc.get(0))));
    if (audited) {
      geoAudit.updated(t.audited, key, before, geoAudit.attributes(t.audited, key), geometryChanged);
    }
  }
}
