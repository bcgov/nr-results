package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS321: current / historical branch, pager positioning, result-set check, Edit and layer flags. */
class Fc321ServiceTest {

  private static final long OP = 42L;
  private static final UserContext USER = new UserContext("IDIR\\U", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final LocalDate DAY = LocalDate.of(2019, 1, 2);

  private final Fc321Dao dao = mock(Fc321Dao.class);
  private final TombstoneService tombstones = mock(TombstoneService.class);
  private final WebadeActions webade = mock(WebadeActions.class);
  private final Fc321Service service = new Fc321Service(dao, tombstones, webade);

  static Fc321Detail.Polygon poly(long id, String no) {
    return new Fc321Detail.Polygon("No", "2020-01-02", "100", id, no, "10", "9", "1990", "", "", "", "", "", "",
        "", "", "", "", "", "", "", "", "", "", "", "", "A");
  }

  private void tomb(String status, boolean edit) {
    when(tombstones.requireViewable(OP, USER)).thenReturn(
        new Tombstone(TombstoneKeys.ofOpeningId(OP), status, "", "", "", "", "", "", "", "FTML", 3L, edit, edit));
  }

  @BeforeEach
  void setUp() {
    tomb("APP", true);
    when(webade.can(Fc320Service.FC_SAVE_ACTION)).thenReturn(true);
    when(dao.polygons(eq(OP), any())).thenReturn(List.of(poly(1, "1"), poly(2, "2"), poly(3, "3")));
  }

  @Test
  void currentForestCoverReadsTheLiveTablesAndMayBeEdited() {
    Fc321Detail d = service.get(OP, null, null, null, null, USER);
    verify(tombstones).requireViewable(OP, USER);
    verify(dao, never()).forestCoverInd(anyLong(), any());
    verify(dao).polygons(eq(OP), isNull());
    verify(dao).layers(eq(OP), eq(1L), isNull());
    assertThat(d.historical()).isFalse();
    assertThat(d.landStatusDate()).isEmpty();
    assertThat(d.index()).isZero();
    assertThat(d.editEnabled()).isTrue();
    assertThat(d.resultSetChanged()).isFalse();
    assertThat(d.layers()).hasSize(11);
  }

  @Test
  void aDateOfTheCurrentForestCoverReadsTheLiveTablesButIsNotEditable() {
    when(dao.forestCoverInd(OP, DAY)).thenReturn("C");
    Fc321Detail d = service.get(OP, "2019-01-02", null, null, null, USER);
    verify(dao).polygons(eq(OP), isNull());
    assertThat(d.historical()).isFalse();
    assertThat(d.landStatusDate()).isEqualTo("2019-01-02");
    assertThat(d.editEnabled()).isFalse();
  }

  @Test
  void anArchivedOrUnknownDateReadsTheArchive() {
    when(dao.forestCoverInd(OP, DAY)).thenReturn("H");
    assertThat(service.get(OP, "2019-01-02 01:30:00 PM", null, null, null, USER).historical()).isTrue();
    verify(dao).polygons(OP, DAY);
    verify(dao).nonMappedAreas(OP, 1L, DAY);
    when(dao.forestCoverInd(OP, DAY)).thenReturn(null);
    assertThat(service.get(OP, "2019-01-02", null, null, null, USER).historical()).isTrue();
  }

  @Test
  void aBadDateIsRefused() {
    assertThatThrownBy(() -> service.get(OP, "02/01/2019", null, null, null, USER))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theForestCoverIdPositionsThePager() {
    Fc321Detail d = service.get(OP, null, 3L, null, null, USER);
    assertThat(d.index()).isEqualTo(2);
    verify(dao).species(eq(OP), eq(3L), isNull());
    verify(dao).damageAgents(eq(OP), eq(3L), isNull());
    // Not found: the pager offset.
    assertThat(service.get(OP, null, 99L, 1, null, USER).index()).isEqualTo(1);
  }

  @Test
  void aChangedListSizeIsReported() {
    assertThat(service.get(OP, null, null, 1, 3, USER).resultSetChanged()).isFalse();
    assertThat(service.get(OP, null, null, 1, 4, USER).resultSetChanged()).isTrue();
    Fc321Detail past = service.get(OP, null, null, 5, 3, USER);
    assertThat(past.resultSetChanged()).isTrue();
    assertThat(past.index()).isZero();
  }

  @Test
  void noPolygonsIsAnEmptyDetail() {
    when(dao.polygons(eq(OP), any())).thenReturn(List.of());
    Fc321Detail d = service.get(OP, null, null, null, null, USER);
    assertThat(d.index()).isEqualTo(-1);
    assertThat(d.polygons()).isEmpty();
    assertThat(d.layers()).allMatch(l -> !l.show());
  }

  @Test
  void editNeedsStatusSaveRightsAndTheCurrentForestCover() {
    assertThat(Fc321Service.editEnabled("APP", false, true)).isTrue();
    assertThat(Fc321Service.editEnabled("AMG", false, true)).isFalse();
    assertThat(Fc321Service.editEnabled("RET", false, true)).isFalse();
    assertThat(Fc321Service.editEnabled("AMD", false, true)).isTrue();
    assertThat(Fc321Service.editEnabled("APP", true, true)).isFalse();
    assertThat(Fc321Service.editEnabled("APP", false, false)).isFalse();
    tomb("APP", false);
    assertThat(service.get(OP, null, null, null, null, USER).editEnabled()).isFalse();
  }

  @Test
  void aLayerShowsWhenAnyChildRowHasItsCode() {
    List<Fc321Detail.Layer> layers = Fc321Service.layers(
        List.of(new Fc321Detail.LayerValues("5", "I - Inventory", "I", "", "", "", "", "", "")),
        List.of(new Fc321Detail.Species("1s", "1", "FD - Douglas-fir", "100", "", ""),
            new Fc321Detail.Species("I", "1", "PL - pine", "80", "40", "12.5")),
        List.of(new Fc321Detail.DamageAgent("V", "IBM - beetle", "5", "")));
    assertThat(layers).extracting(Fc321Detail.Layer::code)
        .containsExactly("I", "1", "1S", "2", "2S", "3", "3S", "4", "4S", "S", "V");
    assertThat(layers).filteredOn(Fc321Detail.Layer::show).extracting(Fc321Detail.Layer::code)
        .containsExactly("I", "1S", "V");
    assertThat(layers.get(0).description()).isEqualTo("Inventory Layer");
    assertThat(layers.get(0).values()).hasSize(1);
    assertThat(layers.get(0).species()).hasSize(1);
    // The show flag ignores case, the JSP's row filter does not.
    assertThat(layers.get(2).species()).isEmpty();
    assertThat(layers.get(10).damageAgents()).hasSize(1);
  }

  @Test
  void positionKeepsTheLastMatchAsLegacy() {
    List<Fc321Detail.Polygon> p = List.of(poly(7, "1"), poly(7, "2"));
    assertThat(Fc321Service.position(p, 7L, 0)).isEqualTo(1);
    assertThat(Fc321Service.position(p, null, -1)).isZero();
  }
}
