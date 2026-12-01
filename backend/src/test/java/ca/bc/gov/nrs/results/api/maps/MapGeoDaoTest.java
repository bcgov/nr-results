package ca.bc.gov.nrs.results.api.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** The live map layer SQL (geometry stays in Oracle, transformed to WGS84 there) and the GeoJSON shape. */
class MapGeoDaoTest {

  @Test
  void geometryIsRelabelledAsBcAlbersThenTransformedToWgs84InSql() {
    assertThat(MapGeoDao.wgs84("og.geometry")).isEqualTo("SDO_CS.TRANSFORM(SDO_GEOMETRY(og.geometry.sdo_gtype, 3005,"
        + " og.geometry.sdo_point, og.geometry.sdo_elem_info, og.geometry.sdo_ordinates), 4326)");
    for (String sql : new String[] {MapGeoDao.OPENING_SQL, MapGeoDao.STANDARDS_UNITS_SQL,
        MapGeoDao.FOREST_COVER_CURRENT_SQL, MapGeoDao.FOREST_COVER_ARCHIVE_SQL, MapGeoDao.ACTIVITY_SQL}) {
      assertThat(sql).contains("SDO_UTIL.TO_GEOJSON(t.g) geojson")
          .contains("SDO_GEOM.SDO_MIN_MBR_ORDINATE(t.g, 1) min_x")
          .contains("SDO_GEOM.SDO_MAX_MBR_ORDINATE(t.a, 2) a_max_y")
          .contains(", 4326) g ");
    }
  }

  @Test
  void eachLayerReadsItsLegacyGeometryTable() {
    assertThat(MapGeoDao.OPENING_SQL).contains("FROM the.opening_geometry og WHERE og.opening_id = :openingId");
    assertThat(MapGeoDao.STANDARDS_UNITS_SQL).contains("JOIN the.stocking_standard_geometry ssg")
        .contains("ssu.opening_id = :openingId").endsWith("ORDER BY t.standards_unit_id, t.stocking_standard_unit_id");
    assertThat(MapGeoDao.FOREST_COVER_CURRENT_SQL).contains("JOIN the.forest_cover_geometry fcg")
        .doesNotContain("archive").doesNotContain(":dayStart");
    assertThat(MapGeoDao.FOREST_COVER_ARCHIVE_SQL).contains("FROM the.forest_cover_archive fc")
        .contains("fcag.archive_date = fc.archive_date")
        .contains("fc.update_timestamp BETWEEN :dayStart AND :dayEnd");
    assertThat(MapGeoDao.ACTIVITY_SQL).contains("JOIN the.activity_treatment_geometry atug")
        .contains("atu.activity_treatment_unit_id = :atuId AND atu.opening_id = :openingId");
  }

  @Test
  void layerCollectsFeaturesAndTheirBoxesAndSkipsNullGeometry() throws Exception {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    ResultSet rs = mock(ResultSet.class);
    when(rs.getString("geojson")).thenReturn("{\"type\":\"Polygon\",\"coordinates\":[]}", (String) null);
    when(rs.getBigDecimal("opening_id")).thenReturn(new BigDecimal("42"));
    when(rs.getBigDecimal("min_x")).thenReturn(new BigDecimal("-125.5"));
    when(rs.getBigDecimal("min_y")).thenReturn(new BigDecimal("50.1"));
    when(rs.getBigDecimal("max_x")).thenReturn(new BigDecimal("-125.4"));
    when(rs.getBigDecimal("max_y")).thenReturn(new BigDecimal("50.2"));
    when(rs.getBigDecimal("a_min_x")).thenReturn(new BigDecimal("1000"));
    when(rs.getBigDecimal("a_min_y")).thenReturn(new BigDecimal("2000"));
    when(rs.getBigDecimal("a_max_x")).thenReturn(new BigDecimal("1100"));
    when(rs.getBigDecimal("a_max_y")).thenReturn(new BigDecimal("2100"));
    doAnswer(inv -> {
      RowCallbackHandler h = inv.getArgument(2);
      h.processRow(rs);
      h.processRow(rs);
      return null;
    }).when(jdbc).query(anyString(), any(MapSqlParameterSource.class), any(RowCallbackHandler.class));

    MapGeoLayer layer = new MapGeoDao(jdbc).opening(42);

    assertThat(layer.id()).isEqualTo(MapGeoLayer.OPENING);
    assertThat(layer.title()).isEqualTo("Silviculture Opening");
    assertThat(layer.featureCollection().features()).hasSize(1);
    assertThat(layer.featureCollection().features().get(0).properties()).containsEntry("openingId", "42");
    assertThat(layer.extent()).isEqualTo(new MapGeoExtent(-125.5, 50.1, -125.4, 50.2));
    assertThat(layer.albersExtent()).isEqualTo(new MapGeoExtent(1000, 2000, 1100, 2100));

    ObjectMapper om = new ObjectMapper();
    JsonNode json = om.readTree(om.writeValueAsString(layer));
    assertThat(json.path("featureCollection").path("type").asText()).isEqualTo("FeatureCollection");
    JsonNode f = json.path("featureCollection").path("features").get(0);
    assertThat(f.path("type").asText()).isEqualTo("Feature");
    assertThat(f.path("geometry").path("type").asText()).isEqualTo("Polygon");
    assertThat(json.has("extent")).isFalse();
    assertThat(json.has("empty")).isFalse();
  }

  @Test
  void archiveDayBindsTheWholeDay() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    new MapGeoDao(jdbc).forestCover(42, LocalDate.of(2019, 1, 2));
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    org.mockito.Mockito.verify(jdbc).query(eq(MapGeoDao.FOREST_COVER_ARCHIVE_SQL), p.capture(),
        any(RowCallbackHandler.class));
    assertThat(p.getValue().getValue("dayStart").toString()).isEqualTo("2019-01-02 00:00:00.0");
    assertThat(p.getValue().getValue("dayEnd").toString()).isEqualTo("2019-01-02 23:59:59.0");
  }

  @Test
  void extentUnionIgnoresMissingBoxes() {
    MapGeoExtent a = new MapGeoExtent(0, 0, 1, 1);
    MapGeoExtent b = new MapGeoExtent(-1, 0.5, 0.5, 2);
    assertThat(MapGeoExtent.union(java.util.Arrays.asList(a, null, b))).isEqualTo(new MapGeoExtent(-1, 0, 1, 2));
    assertThat(MapGeoExtent.union(java.util.Arrays.asList((MapGeoExtent) null))).isNull();
  }
}
