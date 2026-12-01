package ca.bc.gov.nrs.results.api.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** RESULTS335 / 336 / 337 / 342 service rules: tombstone first, header errors, layer composition. */
class MapGeoServicesTest {

  private final UserContext user = new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", "");
  private MapGeoHeaderDao headers;
  private MapGeoDao geo;
  private TombstoneService tombstones;
  private Map335Dao units;
  private Map336Dao polygons;

  private static final MapGeoHeader HEADER = new MapGeoHeader("DCK - Chilliwack", "A123", " 92B 001 1.1 22",
      "Creek", "1/TM", "42", "ACME", "B1", "12.5", "00", "2020-01-02 03:04:05", "", "");

  private static MapGeoLayer layer(String id, MapGeoExtent box) {
    return new MapGeoLayer(id, id, MapGeoLayer.FeatureCollection.of(List.of()), box, box);
  }

  @BeforeEach
  void setUp() {
    headers = mock(MapGeoHeaderDao.class);
    geo = mock(MapGeoDao.class);
    tombstones = mock(TombstoneService.class);
    units = mock(Map335Dao.class);
    polygons = mock(Map336Dao.class);
    when(headers.opening(anyLong())).thenReturn(List.of(new MapGeoHeaderDao.Row(HEADER, "00001")));
    when(geo.opening(anyLong())).thenReturn(layer(MapGeoLayer.OPENING, new MapGeoExtent(0, 0, 1, 1)));
    when(geo.standardsUnits(anyLong())).thenReturn(layer(MapGeoLayer.STANDARDS_UNITS, new MapGeoExtent(0.5, -1, 2, 1)));
    when(geo.forestCover(anyLong(), any())).thenReturn(layer(MapGeoLayer.FOREST_COVER, null));
    when(geo.activity(anyLong(), anyLong())).thenReturn(layer(MapGeoLayer.ACTIVITY, null));
  }

  private static String key(BusinessRuleException e) {
    RuleViolation v = e.getViolations().get(0);
    return v.key() + v.args();
  }

  @Test
  void sitePlanChecksTheTombstoneFirstThenShowsUnitsTotalAndBothLayers() {
    when(units.units(42L)).thenReturn(List.of(new Map335Unit("A", "10.04", "CWH"), new Map335Unit("B", "2", "IDF")));
    MapGeoView v = new Map335Service(headers, units, geo, tombstones).get(42L, user);

    InOrder order = inOrder(tombstones, headers);
    order.verify(tombstones).requireViewable(42L, user);
    order.verify(headers).opening(42L);
    assertThat(v.title()).isEqualTo("RESULTS335 - Site Plan Map");
    assertThat(v.totalNar()).isEqualTo("12.0");
    assertThat(v.layers()).extracting(MapGeoLayer::id)
        .containsExactly(MapGeoLayer.OPENING, MapGeoLayer.STANDARDS_UNITS);
    assertThat(v.extent()).isEqualTo(new MapGeoExtent(0, -1, 2, 1));
  }

  @Test
  void sitePlanWithoutHeaderIsNoRecordsAndTooManyIsTooMany() {
    Map335Service s = new Map335Service(headers, units, geo, tombstones);
    when(headers.opening(42L)).thenReturn(List.of());
    assertThatThrownBy(() -> s.get(42L, user)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.noRecord[]"));
    MapGeoHeaderDao.Row row = new MapGeoHeaderDao.Row(HEADER, "1");
    when(headers.opening(42L)).thenReturn(List.of(row, row));
    assertThatThrownBy(() -> s.get(42L, user)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(key(e)).startsWith("results.web.usr.database.record.toomany[RESULTS_335_SPMAP, GET,")
            .endsWith(", -1422]"));
  }

  @Test
  void aForbiddenTombstoneStopsBeforeAnyRead() {
    when(tombstones.requireViewable(42L, user))
        .thenThrow(new BusinessRuleException(RuleViolation.error("results.error.opening.licensee")));
    assertThatThrownBy(() -> new Map337Service(headers, geo, tombstones).get(42L, 7L, user))
        .isInstanceOf(BusinessRuleException.class);
    verify(headers, never()).activity(anyLong(), anyLong());
    verify(geo, never()).activity(anyLong(), anyLong());
  }

  @Test
  void activityMapWithoutHeaderIsRecordInvalidWithTheTables() {
    when(headers.activity(42L, 7L)).thenReturn(List.of());
    assertThatThrownBy(() -> new Map337Service(headers, geo, tombstones).get(42L, 7L, user))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(key(e))
            .isEqualTo("results.web.usr.database.record.invalid[RESULTS_337_ACTIVITY_MAP, GET, "
                + Map337Service.TABLES + "]"));
  }

  @Test
  void activityMapDrawsTheAtu() {
    when(headers.activity(42L, 7L)).thenReturn(List.of(new MapGeoHeaderDao.Row(HEADER, "1")));
    MapGeoView v = new Map337Service(headers, geo, tombstones).get(42L, 7L, user);
    assertThat(v.layers()).extracting(MapGeoLayer::id).containsExactly(MapGeoLayer.ACTIVITY);
    assertThat(v.extent()).isNull();
    verify(geo).activity(42L, 7L);
  }

  @Test
  void overlayDrawsTheCurrentForestCoverUnderTheSitePlan() {
    MapGeoView v = new Map342Service(headers, geo, tombstones).get(42L, user);
    assertThat(v.layers()).extracting(MapGeoLayer::id)
        .containsExactly(MapGeoLayer.FOREST_COVER, MapGeoLayer.STANDARDS_UNITS, MapGeoLayer.OPENING);
    verify(geo).forestCover(eq(42L), isNull());
  }

  @Test
  void forestCoverWithoutDateIsCurrentWithLatestLandStatus() {
    when(headers.landStatus(42L, null))
        .thenReturn(new MapGeoHeaderDao.LandStatus(LocalDateTime.of(2021, 5, 6, 10, 0), "30.5"));
    when(headers.clientAcronym("00001")).thenReturn("ACM");
    MapGeoView v = new Map336Service(headers, polygons, geo, tombstones).get(42L, null, user);
    assertThat(v.historical()).isFalse();
    assertThat(v.landStatusDate()).isEmpty();
    assertThat(v.header().grossArea()).isEqualTo("30.5");
    assertThat(v.header().clientLocnCode()).isEqualTo("ACM - 00");
    assertThat(v.header().date()).isEqualTo("2021-05-06");
    verify(geo).forestCover(eq(42L), isNull());
    verify(polygons).rows(eq(42L), isNull());
    verify(polygons, never()).forestCoverInd(anyLong(), any());
  }

  @Test
  void forestCoverOfADayIsArchivedUnlessTheIndicatorSaysCurrent() {
    LocalDate day = LocalDate.of(2019, 1, 2);
    Map336Service s = new Map336Service(headers, polygons, geo, tombstones);
    when(polygons.forestCoverInd(42L, day)).thenReturn("H");
    MapGeoView v = s.get(42L, "2019-01-02", user);
    assertThat(v.historical()).isTrue();
    assertThat(v.landStatusDate()).isEqualTo("2019-01-02");
    assertThat(v.header().date()).isEqualTo("2019-01-02");
    verify(geo).forestCover(42L, day);

    when(polygons.forestCoverInd(42L, day)).thenReturn("C");
    assertThat(s.get(42L, "2019-01-02", user).historical()).isFalse();
    when(polygons.forestCoverInd(42L, day)).thenReturn(null);
    assertThat(s.get(42L, "2019-01-02", user).historical()).isTrue();
  }
}
