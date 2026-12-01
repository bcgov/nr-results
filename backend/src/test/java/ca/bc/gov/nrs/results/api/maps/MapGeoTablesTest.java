package ca.bc.gov.nrs.results.api.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Header / table SQL shapes and the value rules of the map screens. */
class MapGeoTablesTest {

  @Test
  void headerKeepsTheLegacyJoins() {
    assertThat(MapGeoHeaderDao.OPENING_SQL)
        .contains("JOIN the.cut_block_open_admin cboa ON cboa.opening_id = o.opening_id"
            + " AND cboa.opening_prime_licence_ind = 'Y'")
        .contains("LEFT JOIN the.forest_file_client ffc ON ffc.forest_file_id = cboa.forest_file_id")
        .contains("(ffc.forest_file_id IS NULL OR ffc.forest_file_client_type_code = 'A')")
        .contains("ou.org_unit_code || ' - ' || ou.org_unit_name org_unit_name")
        .contains("LPAD(o.mapsheet_square, 3, '0')")
        .doesNotContain("map_image");
    assertThat(MapGeoHeaderDao.ACTIVITY_SQL).contains("FROM the.activity_treatment_unit atu JOIN the.opening o")
        .contains("atu.treatment_amount || ' ' || CASE WHEN atu.treatment_amount IS NULL THEN NULL"
            + " ELSE atu.silv_activity_measurement_code END activity_area")
        .contains("atu.activity_treatment_unit_id = :atuId AND o.opening_id = :openingId");
    assertThat(MapGeoHeaderDao.LAND_STATUS_SQL).contains("ols.np_for_area + ols.np_nat_area")
        .contains("ols.mat_area + ols.nc_br_area) area");
  }

  @Test
  void clientAcronymIsTheSingleRowElseTheNumber() {
    assertThat(MapGeoHeaderDao.acronymOrNumber(List.of("ABC"), "00001")).isEqualTo("ABC");
    assertThat(MapGeoHeaderDao.acronymOrNumber(List.of(), "00001")).isEqualTo("00001");
    assertThat(MapGeoHeaderDao.acronymOrNumber(List.of("A", "B"), "00001")).isEqualTo("00001");
  }

  @Test
  void suTableIsAnInnerJoinOnEcologyOrderedBySu() {
    assertThat(Map335Dao.UNITS_SQL).contains("JOIN the.stocking_ecology se")
        .endsWith("ORDER BY ssu.standards_unit_id, ssu.stocking_standard_unit_id");
  }

  @Test
  void polygonTableHasCurrentAndArchiveBranchesInLegacyOrder() {
    assertThat(Map336Dao.ROWS_CURRENT_SQL).contains("FROM the.forest_cover fc")
        .contains("LEFT JOIN the.forest_cover_layer fcl").contains("LEFT JOIN the.forest_cover_layer_species fcls")
        .doesNotContain("archive").doesNotContain("results_electronic_submission")
        .contains("ORDER BY fc.silv_polygon_no, fcl.forest_cover_layer_code, ssu.standards_unit_id,"
            + " fcls.tree_species_pct DESC");
    assertThat(Map336Dao.ROWS_ARCHIVE_SQL).contains("FROM the.forest_cover_archive fc")
        .contains("fcl.archive_date = fc.archive_date").contains("fcls.archive_date = fcl.archive_date")
        .contains("fc.update_timestamp BETWEEN :dayStart AND :dayEnd");
    assertThat(Map336Dao.FOREST_COVER_IND_SQL).contains("THEN 'H'").contains("THEN 'C'");
  }

  private static Map336Row r(String su, String poly, String layer, String species) {
    return new Map336Row(su, poly, "10", "2000", "18", "MAT", "NAT", "7", layer, "1000", "900", "800", "700",
        species, "40", "20", "60");
  }

  @Test
  void polygonTableBlanksRepeatsAsTheGetLoop() {
    List<Map336Row> out = Map336Dao.blankRepeats(List.of(
        r("A", "1", "I", "PL"),
        r("A", "1", "I", "SX"),
        r("A", "1", "1", "FD"),
        r("A", "2", "I", "PL"),
        r("B", "2", "I", "PL")));
    // 1: first row, all columns.
    assertThat(out.get(0)).isEqualTo(r("A", "1", "I", "PL"));
    // 2: same layer: species columns only.
    assertThat(out.get(1).forestCoverLayerCode()).isEmpty();
    assertThat(out.get(1).totalStemsPerHa()).isEmpty();
    assertThat(out.get(1).silvPolygonNo()).isEmpty();
    assertThat(out.get(1).treeSpeciesCode()).isEqualTo("SX");
    // 3: layer changed: polygon columns blank, layer and stems shown.
    assertThat(out.get(2).silvPolygonNo()).isEmpty();
    assertThat(out.get(2).stockingStatusCode()).isEmpty();
    assertThat(out.get(2).forestCoverLayerCode()).isEqualTo("1");
    assertThat(out.get(2).freeGrowingStemsPerHa()).isEqualTo("700");
    // 4: polygon changed: SU blank only.
    assertThat(out.get(3).standardsUnitId()).isEmpty();
    assertThat(out.get(3).silvPolygonNo()).isEqualTo("2");
    assertThat(out.get(3).silvPolygonArea()).isEqualTo("10");
    // 5: SU changed: everything.
    assertThat(out.get(4)).isEqualTo(r("B", "2", "I", "PL"));
  }

  @Test
  void totalNarRoundsToOneDecimalAsJavaDouble() {
    assertThat(MapGeoFormats.totalNar(List.of())).isEmpty();
    assertThat(MapGeoFormats.totalNar(List.of("10", "2"))).isEqualTo("12.0");
    assertThat(MapGeoFormats.totalNar(List.of("1.24", "", "2.33"))).isEqualTo("3.6");
  }

  @Test
  void datesUseTheLegacyFormats() {
    LocalDateTime d = LocalDateTime.of(2020, 3, 4, 13, 5, 6);
    assertThat(MapGeoFormats.dateTime(d)).isEqualTo("2020-03-04 13:05:06");
    assertThat(MapGeoFormats.day(d)).isEqualTo("2020-03-04");
    assertThat(MapGeoFormats.landStatusDay(null)).isNull();
    assertThat(MapGeoFormats.landStatusDay(" ")).isNull();
    assertThat(MapGeoFormats.landStatusDay("2019-01-02 10:00:00")).isEqualTo(LocalDate.of(2019, 1, 2));
    assertThatThrownBy(() -> MapGeoFormats.landStatusDay("x")).isInstanceOf(IllegalArgumentException.class);
  }
}
