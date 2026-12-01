package ca.bc.gov.nrs.results.api.opening.stocking.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** The legacy DML / query shapes of RESULTS310, CREATE_AMENDMENT and SUBMIT_AMENDMENT. */
class Ssu310DaoTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final Ssu310Dao dao = new Ssu310Dao(jdbc);

  @Test
  void unitsAreTheOpeningsSusOrderedByLabel() {
    assertThat(Ssu310Dao.UNITS_SQL)
        .contains("WHERE ssu.opening_id = :openingId")
        .endsWith("ORDER BY ssu.standards_unit_id")
        .contains("DECODE(sm.silv_milestone_type_code, 'NR', 'N', 'Y')")
        .contains("sm.declared_date IS NOT NULL")
        .contains("sm.silv_milestone_type_code = 'RG'");
  }

  @Test
  void layersStayInsideTheOpening() {
    assertThat(Ssu310Dao.LAYERS_SQL).contains("ssu.opening_id = :openingId")
        .contains("sl.stocking_layer_code || ' - ' || slc.description");
  }

  @Test
  void fspIdListTakesTheFirstFourXrefRowsThenSortsThem() {
    when(jdbc.queryForList(eq(Ssu310Dao.FSP_XREF_SQL), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(List.of(9L, 3L, 7L, 5L, 1L));
    assertThat(dao.fspIds(55L)).containsExactly(3L, 5L, 7L, 9L);
  }

  @Test
  void fspAmendmentNumberIsTheLatestApprovedOrInEffect() {
    assertThat(Ssu310Dao.FSP_AMD_NUM_SQL).contains("fsp_status_code IN ('APP', 'INE')").contains("MAX(");
  }

  @Test
  void createAmendmentCopiesWithTheSameIdsAuditColumnsAndRevisions() {
    assertThat(Ssu310Dao.NEXT_AMD_SQL).contains("NVL(MAX(opening_amendment_number), 0) + 1");
    assertThat(Ssu310Dao.INSERT_OAH_SQL).contains(":userId, SYSDATE, NULL, NULL, NULL, :userId, SYSDATE, :userId, SYSDATE, 1)");
    assertThat(Ssu310Dao.INSERT_SSU_AMD_SQL).contains("SELECT stocking_standard_unit_id, opening_id")
        .contains("NULL, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count");
    assertThat(Ssu310Dao.INSERT_SE_AMD_SQL).contains("FROM the.stocking_ecology WHERE opening_id = :openingId");
    assertThat(Ssu310Dao.INSERT_SL_AMD_SQL).contains("FROM the.stocking_layer WHERE opening_id = :openingId");
    assertThat(Ssu310Dao.INSERT_SLS_AMD_SQL).contains("(SELECT stocking_layer_id FROM the.stocking_layer WHERE opening_id = :openingId)");
    assertThat(Ssu310Dao.OPENING_TO_AMD_SQL).contains("opening_status_code = 'AMD'")
        .contains("revision_count = revision_count + 1").doesNotContain("AND revision_count");
  }

  @Test
  void createAmendmentSsuRowCarriesTheDerivedObligations() {
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    dao.insertSsuAmd(100L, new ApprovedSu.Obligations("N", null, null, null, null, null, java.math.BigDecimal.ONE,
        java.math.BigDecimal.TEN, null));
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).update(eq(Ssu310Dao.INSERT_SSU_AMD_SQL), p.capture());
    assertThat(p.getValue().getValue("obligationInd")).isEqualTo("N");
    assertThat(p.getValue().getValue("nrLate")).isEqualTo(java.math.BigDecimal.TEN);
    assertThat(p.getValue().getValue("ssuId")).isEqualTo(100L);
  }

  @Test
  void submitChecksTheOpeningRevisionButNotTheHistoryRow() {
    assertThat(Ssu310Dao.SUBMIT_OAH_SQL).contains("submitted_by_userid = :userId").contains("submitted_date = SYSDATE")
        .doesNotContain(":revisionCount");
    assertThat(Ssu310Dao.SUBMIT_OPENING_SQL).contains("opening_status_code = 'SUB'")
        .endsWith("AND revision_count = :revisionCount");
    assertThat(Ssu310Dao.CURRENT_AMD_SQL).contains("o.opening_status_code IN ('AMD', 'SUB')");
  }
}
