package ca.bc.gov.nrs.results.api.opening.landstatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** The legacy DML shapes: once-per-day keying on TRUNC(SYSDATE), and the no-audit variant. */
class LandStatusDaoTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final LandStatusDao dao = new LandStatusDao(jdbc);

  private static final BigDecimal ONE = new BigDecimal("1.0");
  private static final LandStatusAreas AREAS = new LandStatusAreas(ONE, ONE, ONE, ONE, ONE, ONE, ONE, ONE, ONE,
      ONE, new BigDecimal("2.0"));

  @Test
  void insertIsDatedTruncSysdateWithRevisionOneAndTheUserTwice() {
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    dao.insertToday(42L, AREAS, "IDIR\\U");
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).update(eq(LandStatusDao.INSERT_SQL), p.capture());
    assertThat(LandStatusDao.INSERT_SQL)
        .contains("VALUES (:openingId, TRUNC(SYSDATE),")
        .contains(":userId, SYSDATE, :userId, SYSDATE, 1)");
    assertThat(p.getValue().getValue("userId")).isEqualTo("IDIR\\U");
    assertThat(p.getValue().getValue("fgNorm")).isEqualTo(new BigDecimal("2.0"));
  }

  @Test
  void createUpdateStampsTheUserAndBumpsTheRevisionOnTodaysRows() {
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    assertThat(dao.updateToday(42L, AREAS, "IDIR\\U", 4L)).isEqualTo(1);
    assertThat(LandStatusDao.UPDATE_TODAY_SQL)
        .contains("update_userid = :userId, update_timestamp = SYSDATE, revision_count = revision_count + 1")
        .contains("TRUNC(opening_land_status_date) = TRUNC(SYSDATE)")
        .endsWith("AND revision_count = :revisionCount");
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).update(eq(LandStatusDao.UPDATE_TODAY_SQL), p.capture());
    assertThat(p.getValue().getValue("revisionCount")).isEqualTo(4L);
  }

  @Test
  void fgDeclarationUpdateTouchesNoAuditColumnAndKeepsTheRevision() {
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    LocalDateTime day = LocalDateTime.of(2021, 3, 4, 10, 11, 12);
    dao.updateAreasOnly(42L, AREAS, day, 5L);
    assertThat(LandStatusDao.UPDATE_AREAS_ONLY_SQL)
        .doesNotContain("update_userid").doesNotContain("update_timestamp")
        .doesNotContain("revision_count + 1")
        .contains("TRUNC(opening_land_status_date) = TRUNC(:landStatusDate)");
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).update(eq(LandStatusDao.UPDATE_AREAS_ONLY_SQL), p.capture());
    assertThat(p.getValue().getValue("landStatusDate")).isEqualTo(Timestamp.valueOf(day));
    assertThat(p.getValue().getValue("revisionCount")).isEqualTo(5L);
  }

  @Test
  void bothUpdatesSetTheElevenAreaColumns() {
    for (String col : List.of("np_unn_area", "np_nat_area", "np_for_area", "nsr_npl_area", "nsr_nat_area",
        "nsr_pl_area", "sr_art_area", "sr_nat_area", "nc_br_area", "mat_area", "fg_norm_area")) {
      assertThat(LandStatusDao.UPDATE_TODAY_SQL).contains(col + " = :");
      assertThat(LandStatusDao.UPDATE_AREAS_ONLY_SQL).contains(col + " = :");
      assertThat(LandStatusDao.INSERT_SQL).contains(col);
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void todaysRowIsFoundByTruncSysdate() {
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(List.of(7L));
    assertThat(dao.todaysRevision(42L)).contains(7L);
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbc).queryForList(sql.capture(), any(SqlParameterSource.class), eq(Long.class));
    assertThat(sql.getValue()).contains("TRUNC(opening_land_status_date) = TRUNC(SYSDATE)");
  }

  @Test
  void landStatusDateIsTheMaxOrEmpty() {
    when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Timestamp.class)))
        .thenReturn(Timestamp.valueOf(LocalDateTime.of(2020, 1, 2, 3, 4, 5)), (Timestamp) null);
    assertThat(dao.maxDate(42L)).contains(LocalDateTime.of(2020, 1, 2, 3, 4, 5));
    assertThat(dao.maxDate(42L)).isEmpty();
  }
}
