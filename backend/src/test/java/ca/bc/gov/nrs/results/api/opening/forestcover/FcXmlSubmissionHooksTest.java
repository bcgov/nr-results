package ca.bc.gov.nrs.results.api.opening.forestcover;

import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.d;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.polygon;
import static ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.GeometrySource;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.SubmittedGeometry;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcFixtures.FakeLookups;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** The phase 9 (XML upload) hooks of the shared forest cover core: sub_cur row (1) and the submitted geometry. */
class FcXmlSubmissionHooksTest {

  /** {@code RESULTS_GET_SPATIAL_RQRD_DATE} with a NULL category finds no row. */
  private static FcLookups requiredOnlyForFtml(FakeLookups f) {
    return new FcLookups() {
      @Override public boolean codeEffective(CodeTable t, String c) { return f.codeEffective(t, c); }
      @Override public boolean statusTypeXref(String s, String t) { return f.statusTypeXref(s, t); }
      @Override public long existingPolygonCount(long o, String p) { return f.existingPolygonCount(o, p); }
      @Override public List<Integer> existingReferenceYears(long o, String p) { return f.existingReferenceYears(o, p); }
      @Override public Optional<String> openingCategory(long o) { return f.openingCategory(o); }
      @Override public boolean isCategoryPlan(String c) { return f.isCategoryPlan(c); }
      @Override public long disturbanceCount(long o) { return f.disturbanceCount(o); }
      @Override public LocalDate spatialRequiredDate(String c, String a) {
        return "FTML".equals(c) ? LocalDate.of(2008, 4, 1) : null;
      }
      @Override public BigDecimal primeOpeningGrossArea(long o) { return f.primeOpeningGrossArea(o); }
      @Override public List<Long> ssuIds(long o, String su) { return f.ssuIds(o, su); }
      @Override public LocalDate today() { return f.today(); }
    };
  }

  private static List<Integer> numbers(FcValidator v, FcContext ctx) {
    FcAccumulation acc = new FcAccumulation(ctx, List.of(polygon(100, "1")), List.of(),
        List.of(FcFixtures.layer(100, 500, "I")), List.of(FcFixtures.species(100, 500, "PL", "100", "20", "5.0", 1)),
        List.of());
    return v.validate(acc).stream().map(FcError::number).toList();
  }

  @Test
  void subCurRowOneWinsEvenWithANullCategory() {
    FcValidator v = new FcValidator(requiredOnlyForFtml(new FakeLookups()));
    // Online: no opening temp row, the stored category FTML is used -> 205.
    assertThat(numbers(v, FcContext.online("U"))).containsExactly(205);
    // XML with an OpeningDefinition: row (1) with the accumulated (NULL) category wins -> no 205.
    FcContext xml = new FcContext("U", 7L, LocalDate.of(2026, 11, 2), "U", null, d("100"), Map.of(), true);
    assertThat(numbers(v, xml)).isEmpty();
    // The 7-argument constructor keeps the old behaviour (a submitted category means a row).
    assertThat(new FcContext("U", 7L, null, "U", "FTML", null, Map.of()).submittedOpeningRow()).isTrue();
    assertThat(new FcContext("U", 7L, null, "U", null, null, Map.of()).submittedOpeningRow()).isFalse();
  }

  @Test
  void submittedGeometryIsInsertedOrChanged() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    FakeLookups lookups = new FakeLookups();
    lookups.existingPolygons.put("1", 1L);
    FcProcessor processor = new FcProcessor(jdbc, mock(AuditService.class), mock(LandStatusService.class),
        mock(ExhibitASpatial.class), new FcValidator(lookups));
    PolygonRow spatialOnly = new PolygonRow(0, 42, 100, null, null, "1", null, null, null, null, null, null, null,
        null, null, null, 7L, "U", null, GeometrySource.SUBMITTED, null, d("3.0"), false);
    SubmittedGeometry g = new SubmittedGeometry("POLYGON ((0 0, 1 0, 1 1, 0 0))", 1000003005, "GPS", "FLD",
        LocalDate.of(2026, 1, 2), "ok");
    FcAccumulation acc = new FcAccumulation(new FcContext("U", 7L, null, null, null, null, Map.of(), false),
        List.of(spatialOnly), List.of(), List.of(), List.of(), List.of(), Map.of(100L, g));

    when(jdbc.queryForList(eq(FcProcessor.GEOMETRY_EXISTS), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(List.of());
    processor.process(acc);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).update(eq(FcProcessor.INSERT_SUBMITTED_GEOMETRY), p.capture());
    assertThat(p.getValue().getValue("wkt")).isEqualTo(g.wkt());
    assertThat(p.getValue().getValue("srid")).isEqualTo(1000003005);
    assertThat(p.getValue().getValue("skey")).isEqualTo(FcProcessor.SKEY_FOREST_COVER);
    assertThat(p.getValue().getValue("capture")).isEqualTo("GPS");
    assertThat(p.getValue().getValue("target")).isEqualTo(100L);
    verify(jdbc, never()).update(eq(FcProcessor.INSERT_FC), any(SqlParameterSource.class));

    when(jdbc.queryForList(eq(FcProcessor.GEOMETRY_EXISTS), any(SqlParameterSource.class), eq(Long.class)))
        .thenReturn(List.of(3L));
    processor.process(acc);
    verify(jdbc).update(eq(FcProcessor.CHANGE_SUBMITTED_GEOMETRY), p.capture());
    assertThat(p.getValue().getValue("rc")).isEqualTo(3L);
  }

  @Test
  void anOnlineAccumulationHasNoSubmittedGeometry() {
    FcAccumulation online = FcFixtures.acc(List.of(with(polygon(100, "1"), Map.of())), List.of(), List.of(),
        List.of(), List.of());
    assertThat(online.submittedGeometries()).isEmpty();
  }
}
