package ca.bc.gov.nrs.results.api.opening.stocking.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS313 list and the RESULTS_314_STCKNG_STD_HIS_DET.GET branches. */
class StdsHistoryServiceTest {

  private final StdsHistoryDao dao = mock(StdsHistoryDao.class);
  private final TombstoneService tombstones = mock(TombstoneService.class);
  private final StdsHistoryService service = new StdsHistoryService(dao, tombstones);
  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", "");

  private static final long OP = 42L;
  private static final long BASE = 20L;
  private static final long COMP = 10L;

  private static StdsHistoryDao.EventRow ev(long id) {
    return new StdsHistoryDao.EventRow(id, "AMD", 2L, 3, new BigDecimal("12.50"), "IDIR\\A", null,
        "2020-01-02 01:30 PM", "IDIR\\B", "2020-01-05", "Opening Amended");
  }

  private static StdsHistoryDao.DetailRow det(long event, long ssu, String su) {
    return new StdsHistoryDao.DetailRow(event, ssu, su, null, new BigDecimal("10.0"), null, null, null, "Y", null,
        null, null, null, null, null, null, null, null, "ICH", null, null, null, null, null, null);
  }

  @BeforeEach
  void setUp() {
    when(dao.previousEventId(OP, BASE)).thenReturn(COMP);
    when(dao.event(OP, BASE)).thenReturn(Optional.of(ev(BASE)));
    when(dao.event(OP, COMP)).thenReturn(Optional.of(ev(COMP)));
  }

  @Test
  void listChecksViewAccessAndFormatsRows() {
    when(dao.events(OP)).thenReturn(List.of(ev(BASE)));
    StdsHistory313Row r = service.list(OP, USER).get(0);
    verify(tombstones).requireViewable(OP, USER);
    assertThat(r.stockingEventHistoryId()).isEqualTo(BASE);
    assertThat(r.totalNar()).isEqualTo("12.5");
    assertThat(r.suCount()).isEqualTo("3");
    assertThat(r.esfSubmissionId()).isEmpty();
    assertThat(r.amendEventTimestamp()).isEqualTo("2020-01-02 01:30 PM");
  }

  @Test
  void listSqlIsNewestFirstWithATieBreaker() {
    assertThat(StdsHistoryDao.LIST_SQL).endsWith("ORDER BY seh.entry_timestamp DESC, seh.stocking_event_history_id DESC")
        .contains("NVL(oah.submitted_by_userid, seh.entry_userid)")
        .contains("'YYYY-MM-DD HH:MI AM'");
  }

  @Test
  void entryWithoutSuShowsTheMinimumSuOfBothEvents() {
    when(dao.minSu(OP, List.of(BASE))).thenReturn(101L);
    when(dao.minSu(OP, List.of(COMP))).thenReturn(100L);
    when(dao.suList(OP, List.of(BASE, COMP))).thenReturn(List.of(100L, 101L));
    when(dao.countSus(List.of(BASE, COMP))).thenReturn(2L);
    when(dao.minSu(OP, List.of(BASE, COMP))).thenReturn(100L);
    when(dao.details(OP, COMP, 100L)).thenReturn(List.of(det(COMP, 100L, "A")));
    when(dao.details(OP, BASE, 100L)).thenReturn(List.of());

    StdsHistory314Detail d = service.detail(OP, BASE, null, USER);
    assertThat(d.suIds()).containsExactly("100", "101");
    assertThat(d.baseUnit()).isNull(); // SU 100 was deleted in the base event
    assertThat(d.compareUnit().suId()).isEqualTo("A");
    assertThat(d.compare().stockingEventHistoryId()).isEqualTo("10");
  }

  @Test
  void requestedSuInTheBaseEventForcesTheCompareSide() {
    when(dao.suInEvent(OP, BASE, 101L)).thenReturn(true);
    when(dao.suInEvent(OP, COMP, 101L)).thenReturn(false);
    when(dao.minSu(OP, List.of(COMP))).thenReturn(100L);
    when(dao.suMatchesEvent(BASE, 101L)).thenReturn(true);
    when(dao.details(OP, BASE, 101L)).thenReturn(List.of(det(BASE, 101L, "B")));
    when(dao.details(OP, COMP, 101L)).thenReturn(List.of());

    StdsHistory314Detail d = service.detail(OP, BASE, 101L, USER);
    assertThat(d.baseUnit().suId()).isEqualTo("B");
    assertThat(d.compareUnit()).isNull(); // added in the base event
    verify(dao, never()).details(OP, COMP, 100L);
  }

