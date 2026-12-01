package ca.bc.gov.nrs.results.api.maps;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The live map layers (USER DECISION Q12: live web maps instead of the pre-rendered
 * {@code *_MAP_IMAGE} JPEGs). Each read returns the geometry of one legacy legend entry as GeoJSON
 * in WGS84, computed in the database so the geometry never leaves Oracle as an SDO object:
 *
 * <ul>
 *   <li>The stored geometries carry SRID 1000003005 (the legacy BC Albers registration in
 *       USER_SDO_GEOM_METADATA, docs/legacy/plsql-catalog.md §2.14) or none. They are relabelled as
 *       EPSG 3005 (BC Albers, the same projection) before {@code SDO_CS.TRANSFORM(..., 4326)}, so the
 *       transform never depends on the legacy SRID being registered in MDSYS.CS_SRS.</li>
 *   <li>{@code SDO_UTIL.TO_GEOJSON} (Oracle 12.2+) writes the GeoJSON geometry. Fallback if the
 *       database lacks it: {@code SDO_UTIL.TO_WKTGEOMETRY} plus a WKT parser in the frontend.</li>
 *   <li>The bounding boxes replace RESULTS_MAP_BOUNDING_VALUES / RESULTS_FCMAP_BOUNDING_VALUES,
 *       which read the box stored with the rendered image; here it is the box of the features
 *       actually drawn (WGS84 for the web map, BC Albers for the legacy MapView link).</li>
 * </ul>
 *
 * <p>Sources (the layers the legacy map renderer drew, {@code RESULTS_MAP_IMAGE.GetOpeningInfo /
 * GetSUInfo / GetFCInfo}): OPENING_GEOMETRY, STOCKING_STANDARD_GEOMETRY, FOREST_COVER_GEOMETRY or
 * FOREST_COVER_ARCHIVE_GEOMETRY, ACTIVITY_TREATMENT_GEOMETRY. Read-only. SQL is unverified against
 * Oracle (no database in the build).
 */
@Repository
public class MapGeoDao {

  /** BC Albers (NAD83), the projection of the legacy SRID 1000003005. */
  static final int BC_ALBERS = 3005;
  /** WGS84 lon/lat, what GeoJSON and the web map expect. */
  static final int WGS84 = 4326;

  /** Relabel as EPSG 3005 then transform to WGS84. {@code col} must be alias-qualified (object attributes). */
  static String wgs84(String col) {
    return "SDO_CS.TRANSFORM(SDO_GEOMETRY(" + col + ".sdo_gtype, " + BC_ALBERS + ", " + col + ".sdo_point, "
        + col + ".sdo_elem_info, " + col + ".sdo_ordinates), " + WGS84 + ")";
  }

  private static String mbr(String g, String prefix) {
    return " SDO_GEOM.SDO_MIN_MBR_ORDINATE(" + g + ", 1) " + prefix + "min_x,"
        + " SDO_GEOM.SDO_MIN_MBR_ORDINATE(" + g + ", 2) " + prefix + "min_y,"
        + " SDO_GEOM.SDO_MAX_MBR_ORDINATE(" + g + ", 1) " + prefix + "max_x,"
        + " SDO_GEOM.SDO_MAX_MBR_ORDINATE(" + g + ", 2) " + prefix + "max_y";
  }

  /**
   * {@code SELECT <props>, geojson, WGS84 box, Albers box FROM (SELECT <inner>, a = stored geometry,
   * g = WGS84 geometry FROM ...) t ORDER BY ...}: the transform runs once per row.
   */
  static String layerSql(String props, String innerSelect, String geometryCol, String fromWhere, String orderBy) {
    return "SELECT " + props + ", SDO_UTIL.TO_GEOJSON(t.g) geojson," + mbr("t.g", "") + "," + mbr("t.a", "a_")
        + " FROM (SELECT " + innerSelect + ", " + geometryCol + " a, " + wgs84(geometryCol) + " g " + fromWhere
        + ") t ORDER BY " + orderBy;
  }

  /** Silviculture Opening: OPENING_GEOMETRY (one row per opening). */
  static final String OPENING_SQL = layerSql("t.opening_id", "og.opening_id", "og.geometry",
      "FROM the.opening_geometry og WHERE og.opening_id = :openingId", "t.opening_id");

