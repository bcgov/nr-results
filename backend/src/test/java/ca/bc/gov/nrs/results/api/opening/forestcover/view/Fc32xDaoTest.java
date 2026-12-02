package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** The legacy query shapes of RESULTS320 / 321 and the value formats. */
class Fc32xDaoTest {

  @Test
  void summaryIsLayerRowsUnionNonMappedRowsByPolygonLayerSu() {
    assertThat(Fc320Dao.ROWS_SQL).contains(" UNION SELECT").doesNotContain("UNION ALL")
        .endsWith("ORDER BY 5, 7, 4")
        .contains("ssu.standards_unit_id stocking_standard_unit_id, ssu.standards_unit_id ssu_sort")
        .contains("CASE WHEN fcl.forest_cover_layer_code LIKE '%S' THEN NULL ELSE fcl.total_stems_per_ha END")
        .contains("fcls3.species_order = 3")
        .contains("fcn.non_mapped_area silv_polygon_area");
    assertThat(Fc320Dao.FORCOVER_COMMENT_SQL).contains("sc.silv_comment_type_code = 'FORCOVER'")
        .contains("the.forest_cover fc");
    assertThat(Fc320Dao.DISTURBANCE_COUNT_SQL).contains("atu.silv_base_code = 'DN'");
    assertThat(Fc320Dao.LAST_ACTION_SQL).contains("TO_CHAR(MAX(fc.update_timestamp), 'YYYY-MM-DD')");
  }

  @Test
  void summaryRowReadsNumbersAsText() throws Exception {
    ResultSet rs = mock(ResultSet.class);
    when(rs.getLong("forest_cover_id")).thenReturn(9L);
    when(rs.getBigDecimal("silv_polygon_area")).thenReturn(new BigDecimal("12.30"));
    when(rs.getString("tree_species_2")).thenReturn("PL");
    Fc320Row r = Fc320Dao.row(rs);
    assertThat(r.forestCoverId()).isEqualTo(9L);
    assertThat(r.silvPolygonArea()).isEqualTo("12.3");
    assertThat(r.treeSpecies2()).isEqualTo("PL");
    assertThat(r.forestCoverLayerId()).isEmpty();
  }

  @Test
  void polygonCursorHasACurrentAndAnArchiveBranch() {
    assertThat(Fc321Dao.POLYGONS_CURRENT_SQL).contains("FROM the.forest_cover fc")
        .doesNotContain(":dayStart").contains("THEN 'Yes' ELSE 'No'")
        .contains("fc.stocking_status_code || ' - ' || ssc.description")
        .contains("ORDER BY fc.silv_polygon_no, ssu.stocking_standard_unit_id");
    assertThat(Fc321Dao.POLYGONS_HISTORY_SQL).contains("FROM the.forest_cover_archive fc")
        .contains("fc.update_timestamp BETWEEN :dayStart AND :dayEnd")
        .doesNotContain("forest_cover_archive_geometry");
    assertThat(Fc321Dao.FOREST_COVER_IND_SQL).contains("the.forest_cover_archive a")
        .contains("TRUNC(a.update_timestamp) = :day) THEN 'H'").contains("THEN 'C'");
  }

  @Test
  void subReadsStayInsideTheOpeningAndUseTheArchiveTablesForHistory() {
    for (String sql : new String[] {Fc321Dao.LAYERS_CURRENT_SQL, Fc321Dao.SPECIES_CURRENT_SQL,
        Fc321Dao.DAMAGE_CURRENT_SQL, Fc321Dao.NON_MAPPED_CURRENT_SQL}) {
      assertThat(sql).contains("f.opening_id = :openingId").doesNotContain("_arc").doesNotContain("archive");
    }
    assertThat(Fc321Dao.LAYERS_HISTORY_SQL).contains("the.forest_cover_layer_archive fcl")
        .contains("fcl.update_timestamp BETWEEN").contains("the.forest_cover_archive f");
    assertThat(Fc321Dao.SPECIES_HISTORY_SQL).contains("the.forest_cover_layer_species_arc fcls")
        .endsWith("ORDER BY fcls.forest_cover_layer_id, fcls.species_order");
    assertThat(Fc321Dao.DAMAGE_HISTORY_SQL).contains("the.forhealth_rslt_archive fr")
        .endsWith("ORDER BY fr.forest_cover_layer_id, fr.silv_damage_agent_code");
    assertThat(Fc321Dao.NON_MAPPED_HISTORY_SQL).contains("the.forest_cover_non_mapped_arc nm")
        .contains("fc.update_timestamp BETWEEN").contains("fc.opening_id = :openingId");
    assertThat(Fc321Dao.LAYERS_CURRENT_SQL)
        .contains("CASE WHEN fcl.forest_cover_layer_code LIKE '%S' THEN NULL ELSE fcl.total_stems_per_ha END");
  }

  @Test
  void polygonRowFormatsTheLastActionDate() throws Exception {
    ResultSet rs = mock(ResultSet.class);
    when(rs.getTimestamp("update_timestamp")).thenReturn(Timestamp.valueOf(LocalDateTime.of(2020, 1, 2, 0, 0)));
    when(rs.getBigDecimal("stocking_standard_unit_id")).thenReturn(new BigDecimal("100"));
    when(rs.getString("comment_ind")).thenReturn("Yes");
    Fc321Detail.Polygon p = Fc321Dao.polygon(rs);
    assertThat(p.lastActionDate()).isEqualTo("2020-01-02");
    assertThat(p.stockingStandardUnitId()).isEqualTo("100");
    assertThat(p.commentInd()).isEqualTo("Yes");
    assertThat(p.siteIndex()).isEmpty();
  }

  @Test
  void landStatusDayTakesTheFirstTenCharacters() {
    assertThat(Fc321Formats.landStatusDay(null)).isNull();
    assertThat(Fc321Formats.landStatusDay(" ")).isNull();
    assertThat(Fc321Formats.landStatusDay("2019-01-02 01:30:00 PM")).isEqualTo(LocalDate.of(2019, 1, 2));
    assertThat(Fc321Formats.endOfDay(LocalDate.of(2019, 1, 2))).isEqualTo(LocalDateTime.of(2019, 1, 2, 23, 59, 59));
    assertThat(Fc321Formats.jdbcText(new BigDecimal("0.50"))).isEqualTo("0.5");
    assertThat(Fc321Formats.jdbcText(BigDecimal.ZERO)).isEqualTo("0");
  }
}