  @Test
  void requestedSuMissingFromTheBaseEventEmptiesTheBaseSide() {
    when(dao.suInEvent(OP, BASE, 100L)).thenReturn(false);
    when(dao.minSu(OP, List.of(BASE))).thenReturn(101L);
    when(dao.suInEvent(OP, COMP, 100L)).thenReturn(true);
    when(dao.suMatchesEvent(BASE, 100L)).thenReturn(false);
    when(dao.details(OP, COMP, 100L)).thenReturn(List.of(det(COMP, 100L, "A")));

    StdsHistory314Detail d = service.detail(OP, BASE, 100L, USER);
    assertThat(d.baseUnit()).isNull();
    assertThat(d.compareUnit().suId()).isEqualTo("A");
    verify(dao, never()).details(OP, BASE, 101L);
  }

  @Test
  void firstEventHasNoCompareSide() {
    when(dao.previousEventId(OP, BASE)).thenReturn(null);
    when(dao.minSu(OP, List.of(BASE))).thenReturn(100L);
    when(dao.countSus(List.of(BASE))).thenReturn(1L);
    when(dao.details(OP, BASE, 100L)).thenReturn(List.of(det(BASE, 100L, "A")));
    StdsHistory314Detail d = service.detail(OP, BASE, null, USER);
    assertThat(d.compare()).isNull();
    assertThat(d.compareUnit()).isNull();
    assertThat(d.baseUnit().suId()).isEqualTo("A");
  }

  @Test
  void aBaseEventOfAnotherOpeningIsNotFound() {
    when(dao.event(OP, BASE)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.detail(OP, BASE, null, USER)).isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  void severalEcologyRowsLeaveTheSideEmpty() {
    when(dao.previousEventId(OP, BASE)).thenReturn(null);
    when(dao.countSus(List.of(BASE))).thenReturn(1L);
    when(dao.minSu(OP, List.of(BASE))).thenReturn(100L);
    when(dao.details(OP, BASE, 100L)).thenReturn(List.of(det(BASE, 100L, "A"), det(BASE, 100L, "A")));
    assertThat(service.detail(OP, BASE, null, USER).baseUnit()).isNull();
  }

  @Test
  void layersFollowStandardsUnitBeanSetLayer() {
    when(dao.previousEventId(OP, BASE)).thenReturn(null);
    when(dao.countSus(List.of(BASE))).thenReturn(1L);
    when(dao.minSu(OP, List.of(BASE))).thenReturn(100L);
    when(dao.details(OP, BASE, 100L)).thenReturn(List.of(det(BASE, 100L, "A")));
    when(dao.layers(BASE, 100L)).thenReturn(List.of(
        new StdsHistoryDao.LayerRow(1L, "I", new BigDecimal("900"), null, null, null, null, null, null, null, null,
            null),
        new StdsHistoryDao.LayerRow(2L, "4", new BigDecimal("1200"), new BigDecimal("2.0"), null, null, null, null,
            null, null, null, null)));
    when(dao.species(BASE, 100L)).thenReturn(Map.of(2L, List.of(
        new StdsHistoryDao.SpeciesRow(2L, "FD", "Douglas-fir", new BigDecimal("1.0"), "Y"))));
    StdsHistory314Detail.Unit u = service.detail(OP, BASE, null, USER).baseUnit();
    assertThat(u.singleLayerInd()).isEqualTo("N"); // the last layer set (by id) is layer 4
    assertThat(u.layers()).extracting(StdsHistory314Detail.Layer::layerCode).containsExactly("I", "4");
    assertThat(u.layers().get(1).minHorizontal()).isEqualTo("2");
    assertThat(u.layers().get(1).species().get(0).speciesDesc()).isEqualTo("Douglas-fir");
    assertThat(u.layers().get(1).species().get(0).minHeight()).isEqualTo("1");
  }

  @Test
  void missingCompareEventSuppressesTheCompareLayers() {
    when(dao.event(OP, COMP)).thenReturn(Optional.empty());
    when(dao.minSu(OP, List.of(BASE))).thenReturn(100L);
    when(dao.minSu(OP, List.of(COMP))).thenReturn(100L);
    when(dao.countSus(List.of(BASE, COMP))).thenReturn(1L);
    when(dao.minSu(OP, List.of(BASE, COMP))).thenReturn(100L);
    when(dao.details(OP, BASE, 100L)).thenReturn(List.of(det(BASE, 100L, "A")));
    when(dao.details(OP, COMP, 100L)).thenReturn(List.of(det(COMP, 100L, "A")));
    StdsHistory314Detail d = service.detail(OP, BASE, null, USER);
    assertThat(d.compare()).isNull();
    assertThat(d.compareUnit()).isNotNull();
    verify(dao, never()).layers(COMP, 100L);
    verify(dao).layers(anyLong(), anyLong());
  }
}
