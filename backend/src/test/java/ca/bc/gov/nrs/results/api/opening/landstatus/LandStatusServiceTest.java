package ca.bc.gov.nrs.results.api.opening.landstatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** RESULTS_LAND_STATUS create / update-current / get-date and the RESULTS330 GET. */
class LandStatusServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_VIEW_ONLY", true, 1817L, "D",
      "", "");

  private LandStatusDao dao;
  private TombstoneService tombstones;
  private LandStatusService service;

  @BeforeEach
  void setUp() {
    dao = mock(LandStatusDao.class);
    tombstones = mock(TombstoneService.class);
    service = new LandStatusService(dao, tombstones);
    when(dao.forestCoverSums(42L)).thenReturn(List.of(new StockingAreaSum("IMM", "ART", new BigDecimal("12.34"))));
    when(dao.nonMappedSums(42L)).thenReturn(List.of(new StockingAreaSum("NP", "RD", new BigDecimal("0.5"))));
    when(dao.fgNormArea(42L)).thenReturn(new BigDecimal("7"));
  }

  private static BigDecimal d(String v) {
    return new BigDecimal(v);
  }

  // ---- CREATE_LAND_STATUS: once per day ----

  @Test
  void createInsertsTodaysRowWhenNoneExists() {
    when(dao.todaysRevision(42L)).thenReturn(Optional.empty());
    LandStatusWrite w = service.createLandStatus(42L, "IDIR\\SUBMITTER");
    assertThat(w.outcome()).isEqualTo(LandStatusWrite.Outcome.INSERTED);
    assertThat(w.failed()).isFalse();
    assertThat(w.areas().srArtArea()).isEqualTo(d("12.3"));
    assertThat(w.areas().npUnnArea()).isEqualTo(d("0.5"));
    assertThat(w.areas().fgNormArea()).isEqualTo(d("7.0"));
    verify(dao).insertToday(42L, w.areas(), "IDIR\\SUBMITTER");
    verify(dao, never()).updateToday(anyLong(), any(), anyString(), anyLong());
  }

  @Test
  void createUpdatesTodaysRowWithTheUserAndTheRevisionJustRead() {
    when(dao.todaysRevision(42L)).thenReturn(Optional.of(3L));
    when(dao.updateToday(eq(42L), any(), eq("IDIR\\SUBMITTER"), eq(3L))).thenReturn(1);
    LandStatusWrite w = service.createLandStatus(42L, "IDIR\\SUBMITTER");
    assertThat(w.outcome()).isEqualTo(LandStatusWrite.Outcome.UPDATED);
    assertThat(w.error()).isNull();
    verify(dao, never()).insertToday(anyLong(), any(), anyString());
    // legacy order: read today's revision, then calculate, then write
    InOrder o = inOrder(dao);
    o.verify(dao).todaysRevision(42L);
    o.verify(dao).forestCoverSums(42L);
    o.verify(dao).updateToday(42L, w.areas(), "IDIR\\SUBMITTER", 3L);
  }

  @Test
  void createReturnsTheKeyedModifiedMessageWhenTheUpdateMatchesNothing() {
    when(dao.todaysRevision(42L)).thenReturn(Optional.of(3L));
    when(dao.updateToday(anyLong(), any(), anyString(), anyLong())).thenReturn(0);
    LandStatusWrite w = service.createLandStatus(42L, "U");
    assertThat(w.error().key()).isEqualTo("results.web.usr.database.record.modified");
    assertThat(w.error().args()).containsExactly("RESULTS_LAND_STATUS", "UPDATE_LAND_STATUS", "OPENING_LAND_STATUS");
    assertThatThrownBy(w::throwIfError).isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void createReturnsTheDuplicateMessageWhenTheDayHasSeveralRows() {
    when(dao.todaysRevision(42L)).thenReturn(Optional.of(1L));
    when(dao.updateToday(anyLong(), any(), anyString(), anyLong())).thenReturn(2);
    RuleViolation e = service.createLandStatus(42L, "U").error();
    assertThat(e.key()).isEqualTo("results.web.usr.database.unexpected");
    assertThat(e.args()).containsExactly("RESULTS_LAND_STATUS", "UPDATE_LAND_STATUS",
        "duplicate land status records exist", "please contact support.");
  }

  // ---- UPDATE_CURRENT_LAND_STATUS: FG declaration variant ----

  @Test
  void updateCurrentDoesNothingWithoutARow() {
    when(dao.latestRow(42L)).thenReturn(Optional.empty());
    LandStatusWrite w = service.updateCurrentLandStatus(42L);
    assertThat(w.outcome()).isEqualTo(LandStatusWrite.Outcome.NO_ROW);
    assertThat(w.areas()).isNull();
    verify(dao, never()).forestCoverSums(anyLong());
    verify(dao, never()).updateAreasOnly(anyLong(), any(), any(), anyLong());
    verify(dao, never()).insertToday(anyLong(), any(), anyString());
  }

  @Test
  void updateCurrentRewritesTheLatestRowsAreasOnly() {
    LocalDateTime latest = LocalDateTime.of(2021, 3, 4, 0, 0);
    when(dao.latestRow(42L)).thenReturn(Optional.of(new LandStatusDao.LatestRow(latest, 5L)));
    when(dao.updateAreasOnly(eq(42L), any(), eq(latest), eq(5L))).thenReturn(1);
    LandStatusWrite w = service.updateCurrentLandStatus(42L);
    assertThat(w.outcome()).isEqualTo(LandStatusWrite.Outcome.UPDATED);
    assertThat(w.error()).isNull();
    verify(dao).updateAreasOnly(42L, w.areas(), latest, 5L);
    verify(dao, never()).updateToday(anyLong(), any(), anyString(), anyLong());
  }

  @Test
  void updateCurrentReportsRowCountErrors() {
    when(dao.latestRow(42L)).thenReturn(Optional.of(new LandStatusDao.LatestRow(LocalDateTime.now(), 1L)));
    when(dao.updateAreasOnly(anyLong(), any(), any(), anyLong())).thenReturn(0, 3);
    assertThat(service.updateCurrentLandStatus(42L).error()).isEqualTo(LandStatusService.MODIFIED);
    assertThat(service.updateCurrentLandStatus(42L).error()).isEqualTo(LandStatusService.DUPLICATES);
  }

  @Test
  void getLandStatusDateIsTheMaxDateOrEmpty() {
    LocalDateTime t = LocalDateTime.of(2020, 1, 2, 13, 14, 15);
    when(dao.maxDate(42L)).thenReturn(Optional.of(t));
    when(dao.maxDate(43L)).thenReturn(Optional.empty());
    assertThat(service.getLandStatusDate(42L)).contains(t);
    assertThat(service.getLandStatusDate(43L)).isEmpty();
  }

  // ---- RESULTS330 GET ----

  @Test
  void indicatorIsYesOnlyWhenThereAreMilestonesAndAllAreDeclared() {
    assertThat(LandStatusService.indicator(0, 0)).isEqualTo("No");
    assertThat(LandStatusService.indicator(3, 2)).isEqualTo("No");
    assertThat(LandStatusService.indicator(3, 3)).isEqualTo("Yes");
  }

  @Test
  void screenChecksViewSecurityFirstThenReadsIndicatorsAndRowsNewestFirst() {
    when(dao.milestoneCounts(42L, "PH")).thenReturn(new LandStatusDao.MilestoneCounts(2, 2));
    when(dao.milestoneCounts(42L, "RG")).thenReturn(new LandStatusDao.MilestoneCounts(2, 1));
    when(dao.milestoneCounts(42L, "FG")).thenReturn(new LandStatusDao.MilestoneCounts(0, 0));
    when(dao.rows(42L)).thenReturn(List.of(
        new LandStatusDao.StoredRow(LocalDateTime.of(2022, 5, 6, 0, 0), d("1.0"), d("2.0"), d("3.0"), d("4.0"),
            d("5.0"), d("6.0"), d("7.0"), d("8.0"), d("9.0"), d("10.0"), d("11.0")),
        new LandStatusDao.StoredRow(LocalDateTime.of(2019, 1, 2, 14, 30), d("0"), d("0"), d("0"), d("0"),
            d("0"), d("0"), d("0"), d("0"), d("0"), d("0"), null)));

    LandStatusScreen s = service.get(42L, USER);

    InOrder o = inOrder(tombstones, dao);
    o.verify(tombstones).requireViewable(42L, USER);
    o.verify(dao).milestoneCounts(42L, "PH");
    assertThat(s.postHarvestInd()).isEqualTo("Yes");
    assertThat(s.regenInd()).isEqualTo("No");
    assertThat(s.freeGrowInd()).isEqualTo("No");
    assertThat(s.rows()).hasSize(2);
    // totals: NP 1+2+3=6, NSR 4+5+6=15, IMM 7+8=15, Other 9+10=19, grand 55; FG not in the grand total
    assertThat(s.rows().get(0)).isEqualTo(new LandStatusScreen.Row("2022-05-06", "1.0", "2.0", "3.0", "6.0",
        "4.0", "5.0", "6.0", "15.0", "7.0", "8.0", "15.0", "9.0", "10.0", "19.0", "11.0", "55.0"));
    // the time of day is not shown; a NULL fg_norm_area is blank
    assertThat(s.rows().get(1).openingLandStatusDate()).isEqualTo("2019-01-02");
    assertThat(s.rows().get(1).npUnnArea()).isEqualTo("0.0");
    assertThat(s.rows().get(1).fgNormArea()).isEmpty();
    assertThat(s.rows().get(1).grandTotal()).isEqualTo("0.0");
  }

  @Test
  void aNullComponentBlanksItsTotalAndTheGrandTotal() {
    LandStatusScreen.Row r = LandStatusService.row(new LandStatusDao.StoredRow(LocalDateTime.of(2022, 1, 1, 0, 0),
        null, d("2.0"), d("3.0"), d("4.0"), d("5.0"), d("6.0"), d("7.0"), d("8.0"), d("9.0"), d("10.0"), d("1")));
    assertThat(r.npUnnArea()).isEmpty();
    assertThat(r.totalNp()).isEmpty();
    assertThat(r.totalNsr()).isEqualTo("15.0");
    assertThat(r.grandTotal()).isEmpty();
  }

  @Test
  void areasFormatWithOneDecimalAndALeadingZero() {
    assertThat(LandStatusService.fmt(d("0.5"))).isEqualTo("0.5");
    assertThat(LandStatusService.fmt(d("123456.7"))).isEqualTo("123456.7");
    assertThat(LandStatusService.fmt(d("-1.5"))).isEqualTo("-1.5");
    assertThat(LandStatusService.fmt(d("12"))).isEqualTo("12.0");
  }

  @Test
  void aTombstoneRefusalStopsTheScreen() {
    when(tombstones.requireViewable(42L, USER)).thenThrow(
        new BusinessRuleException(RuleViolation.error("results.error.opening.licensee")));
    assertThatThrownBy(() -> service.get(42L, USER)).isInstanceOf(BusinessRuleException.class);
    verifyNoInteractions(dao);
  }
}
