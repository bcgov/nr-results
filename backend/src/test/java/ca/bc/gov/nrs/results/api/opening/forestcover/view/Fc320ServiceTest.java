package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** RESULTS320 GET and the Results320ForestCovSummForm link rules. */
class Fc320ServiceTest {

  private static final long OP = 42L;
  private static final UserContext ADMIN = new UserContext("IDIR\\A", "RESULTS_SYSTEM_ADMIN", true, 1L, "D", "", "");
  private static final UserContext UPDATER = new UserContext("IDIR\\U", "RESULTS_UPDATE", true, 1L, "D", "", "");

  private final Fc320Dao dao = mock(Fc320Dao.class);
  private final TombstoneService tombstones = mock(TombstoneService.class);
  private final WebadeActions webade = mock(WebadeActions.class);
  private final Fc320Service service = new Fc320Service(dao, tombstones, webade);

  private static Tombstone tomb(String status, String category, boolean edit) {
    return new Tombstone(TombstoneKeys.ofOpeningId(OP), status, "", "", "", "", "", "", "", category, 3L, edit, edit);
  }

  private static Fc320Row row() {
    return new Fc320Row(9L, "11", "A", "1", "", "I", "10.5", "9", "MAT", "", "1990", "FD", "", "", "1200", "", "",
        "");
  }

  private void given(Tombstone t, UserContext u, List<Fc320Row> rows, boolean disturbance) {
    when(tombstones.requireViewable(OP, u)).thenReturn(t);
    when(dao.rows(OP)).thenReturn(rows);
    when(dao.disturbanceExists(OP)).thenReturn(disturbance);
    when(dao.lastActionDate(OP)).thenReturn(rows.isEmpty() ? null : "2020-01-02");
    when(dao.forestCoverCommentExists(OP)).thenReturn(true);
    when(webade.can(Fc320Service.FC_SAVE_ACTION)).thenReturn(true);
  }

  @Test
  void getChecksViewAccessAndFillsTheHeader() {
    given(tomb("APP", "FTML", true), UPDATER, List.of(row()), true);
    Fc320Summary s = service.get(OP, UPDATER);
    verify(tombstones).requireViewable(OP, UPDATER);
    assertThat(s.lastActionDate()).isEqualTo("2020-01-02");
    assertThat(s.commentInd()).isEqualTo("Yes");
    assertThat(s.openingCategory()).isEqualTo("FTML");
    assertThat(s.disturbanceExists()).isTrue();
    assertThat(s.rows()).hasSize(1);
    assertThat(s.newEnabled()).isTrue();
    assertThat(s.historyEnabled()).isTrue();
    assertThat(s.deleteEnabled()).isFalse();
  }

  @Test
  void emptyForestCoverHasNoHistoryNorDelete() {
    given(tomb("APP", "NREQ", true), ADMIN, List.of(), false);
    Fc320Summary s = service.get(OP, ADMIN);
    assertThat(s.lastActionDate()).isEmpty();
    assertThat(s.historyEnabled()).isFalse();
    assertThat(s.deleteEnabled()).isFalse();
    assertThat(s.newEnabled()).isTrue();
  }

  @Test
  void deleteNeedsSystemAdminRowsAndStatus() {
    given(tomb("APP", "NREQ", false), ADMIN, List.of(row()), false);
    assertThat(service.get(OP, ADMIN).deleteEnabled()).isTrue();
    assertThat(Fc320Service.deleteEnabled(1, false, "APP")).isFalse();
    assertThat(Fc320Service.deleteEnabled(0, true, "APP")).isFalse();
    assertThat(Fc320Service.deleteEnabled(1, true, "FG")).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"AMG", "AMD", "DFT", "SUB", "amd"})
  void amalgamatedAmendedDraftAndSubmittedBlockNewAndDelete(String status) {
    assertThat(Fc320Service.deleteEnabled(5, true, status)).isFalse();
    assertThat(Fc320Service.newEnabled(status, true, "NREQ", false)).isFalse();
  }

  @Test
  void newNeedsTheSaveActionAndOpeningSecurity() {
    given(tomb("APP", "NREQ", false), UPDATER, List.of(row()), false);
    assertThat(service.get(OP, UPDATER).newEnabled()).isFalse();
    given(tomb("APP", "NREQ", true), UPDATER, List.of(row()), false);
    when(webade.can(Fc320Service.FC_SAVE_ACTION)).thenReturn(false);
    assertThat(service.get(OP, UPDATER).newEnabled()).isFalse();
  }

  @Test
  void ftCategoriesNeedADisturbanceForNew() {
    assertThat(Fc320Service.newEnabled("APP", true, "FTML", false)).isFalse();
    assertThat(Fc320Service.newEnabled("APP", true, "FTML", true)).isTrue();
    assertThat(Fc320Service.newEnabled("APP", true, "NREQ", false)).isTrue();
    assertThat(Fc320Service.newEnabled("RET", true, "", false)).isTrue();
  }
}
