package ca.bc.gov.nrs.results.api.opening.forestcover;

import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.d;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.layer;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.polygon;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.species;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.FakeLookups;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusService;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusWrite;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** PROCESS_FOREST_COVER: archive rule, write order, geometry carry-over, delete, tree species, land status, audit. */
class FcProcessorTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final JdbcTemplate plain = mock(JdbcTemplate.class);
  private final AuditService audit = mock(AuditService.class);
  private final LandStatusService landStatus = mock(LandStatusService.class);
  private final ExhibitASpatial exhibitA = mock(ExhibitASpatial.class);
  private final FakeLookups lookups = new FakeLookups();
  private final FcProcessor processor = new FcProcessor(jdbc, audit, landStatus, exhibitA, new FcValidator(lookups));
  private final List<String> sql = new ArrayList<>();
  private final List<SqlParameterSource> params = new ArrayList<>();

  @BeforeEach
  void setUp() {
    when(jdbc.getJdbcTemplate()).thenReturn(plain);
    when(plain.queryForObject(FcProcessor.ARCHIVE_DATE, Date.class)).thenReturn(Date.valueOf("2026-11-30"));
    when(jdbc.queryForObject(eq(FcProcessor.OPENING_EXISTS), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(1L);
    when(jdbc.queryForList(eq(FcProcessor.LATEST_UPDATE), any(SqlParameterSource.class), eq(Date.class)))
        .thenReturn(List.of(Date.valueOf("2026-11-01")));
    when(jdbc.queryForList(eq(FcProcessor.OLD_IDS), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(List.of(11L, 100L));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenAnswer(i -> {
      sql.add(i.getArgument(0));
      params.add(i.getArgument(1));
      return 1;
    });
    when(landStatus.createLandStatus(42L, FcFixtures.USER))
        .thenReturn(new LandStatusWrite(LandStatusWrite.Outcome.INSERTED, null, null));
  }

  private FcAccumulation accumulation() {
    return FcFixtures.acc(
        List.of(with(polygon(100, "1"), Map.of("source", GeometrySource.ORIGINAL, "geomFc", 11L))),
        List.of(FcFixtures.nonMap(100, "A", "2.5", "NP", "UNN")),
        List.of(layer(100, 500, "1"), layer(100, 501, "2")),
        List.of(species(100, 500, "FD", "40", "20", "5.0", 1), species(100, 500, "PL", "60", null, null, 2),
            species(100, 501, "CW", "100", "30", "9.0", 1)),
        List.of(FcFixtures.damage(900, 100, 500, "DB", "5", null)));
  }

  @Test
  void writesInLegacyOrderAndArchivesOnANewDay() {
    processor.process(accumulation());
    assertThat(sql).containsExactly(
        FcProcessor.ARCHIVE_FC, FcProcessor.ARCHIVE_NONMAP, FcProcessor.ARCHIVE_LAYER, FcProcessor.ARCHIVE_SPECIES,
        FcProcessor.ARCHIVE_FORHEALTH, FcProcessor.ARCHIVE_GEOMETRY,
        FcProcessor.INSERT_FC, FcProcessor.INSERT_NONMAP, FcProcessor.INSERT_LAYER, FcProcessor.INSERT_LAYER,
        FcProcessor.INSERT_SPECIES, FcProcessor.INSERT_SPECIES, FcProcessor.INSERT_SPECIES,
        FcProcessor.INSERT_FORHEALTH,
        FcProcessor.COPY_GEOMETRY,
        FcProcessor.DELETE_FORHEALTH_FC, FcProcessor.DELETE_SPECIES, FcProcessor.DELETE_LAYER,
        FcProcessor.DELETE_NONMAP, FcProcessor.DELETE_GEOMETRY, FcProcessor.DELETE_FC,
        FcProcessor.DELETE_FORHEALTH_OPENING,
        FcProcessor.SET_TREE_SPECIES, FcProcessor.DEFAULT_TREE_SPECIES);

    MapSqlParameterSource fc = (MapSqlParameterSource) params.get(6);
    assertThat(fc.getValue("netArea")).isEqualTo(d("7.5"));
    assertThat(fc.getValue("user")).isEqualTo(FcFixtures.USER);
    // species renumbered by percent: PL (60) first in layer 500
    assertThat(((MapSqlParameterSource) params.get(10)).getValue("code")).isEqualTo("PL");
    assertThat(((MapSqlParameterSource) params.get(10)).getValue("order")).isEqualTo(1);
    assertThat(((MapSqlParameterSource) params.get(11)).getValue("order")).isEqualTo(2);
    // only the previous polygon (11) is deleted
    assertThat(((MapSqlParameterSource) params.get(15)).getValue("fc")).isEqualTo(11L);
    assertThat(((MapSqlParameterSource) params.get(14)).getValue("source")).isEqualTo(11L);
    // tree species from the highest layer ('2' > '1'): its species order 1
    assertThat(((MapSqlParameterSource) params.get(22)).getValue("code")).isEqualTo("CW");

    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("UPD");
    assertThat(ev.getValue().forceEventCreate()).isTrue();
    assertThat(ev.getValue().description()).isEqualTo("Forest Cover Polygon No. 1 (Id=100)");
    assertThat(ev.getValue().updateUserId()).isEqualTo(FcFixtures.USER);
    verify(landStatus).createLandStatus(42L, FcFixtures.USER);
  }

  @Test
  void noArchiveWhenAlreadyUpdatedToday() {
    when(jdbc.queryForList(eq(FcProcessor.LATEST_UPDATE), any(SqlParameterSource.class), eq(Date.class)))
        .thenReturn(List.of(Date.valueOf("2026-11-30")));
    processor.process(accumulation());
    assertThat(sql).doesNotContain(FcProcessor.ARCHIVE_FC).startsWith(FcProcessor.INSERT_FC);
  }

  @Test
  void exhibitAPolygonGetsTheCutBlockGeometry() {
    FcAccumulation a = FcFixtures.acc(List.of(with(polygon(100, "1"), Map.of("source", GeometrySource.EXHIBIT_A))),
        List.of(), List.of(), List.of(), List.of());
    processor.process(a);
    verify(exhibitA).createForestCoverGeometry(42L, 100L, FcFixtures.USER);
    assertThat(sql).doesNotContain(FcProcessor.COPY_GEOMETRY);
  }

  @Test
  void landStatusErrorRollsBack() {
    when(landStatus.createLandStatus(42L, FcFixtures.USER)).thenReturn(new LandStatusWrite(
        LandStatusWrite.Outcome.UPDATED, null, RevisionCheck.modified2()));
    assertThatThrownBy(() -> processor.process(accumulation())).isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void emptySubmissionDoesNothing() {
    processor.process(FcFixtures.acc(List.of(), List.of(), List.of(), List.of(), List.of()));
    assertThat(sql).isEmpty();
    verify(landStatus, never()).createLandStatus(org.mockito.ArgumentMatchers.anyLong(), anyString());
  }

  @Test
  void archiveUsesOneDate() {
    processor.archive(42L);
    assertThat(params).allSatisfy(p -> assertThat(((MapSqlParameterSource) p).getValue("archiveDate"))
        .isEqualTo(Date.valueOf(LocalDate.of(2026, 11, 30))));
  }
}