  /** Stocking Standards Units: STOCKING_STANDARD_GEOMETRY of the opening's SUs, labelled with the SU id. */
  static final String STANDARDS_UNITS_SQL = layerSql(
      "t.stocking_standard_unit_id, t.standards_unit_id, t.net_area",
      "ssu.stocking_standard_unit_id, ssu.standards_unit_id, ssu.net_area", "ssg.geometry",
      "FROM the.stocking_standard_unit ssu JOIN the.stocking_standard_geometry ssg"
          + " ON ssg.stocking_standard_unit_id = ssu.stocking_standard_unit_id"
          + " WHERE ssu.opening_id = :openingId",
      "t.standards_unit_id, t.stocking_standard_unit_id");

  private static final String FC_PROPS = "t.forest_cover_id, t.silv_polygon_no, t.silv_polygon_area,"
      + " t.standards_unit_id, t.stocking_status_code, t.stocking_type_code";
  private static final String FC_INNER = "fc.forest_cover_id, fc.silv_polygon_no, fc.silv_polygon_area,"
      + " ssu.standards_unit_id, fc.stocking_status_code, fc.stocking_type_code";
  private static final String FC_ORDER = "t.silv_polygon_no, t.forest_cover_id";

  /** Silviculture Forest Cover, current: FOREST_COVER_GEOMETRY, labelled with the polygon number. */
  static final String FOREST_COVER_CURRENT_SQL = layerSql(FC_PROPS, FC_INNER, "fcg.geometry",
      "FROM the.forest_cover fc JOIN the.forest_cover_geometry fcg ON fcg.forest_cover_id = fc.forest_cover_id"
          + " LEFT JOIN the.stocking_standard_unit ssu ON ssu.stocking_standard_unit_id = fc.stocking_standard_unit_id"
          + " WHERE fc.opening_id = :openingId",
      FC_ORDER);

  /**
   * Silviculture Forest Cover archived on a land status day: FOREST_COVER_ARCHIVE rows whose
   * original update fell on that day (the RESULTS321 history branch, ptweb 45038), with their
   * FOREST_COVER_ARCHIVE_GEOMETRY of the same archive date.
   */
  static final String FOREST_COVER_ARCHIVE_SQL = layerSql(FC_PROPS, FC_INNER, "fcag.geometry",
      "FROM the.forest_cover_archive fc JOIN the.forest_cover_archive_geometry fcag"
          + " ON fcag.forest_cover_id = fc.forest_cover_id AND fcag.archive_date = fc.archive_date"
          + " LEFT JOIN the.stocking_standard_unit ssu ON ssu.stocking_standard_unit_id = fc.stocking_standard_unit_id"
          + " WHERE fc.opening_id = :openingId AND fc.update_timestamp BETWEEN :dayStart AND :dayEnd",
      FC_ORDER);

  /** Activity: ACTIVITY_TREATMENT_GEOMETRY of one ATU of the opening. */
  static final String ACTIVITY_SQL = layerSql(
      "t.activity_treatment_unit_id, t.silv_base_code, t.silv_technique_code, t.silv_method_code",
      "atu.activity_treatment_unit_id, atu.silv_base_code, atu.silv_technique_code, atu.silv_method_code",
      "atug.geometry",
      "FROM the.activity_treatment_unit atu JOIN the.activity_treatment_geometry atug"
          + " ON atug.activity_treatment_unit_id = atu.activity_treatment_unit_id"
          + " WHERE atu.activity_treatment_unit_id = :atuId AND atu.opening_id = :openingId",
      "t.activity_treatment_unit_id");

  private final NamedParameterJdbcTemplate jdbc;

  public MapGeoDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public MapGeoLayer opening(long openingId) {
    return layer(MapGeoLayer.OPENING, "Silviculture Opening", OPENING_SQL,
        new MapSqlParameterSource("openingId", openingId), rs -> props("openingId", rs.getBigDecimal("opening_id")));
  }

