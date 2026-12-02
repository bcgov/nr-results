package ca.bc.gov.nrs.results.api.eventtracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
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
import org.junit.jupiter.api.Test;

/** RESULTS_610_EVENT_TRACK_HIST.GET rules and the RESULTS610 list formatting. */
class Evt610ServiceTest {

  private final Evt610Dao dao = mock(Evt610Dao.class);
  private final TombstoneService tombstones = mock(TombstoneService.class);
  private final Evt610Service service = new Evt610Service(dao, tombstones);
  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", "");
  private static final long OP = 42L;

  private static Evt610Dao.HeaderRow hdr(String client) {
    return new Evt610Dao.HeaderRow("CP1", "TM1", "B1", "A12345", client, "00", client == null ? null : "ACME");
  }

  private static Evt610Dao.EventRow ev(String description, Long auditId, Long sehId) {
    return new Evt610Dao.EventRow(2L, "2020-01-02 01:30PM", "IDIR\\A", "Opening Amended", description, null,
        auditId == null ? null : "No", null, auditId, sehId);
  }

  @Test
  void openingChecksViewAccessAndTakesTheFirstClientTierWithRows() {
    when(dao.clientTier(OP, "R")).thenReturn(List.of());
    when(dao.clientTier(OP, "O")).thenReturn(List.of(hdr("00001234")));
    when(dao.openingEvents(OP)).thenReturn(List.of());

    Evt610History h = service.opening(OP, USER);

    verify(tombstones).requireViewable(OP, USER);
    verify(dao, never()).clientTier(OP, "A");
    assertThat(h.type()).isEqualTo("O");
    assertThat(h.standards()).isNull();
    assertThat(h.opening()).isEqualTo(new Evt610OpeningHeader("42", "CP1", "TM1", "B1", "A12345", "00001234", "00",
        "ACME"));
    assertThat(h.rows()).isEmpty();
  }

  @Test
  void theForestFileClientIsTheLastTierAndNoTierLeavesOnlyTheOpeningId() {
    when(dao.clientTier(eq(OP), eq("A"))).thenReturn(List.of(hdr(null)));
    assertThat(service.openingHeader(OP, Evt610Service.PACKAGE).clientName()).isEmpty();

    when(dao.clientTier(eq(OP), eq("A"))).thenReturn(List.of());
    assertThat(service.openingHeader(OP, Evt610Service.PACKAGE)).isEqualTo(Evt610OpeningHeader.empty(OP));
  }

  @Test
  void severalClientsInTheTierIsThePackagesTooManyRowsError() {
    when(dao.clientTier(OP, "R")).thenReturn(List.of(hdr("1"), hdr("2")));
    assertThatThrownBy(() -> service.opening(OP, USER)).isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> {
          var v = ((BusinessRuleException) e).getViolations().get(0);
          assertThat(v.key()).isEqualTo("results.web.usr.database.record.toomany");
          assertThat(v.args()).containsExactly("RESULTS_610_EVENT_TRACK_HIST", "GET",
              "V_CLIENT_PUBLIC or CUT_BLOCK_OPEN_ADMIN or FOREST_FILE_CLIENT");
        });
    verify(dao, never()).openingEvents(anyLong());
  }

  @Test
  void descriptionsOverFiftyCharactersAreCutForTheList() {
    String fifty = "x".repeat(50);
    Evt610Row exact = Evt610Service.row(ev(fifty, 1L, null));
    assertThat(exact.description()).isEqualTo(fifty);
    assertThat(exact.descriptionTruncated()).isFalse();

    Evt610Row longer = Evt610Service.row(ev(fifty + "yz", 1L, null));
    assertThat(longer.description()).isEqualTo(fifty);
    assertThat(longer.descriptionTruncated()).isTrue();

    Evt610Row nul = Evt610Service.row(ev(null, null, 7L));
    assertThat(nul.description()).isEmpty();
    assertThat(nul.emailSentInd()).isEmpty();
    assertThat(nul.xmlFileName()).isEmpty();
    assertThat(nul.amendmentNumber()).isEqualTo("2");
    assertThat(nul.stockingEventHistoryId()).isEqualTo(7L);
    assertThat(nul.auditEventId()).isNull();
  }

  @Test
  void standardsEchoTheIdAndBlankTheHeaderWhenTheRegimeIsMissing() {
    when(dao.regime(9L)).thenReturn(Optional.empty());
    when(dao.regimeEvents(9L)).thenReturn(List.of(ev("d", 5L, null)));
    Evt610History h = service.standards(9L);
    assertThat(h.type()).isEqualTo("S");
    assertThat(h.opening()).isNull();
    assertThat(h.standards()).isEqualTo(new Evt610StandardsHeader("9", "", ""));
    assertThat(h.rows()).extracting(Evt610Row::auditEventId).containsExactly(5L);

    when(dao.regime(9L)).thenReturn(Optional.of(new Evt610Dao.RegimeRow(9L, "Name", null)));
    assertThat(service.standards(9L).standards()).isEqualTo(new Evt610StandardsHeader("9", "Name", ""));
  }

  @Test
  void theDescriptionPopupReadsTheRowOfTheOpeningOrRegimeOnly() {
    when(dao.openingEventDescription(OP, 5L)).thenReturn(Optional.of("full text"));
    when(dao.stockingEventDescription(OP, 7L)).thenReturn(Optional.of("Opening Amended"));
    when(dao.regimeEventDescription(9L, 5L)).thenReturn(Optional.of("regime text"));

    assertThat(service.openingDescription(OP, 5L, null, USER).description()).isEqualTo("full text");
    assertThat(service.openingDescription(OP, null, 7L, USER).description()).isEqualTo("Opening Amended");
    assertThat(service.standardsDescription(9L, 5L).description()).isEqualTo("regime text");
    verify(tombstones, org.mockito.Mockito.times(2)).requireViewable(OP, USER);

    assertThatThrownBy(() -> service.openingDescription(OP, 6L, null, USER))
        .isInstanceOf(EntityNotFoundException.class);
    assertThatThrownBy(() -> service.openingDescription(OP, null, null, USER))
        .isInstanceOf(EntityNotFoundException.class);
    assertThatThrownBy(() -> service.standardsDescription(9L, 6L)).isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  void theSqlFollowsThePackage() {
    assertThat(Evt610Dao.OPENING_EVENTS_SQL)
        .contains("UNION ALL")
        .contains("DECODE(rae.email_sent_ind, 'Y', 'Yes', 'No')")
        .contains("seh.results_submission_id, NULL, NULL")
        .contains("TO_CHAR(rae.action_date, 'YYYY-MM-DD HH:MIAM')")
        .endsWith("ORDER BY trans_date DESC, audit_event_id DESC NULLS LAST, stocking_event_history_id DESC");
    assertThat(Evt610Dao.REGIME_EVENTS_SQL).contains("rae.standards_regime_id = :regimeId")
        .endsWith("ORDER BY rae.action_date DESC, rae.results_audit_event_id DESC");
    assertThat(Evt610Dao.CUT_BLOCK_CLIENT_TIER_SQL).contains("cboa.opening_prime_licence_ind = 'Y'")
        .contains("fc.client_number, cbc.client_locn_code");
    assertThat(Evt610Dao.FOREST_FILE_CLIENT_TIER_SQL).contains("ffc.forest_file_client_type_code = 'A'");
  }
}
