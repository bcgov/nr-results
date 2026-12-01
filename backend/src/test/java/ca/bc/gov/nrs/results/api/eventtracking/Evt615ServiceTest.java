package ca.bc.gov.nrs.results.api.eventtracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

/** RESULTS_615_EVENT_TRACK_DET.GET rules and the RESULTS615 column labels. */
class Evt615ServiceTest {

  private final Evt610Dao headerDao = mock(Evt610Dao.class);
  private final Evt615Dao dao = mock(Evt615Dao.class);
  private final TombstoneService tombstones = mock(TombstoneService.class);
  private Evt615Service service;
  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", "");
  private static final long OP = 42L;

  @BeforeEach
  void setUp() {
    ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
    messages.setBasenames("messages/legacy", "messages/results");
    messages.setDefaultEncoding("UTF-8");
    messages.setUseCodeAsDefaultMessage(false);
    messages.setFallbackToSystemLocale(false);
    service = new Evt615Service(dao, new Evt610Service(headerDao, tombstones), tombstones, messages);
  }

  private static Evt615Dao.DetailRow det(String table, String column) {
    return new Evt615Dao.DetailRow(table, column, "old", null, "Opening Id: 42", "2020-01-02 01:30PM", "IDIR\\A");
  }

  @Test
  void openingEventWithItsTrailAndLabels() {
    when(dao.openingEvent(OP, 5L)).thenReturn(Optional.of(new Evt615Dao.EventRow("2020-01-02 01:30PM",
        "Opening Amended", 3L)));
    when(headerDao.clientTier(OP, "R")).thenReturn(List.of(new Evt610Dao.HeaderRow("CP", "TM", "CB", "A1", "1",
        "00", "ACME")));
    when(dao.openingDetails(5L)).thenReturn(List.of(
        det("ACTIVITY_TREATMENT_UNIT", "ACTIVITY_LICENSEE_ID"),
        det("OPENING_GEOMETRY", "GEOMETRY"),
        det(null, null)));

    Evt615Detail d = service.opening(OP, 5L, USER);

    verify(tombstones).requireViewable(OP, USER);
    assertThat(d.type()).isEqualTo("O");
    assertThat(d.opening().clientName()).isEqualTo("ACME");
    assertThat(d.standards()).isNull();
    assertThat(d.eventDate()).isEqualTo("2020-01-02 01:30PM");
    assertThat(d.event()).isEqualTo("Opening Amended");
    assertThat(d.amendmentNumber()).isEqualTo("3");
    assertThat(d.rows()).extracting(Evt615Detail.Row::columnLabel)
        .containsExactly("Activity Licensee", "GEOMETRY", "");
    assertThat(d.rows().get(0).newValue()).isEmpty();
    assertThat(d.rows().get(0).businessIdentifier()).isEqualTo("Opening Id: 42");
  }

  @Test
  void anEventOfAnotherOpeningIsNotFound() {
    when(dao.openingEvent(OP, 5L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.opening(OP, 5L, USER)).isInstanceOf(EntityNotFoundException.class);
    verify(dao, never()).openingDetails(anyLong());
  }

  @Test
  void severalClientsInTheTierNamesThe615Package() {
    when(dao.openingEvent(OP, 5L)).thenReturn(Optional.of(new Evt615Dao.EventRow("d", "e", null)));
    Evt610Dao.HeaderRow h = new Evt610Dao.HeaderRow("CP", "TM", "CB", "A1", "1", "00", "ACME");
    when(headerDao.clientTier(OP, "R")).thenReturn(List.of(h, h));
    assertThatThrownBy(() -> service.opening(OP, 5L, USER)).isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args().get(0))
            .isEqualTo("RESULTS_615_EVENT_TRACK_DET"));
  }

  @Test
  void standardsEventShowsTheDateOnlyAndBlanksWhenTheEventIsNotTheRegimes() {
    when(headerDao.regime(9L)).thenReturn(Optional.of(new Evt610Dao.RegimeRow(9L, "Name", "Obj")));
    when(dao.regimeEvent(9L, 5L)).thenReturn(Optional.of(new Evt615Dao.EventRow("2020-01-02", "Submitted", 1L)));
    when(dao.regimeDetails(9L, 5L)).thenReturn(List.of(det("STANDARDS_REGIME", "STANDARDS_REGIME_NAME")));

    Evt615Detail d = service.standards(9L, 5L);
    assertThat(d.type()).isEqualTo("S");
    assertThat(d.standards()).isEqualTo(new Evt610StandardsHeader("9", "Name", "Obj"));
    assertThat(d.eventDate()).isEqualTo("2020-01-02");
    assertThat(d.amendmentNumber()).isEmpty();
    assertThat(d.rows()).extracting(Evt615Detail.Row::columnLabel).containsExactly("STANDARDS_REGIME_NAME");

    when(dao.regimeEvent(9L, 6L)).thenReturn(Optional.empty());
    when(dao.regimeDetails(9L, 6L)).thenReturn(List.of());
    Evt615Detail none = service.standards(9L, 6L);
    assertThat(none.eventDate()).isEmpty();
    assertThat(none.event()).isEmpty();
    assertThat(none.rows()).isEmpty();
  }

  @Test
  void theSqlFollowsThePackage() {
    assertThat(Evt615Dao.REGIME_EVENT_SQL).contains("TO_CHAR(rae.action_date, 'YYYY-MM-DD')");
    assertThat(Evt615Dao.OPENING_EVENT_SQL).contains("'YYYY-MM-DD HH:MIAM'")
        .contains("rae.opening_id = :openingId");
    assertThat(Evt615Dao.OPENING_DETAILS_SQL).endsWith("ORDER BY rad.entry_timestamp, rad.results_audit_detail_id");
    assertThat(Evt615Dao.REGIME_DETAILS_SQL).contains("rae.standards_regime_id = :regimeId");
  }
}