  public MapGeoLayer standardsUnits(long openingId) {
    return layer(MapGeoLayer.STANDARDS_UNITS, "Stocking Standards Unit", STANDARDS_UNITS_SQL,
        new MapSqlParameterSource("openingId", openingId), rs -> {
          Map<String, String> p = props("stockingStandardUnitId", rs.getBigDecimal("stocking_standard_unit_id"));
          p.put("standardsUnitId", nz(rs.getString("standards_unit_id")));
          p.put("netArea", number(rs.getBigDecimal("net_area")));
          return p;
        });
  }

  /** @param archiveDay null = the current forest cover, else the archive of that land status day */
  public MapGeoLayer forestCover(long openingId, LocalDate archiveDay) {
    MapSqlParameterSource params = new MapSqlParameterSource("openingId", openingId);
    if (archiveDay != null) {
      params.addValue("dayStart", Timestamp.valueOf(archiveDay.atStartOfDay()));
      params.addValue("dayEnd", Timestamp.valueOf(archiveDay.plusDays(1).atStartOfDay().minusSeconds(1)));
    }
    return layer(MapGeoLayer.FOREST_COVER, "Silviculture Forest Cover",
        archiveDay == null ? FOREST_COVER_CURRENT_SQL : FOREST_COVER_ARCHIVE_SQL, params, rs -> {
          Map<String, String> p = props("forestCoverId", rs.getBigDecimal("forest_cover_id"));
          p.put("silvPolygonNo", nz(rs.getString("silv_polygon_no")));
          p.put("silvPolygonArea", number(rs.getBigDecimal("silv_polygon_area")));
          p.put("standardsUnitId", nz(rs.getString("standards_unit_id")));
          p.put("stockingStatusCode", nz(rs.getString("stocking_status_code")));
          p.put("stockingTypeCode", nz(rs.getString("stocking_type_code")));
          return p;
        });
  }

  public MapGeoLayer activity(long openingId, long atuId) {
    return layer(MapGeoLayer.ACTIVITY, "Activity", ACTIVITY_SQL,
        new MapSqlParameterSource("openingId", openingId).addValue("atuId", atuId), rs -> {
          Map<String, String> p = props("activityTreatmentUnitId", rs.getBigDecimal("activity_treatment_unit_id"));
          p.put("silvBaseCode", nz(rs.getString("silv_base_code")));
          p.put("silvTechniqueCode", nz(rs.getString("silv_technique_code")));
          p.put("silvMethodCode", nz(rs.getString("silv_method_code")));
          return p;
        });
  }

  @FunctionalInterface
  interface PropsReader {
    Map<String, String> read(ResultSet rs) throws SQLException;
  }

  private MapGeoLayer layer(String id, String title, String sql, MapSqlParameterSource params, PropsReader props) {
    List<MapGeoFeature> features = new ArrayList<>();
    List<MapGeoExtent> boxes = new ArrayList<>();
    List<MapGeoExtent> albers = new ArrayList<>();
    jdbc.query(sql, params, rs -> {
      String geojson = rs.getString("geojson");
      if (geojson == null || geojson.isBlank()) return;
      features.add(MapGeoFeature.of(geojson, props.read(rs)));
      boxes.add(extent(rs, ""));
      albers.add(extent(rs, "a_"));
    });
    return new MapGeoLayer(id, title, MapGeoLayer.FeatureCollection.of(features), MapGeoExtent.union(boxes),
        MapGeoExtent.union(albers));
  }

  /** The row's box, or null when any ordinate is NULL. */
  static MapGeoExtent extent(ResultSet rs, String prefix) throws SQLException {
    BigDecimal minX = rs.getBigDecimal(prefix + "min_x");
    BigDecimal minY = rs.getBigDecimal(prefix + "min_y");
    BigDecimal maxX = rs.getBigDecimal(prefix + "max_x");
    BigDecimal maxY = rs.getBigDecimal(prefix + "max_y");
    if (minX == null || minY == null || maxX == null || maxY == null) return null;
    return new MapGeoExtent(minX.doubleValue(), minY.doubleValue(), maxX.doubleValue(), maxY.doubleValue());
  }

  private static Map<String, String> props(String key, BigDecimal id) {
    Map<String, String> p = new LinkedHashMap<>();
    p.put(key, number(id));
    return p;
  }

  private static String number(BigDecimal n) {
    String s = OracleText.number(n);
    return s == null ? "" : s;
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
