package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** RESULTS_PLANTING_RSLT validate / add as 317 SAVE drove them (V9.00874), and the 317 plant stock deletes. */
class Act317PlantStockTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1L, "D", "", "");

  private Act317Dao dao;
  private AtuReader reader;
  private AtuStore store;
  private AuditService audit;
  private Act317PlantStock stock;

  @BeforeEach
  void setUp() {
    dao = mock(Act317Dao.class);
    reader = mock(AtuReader.class);
    store = mock(AtuStore.class);
    audit = mock(AuditService.class);
    stock = new Act317PlantStock(dao, reader, store, audit);
    when(dao.openingOfAtu(9L)).thenReturn(42L);
    when(dao.insertStock(any(), any())).thenReturn(Map.of("PLANT_RSLT_SEQ_NO", 1));
  }

  private void atu(String base, String resultsInd, String technique) {
    Map<String, Object> row = new HashMap<>();
    row.put("ACTIVITY_TREATMENT_UNIT_ID", 9L);
    row.put("OPENING_ID", 42L);
    row.put("SILV_BASE_CODE", base);
    row.put("RESULTS_IND", resultsInd);
    row.put("SILV_TECHNIQUE_CODE", technique);
    row.put("REVISION_COUNT", 2L);
    when(reader.find(9L)).thenReturn(Optional.of(AtuRecord.fromRow(row)));
  }

  private static Act317PlantStock.Stock s(String species, String planted, String lot, String request) {
    return Act317PlantStock.Stock.of(species, planted == null ? null : new BigDecimal(planted), null, "Y", null, lot,
        request);
  }

  @Test
  void mandatoriesWithLeadingSpaceRowLabel() {
    atu("PL", "N", "PL");
    String err = stock.validate(9L, "N", s(null, null, null, null), 2);
    assertThat(err).isEqualTo("sil.error.usr.isrequired: Row 2: Species;sil.error.usr.isrequired: Row 2: Number Planted;");
  }

  @Test
  void actualPlantingNeedsRequestOrLotUnlessCgSeOrNullTechnique() {
    atu("PL", "Y", "PL");
    when(dao.nar(42L)).thenReturn(new BigDecimal("10"));
    assertThat(stock.validate(9L, "Y", s("PLI", "10", null, null), 1))
        .isEqualTo("sil.error.usr.isrequired: Row 1: Either Request ID or Lot Number;");
    atu("PL", "Y", "CG");
    assertThat(stock.validate(9L, "Y", s("PLI", "10", null, null), 1)).isEmpty();
    atu("PL", "Y", null);
    assertThat(stock.validate(9L, "Y", s("PLI", "10", null, null), 1)).isEmpty();
  }

  @Test
  void directSeedingAlwaysNeedsALotEvenWithARequest() {
    atu("DS", "Y", "DS");
    when(dao.request(any(), any(), any(), any())).thenReturn(new Act317Dao.Request("PLI", 5L, "A", null, null));
    assertThat(stock.validate(9L, "Y", s("PLI", "10", null, "2006DCR0001"), 1))
        .startsWith("sil.error.usr.isrequired: Row 1: Lot Number;");
  }

  @Test
  void toleranceCountsTheRowOnlyAgainstSuNar() {
    atu("PL", "Y", "CG");
    when(dao.nar(42L)).thenReturn(new BigDecimal("1"));
    assertThat(stock.validate(9L, "Y", s("PLI", "3001", null, null), 3))
        .isEqualTo("results.web.usr.database.planted.tolerance.row:3;");
    assertThat(stock.validate(9L, "Y", s("PLI", "3000", null, null), 3)).isEmpty();
    atu("DS", "Y", "DS");
    assertThat(stock.validate(9L, "Y", s("PLI", "100000", "12345", null), 1))
        .contains("results.web.usr.database.planted.tolerance.row:1;");
  }

  @Test
  void lotNotFoundAndWrongSpecies() {
    atu("PL", "N", "PL");
    assertThat(stock.validate(9L, "N", s("PLI", "1", "12345", null), 1))
        .isEqualTo("results.web.error.usr.lot_not_found.row:1;");
    when(dao.lot("12345", null)).thenReturn(new Act317Dao.Lot("12345", "SX"));
    assertThat(stock.validate(9L, "N", s("PLI", "1", "12345", null), 1))
        .isEqualTo("results.web.error.usr.invalid_species_for_lot.row:1;");
  }

  @Test
  void vegLotByLeadingV() {
    Act317PlantStock.Stock v = s("PLI", "1", "V1200", null);
    assertThat(v.vegLot()).isEqualTo("V1200");
    assertThat(v.seedlot()).isNull();
  }

  @Test
  void validRequestOverwritesKeysLotsAndSpecies() {
    atu("PL", "N", "PL");
    when(dao.request(new BigDecimal("2006"), "DCR", new BigDecimal("1"), "A"))
        .thenReturn(new Act317Dao.Request("FDC", 77L, "A", "60012", null));
    Act317PlantStock.Stock row = s(null, "1", null, " 2006dcr0001 ");
    String err = stock.validate(9L, "N", row, 1);
    assertThat(err).isEqualTo("sil.error.usr.isrequired: Row 1: Species;");
    assertThat(row.species()).isEqualTo("FDC");
    assertThat(row.requestSkey()).isEqualTo(77L);
    assertThat(row.seedlot()).isEqualTo("60012");
  }

  @Test
  void requestNotFoundAndDisagreement() {
    atu("PL", "N", "PL");
    assertThat(stock.validate(9L, "N", s("PLI", "1", null, "2006DCR0001"), 1))
        .isEqualTo("results.web.usr.database.record.SRQRqstNRF.row:1;");
    when(dao.lot("12345", null)).thenReturn(new Act317Dao.Lot("12345", "PLI"));
    when(dao.request(any(), any(), any(), any())).thenReturn(new Act317Dao.Request("PLI", 5L, "A", "99999", null));
    assertThat(stock.validate(9L, "N", s("PLI", "1", "12345", "2006DCR0001"), 1))
        .isEqualTo("results.web.usr.database.record.LotSpeciesRqstAgree.row:1;");
  }

  @Test
  void nonNumericRequestIsBadSrqRequestAndStopsTheRow() {
    atu("PL", "N", "PL");
    assertThat(stock.validate(9L, "N", s("PLI", "1", "12345", "20X6DCR0001"), 4))
        .isEqualTo("results.web.usr.database.record.BadSRQRqst.row:4;");
    verify(dao, never()).lot(any(), any());
  }

  @Test
  void beyondLimitOverPlanted() {
    atu("PL", "N", "PL");
    Act317PlantStock.Stock row = Act317PlantStock.Stock.of("PLI", BigDecimal.ONE, BigDecimal.TEN, "Y", null, null,
        null);
    assertThat(stock.validate(9L, "N", row, 1)).isEqualTo("results.web.usr.database.planted.beyond.row:1;");
  }

  @Test
  void saveInsertsValidRowsAuditsRefreshesAndThrowsAllErrors() {
    atu("PL", "N", "CG");
    stock.save(9L, "N", List.of(s("PLI", "1", null, null)), USER);
    InOrder o = inOrder(dao, audit, store);
    ArgumentCaptor<Act317Dao.NewStock> c = ArgumentCaptor.forClass(Act317Dao.NewStock.class);
    o.verify(dao).insertStock(c.capture(), eq("IDIR\\JSMITH"));
    o.verify(audit).record(eq("PLANTING_RSLT"), eq("I"), eq(null), any());
    o.verify(store).refreshActualPlanted(9L, "N", USER);
    assertThat(c.getValue().cbst()).isEqualTo("Y");

    assertThatThrownBy(() -> stock.save(9L, "N", List.of(s(null, "1", null, null), s("PLI", "2", null, null)), USER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations()).containsExactly(
            RuleViolation.error("sil.error.usr.isrequired", " Row 1: Species")));
  }

  @Test
  void deletesAreAuditedRowByRow() {
    Map<String, Object> r = Map.of("PLANT_RSLT_SEQ_NO", 1);
    when(dao.deleteStock(9L, "Y")).thenReturn(List.of(r, r));
    stock.deleteFor(9L, "Y");
    verify(audit, org.mockito.Mockito.times(2)).record("PLANTING_RSLT", "D", r, null);
    when(dao.deleteAllStock(9L)).thenReturn(List.of(r));
    stock.deleteAll(9L);
    verify(audit, org.mockito.Mockito.times(3)).record("PLANTING_RSLT", "D", r, null);
    verify(store, never()).refreshActualPlanted(anyLong(), any(), any());
  }
}
