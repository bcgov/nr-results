package ca.bc.gov.nrs.results.api.opening.tenure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao.CboaKey;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao.Snapshot;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.EmptyResultDataAccessException;

/** RESULTS_305_MULTI_TENURE (V9.00799) ADD / CHANGE / UPDATE_PRIMARY / REMOVE and the action around them. */
class MultiTenureServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final long OPENING = 42L;
  private static final BigDecimal GROSS = new BigDecimal("12.5");
  private static final TombstoneKeyCheck KC =
      new TombstoneKeyCheck(OPENING, TombstoneKeys.ofOpeningId(OPENING), TombstoneKeys.ofOpeningId(OPENING));

  private CboaDao dao;
  private TenureValidationDao openings;
  private TenureValidation validation;
  private CboaMaintenance cboa;
  private OpeningWriteSupport writes;
  private AuditService audit;
  private TombstoneService tombstones;
  private MultiTenureService s;

  @BeforeEach
  void setUp() {
    dao = mock(CboaDao.class);
    openings = mock(TenureValidationDao.class);
    validation = mock(TenureValidation.class);
    cboa = mock(CboaMaintenance.class);
    writes = mock(OpeningWriteSupport.class);
    audit = mock(AuditService.class);
    tombstones = mock(TombstoneService.class);
    s = new MultiTenureService(dao, openings, validation, cboa, writes, audit, tombstones);
    status("APP");
    when(openings.opening(OPENING)).thenReturn(new TenureValidationDao.OpeningInfo(1817L, "FTML"));
    when(dao.list(OPENING)).thenReturn(List.of());
  }

  private void status(String st) {
    when(writes.begin(eq(OPENING), any(), eq(USER))).thenReturn(new OpeningWriteContext(OPENING, st, 3L, USER));
  }

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  private static TenureSaveRequest add(String ff, String cp, String cb, String tm, String ind) {
    return new TenureSaveRequest(KC, null, null, ff, cp, cb, tm, ind);
  }

  private static TenureSaveRequest change(long id, long rc, String ind) {
    return new TenureSaveRequest(KC, id, rc, "A12345", "", "B1", "TM1", ind);
  }

  private static TenureDeleteRequest del(String ff, String cb, String ind, Long rc) {
    return new TenureDeleteRequest(KC, rc, ff, "", cb, "TM1", ind);
  }

  private void validTenure(TenureValues resolved) {
    when(validation.validate(any(), any(), any())).thenReturn(new TenureValidation.Result(List.of(), resolved));
  }

  // ---- GET

  @Test
  void getRunsTheTombstoneViewCheckFirst() {
    s.get(OPENING, USER);
    InOrder o = inOrder(tombstones, dao);
    o.verify(tombstones).requireViewable(OPENING, USER);
    o.verify(dao).list(OPENING);
  }

  // ---- Save: action and MAINLINE

  @Test
  void save_licenceNumberIsMandatoryBeforeAnythingElse() {
    assertThatThrownBy(() -> s.save(OPENING, add("  ", null, null, null, "Yes"), USER)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("sil.error.usr.required");
      assertThat(v.args()).containsExactly("License Number");
      assertThat(v.field()).isEqualTo("forestFileId");
    });
    verifyNoInteractions(writes, audit);
  }

  @Test
  void save_retiredOrAmalgamatedOpeningIsLocked() {
    status("RET");
    assertThatThrownBy(() -> s.save(OPENING, add("A1", null, null, null, "No"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.forbidden"));
    status("AMG");
    assertThatThrownBy(() -> s.save(OPENING, add("A1", null, null, null, "No"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.forbidden"));
    verifyNoInteractions(audit);
  }

  @Test
  void save_startsTheUpdAuditEventWithTheOpeningStatusBeforeTheChecks() {
    when(validation.validate(any(), any(), any())).thenReturn(new TenureValidation.Result(
        List.of(RuleViolation.error("results.web.usr.database.record.LicenceNotFound")), TenureValues.NONE));
    assertThatThrownBy(() -> s.save(OPENING, add("A1", null, null, null, "No"), USER)).isInstanceOf(
        BusinessRuleException.class);
    ArgumentCaptor<AuditEventRequest> r = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(r.capture());
    assertThat(r.getValue().openingId()).isEqualTo(OPENING);
    assertThat(r.getValue().actionCode()).isEqualTo("UPD");
    assertThat(r.getValue().description()).isEqualTo("Opening/related details were modified.");
    assertThat(r.getValue().openingStatus()).isEqualTo("APP");
    assertThat(r.getValue().updateUserId()).isEqualTo("IDIR\\JSMITH");
  }

  @Test
  void save_noAuditEventForAStatusThatCannotBeUpdated() {
    status("DFT");
    validTenure(new TenureValues("A1", null, null, null));
    s.save(OPENING, add("A1", null, null, null, "No"), USER);
    verify(audit, never()).startEvent(any());
  }

  // ---- ADD (body 192-348)

  @Test
  void add_valuesAreTrimmedAndUpperCasedThenValidatedWithTheOpeningDistrictAndCategory() {
    validTenure(new TenureValues("A12345", " ", "B1", "TM1"));
    s.save(OPENING, add(" a12345 ", "", " b1", null, "No"), USER);
    verify(validation).validate(1817L, "FTML", new TenureValues("A12345", null, "B1", null));
  }

  @Test
  void add_validationMessagesStopTheSaveInOrder() {
    when(validation.validate(any(), any(), any())).thenReturn(new TenureValidation.Result(List.of(
        RuleViolation.error("results.web.usr.database.record.LicenceCPNotFound"),
        RuleViolation.error("results.web.usr.database.record.CPNoMark")), TenureValues.NONE));
    assertThatThrownBy(() -> s.save(OPENING, add("A1", "9", null, null, "No"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.LicenceCPNotFound",
            "results.web.usr.database.record.CPNoMark"));
    verifyNoInteractions(cboa);
  }

  @Test
  void add_tenureAlreadyOnAnotherOpening() {
    TenureValues v = new TenureValues("A12345", " ", "B1", "TM1");
    validTenure(v);
    when(dao.countTenureOnOtherOpenings(OPENING, v)).thenReturn(1);
    assertThatThrownBy(() -> s.save(OPENING, add("A12345", null, "B1", null, "No"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.tenureOpening"));
    verifyNoInteractions(cboa);
  }

  @Test
  void add_tenureAlreadyOnThisOpening() {
    TenureValues v = new TenureValues("A12345", " ", "B1", "TM1");
    validTenure(v);
    when(dao.countTenureOnOpening(OPENING, v)).thenReturn(1);
    assertThatThrownBy(() -> s.save(OPENING, add("A12345", null, "B1", null, "No"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.tenureExists"));
  }

  @Test
  void add_noIsNonPrimeAndAnythingElseIsPrime() {
    TenureValues v = new TenureValues("A12345", " ", "B1", "TM1");
    validTenure(v);
    when(cboa.openingGrossArea(OPENING)).thenReturn(GROSS);
    s.save(OPENING, add("A12345", null, "B1", null, "No"), USER);
    verify(cboa).assignTenure(OPENING, v, GROSS, "N", USER);
    s.save(OPENING, add("A12345", null, "B1", null, "Yes"), USER);
    s.save(OPENING, add("A12345", null, "B1", null, ""), USER);
    verify(cboa, org.mockito.Mockito.times(2)).assignTenure(OPENING, v, GROSS, "Y", USER);
  }

  @Test
  void add_theOnlyBlankRowForcesPrimeAndReconcileFollowsWithTheRereadGrossArea() {
    TenureValues v = new TenureValues("A12345", null, null, null);
    validTenure(v);
    when(dao.blankRowCount(OPENING)).thenReturn(1);
    when(cboa.openingGrossArea(OPENING)).thenReturn(null, GROSS);

    s.save(OPENING, add("A12345", null, null, null, "No"), USER);

    InOrder o = inOrder(cboa);
    o.verify(cboa).assignTenure(OPENING, v, null, "Y", USER);
    o.verify(cboa).reconcile(OPENING, GROSS, USER);
  }

  // ---- CHANGE (body 356-476)

  @Test
  void change_onlyTenureCannotBeMadeNonPrime() {
    when(dao.countForOpening(OPENING)).thenReturn(1);
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of(GROSS));
    assertThatThrownBy(() -> s.save(OPENING, change(5L, 2L, "No"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.onePrime"));
  }

  @Test
  void change_noPrimeRowIsTheLegacyUnhandledNoDataFound() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of());
    assertThatThrownBy(() -> s.save(OPENING, change(5L, 2L, "Yes"), USER))
        .isInstanceOf(EmptyResultDataAccessException.class);
  }

  @Test
  void change_twoTenuresSwapWhateverWasAskedForTheNonPrime() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of(GROSS));
    when(dao.primeIds(OPENING)).thenReturn(List.of(7L));
    CboaKey old = new CboaKey(7L, "A1", " ", "B7", "TM1", GROSS);
    CboaKey row = new CboaKey(5L, "A1", " ", "B5", "TM1", null);
    when(dao.otherPrimeRows(OPENING, 5L)).thenReturn(List.of(old));
    when(dao.rowOfOpening(OPENING, 5L)).thenReturn(List.of(row));
    when(dao.unsetOtherPrimes(OPENING, 5L, USER)).thenReturn(1);
    when(dao.makePrime(OPENING, 5L, 2L, USER)).thenReturn(1);

    s.save(OPENING, change(5L, 2L, "No"), USER);

    InOrder o = inOrder(dao, cboa);
    o.verify(dao).unsetOtherPrimes(OPENING, 5L, USER);
    o.verify(cboa).rollUpPrimeChange(OPENING, old, 'Y', 'N', USER);
    o.verify(dao).makePrime(OPENING, 5L, 2L, USER);
    o.verify(cboa).rollUpPrimeChange(OPENING, row, 'N', 'Y', USER);
  }

  @Test
  void change_twoTenuresPrimeCannotBeSetToNo() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of(GROSS));
    when(dao.primeIds(OPENING)).thenReturn(List.of(5L));
    assertThatThrownBy(() -> s.save(OPENING, change(5L, 2L, "No"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.noChangePrimary"));
    // The prime set to Yes again: nothing to do, still "Save successful.".
    s.save(OPENING, change(5L, 2L, "Yes"), USER);
    verify(dao, never()).unsetOtherPrimes(anyLong(), anyLong(), any());
  }

  @Test
  void change_moreThanTwoTenures() {
    when(dao.countForOpening(OPENING)).thenReturn(3);
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of(GROSS));
    when(dao.primeIds(OPENING)).thenReturn(List.of(7L));
    // Prime to No: refused.
    when(dao.primeIds(OPENING)).thenReturn(List.of(5L));
    assertThatThrownBy(() -> s.save(OPENING, change(5L, 2L, "No"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.noChangePrimary"));
    // A non-prime to No: nothing happens.
    when(dao.primeIds(OPENING)).thenReturn(List.of(7L));
    s.save(OPENING, change(5L, 2L, "No"), USER);
    verify(dao, never()).unsetOtherPrimes(anyLong(), anyLong(), any());
    // A non-prime to Yes: UPDATE_PRIMARY.
    when(dao.otherPrimeRows(OPENING, 5L)).thenReturn(List.of());
    when(dao.unsetOtherPrimes(OPENING, 5L, USER)).thenReturn(1);
    when(dao.makePrime(OPENING, 5L, 2L, USER)).thenReturn(1);
    s.save(OPENING, change(5L, 2L, "Yes"), USER);
    verify(dao).makePrime(OPENING, 5L, 2L, USER);
  }

  @Test
  void updatePrimary_staleRowIsTheKeyedModifiedMessageWithLegacysSpace() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of(GROSS));
    when(dao.primeIds(OPENING)).thenReturn(List.of(7L));
    when(dao.otherPrimeRows(OPENING, 5L)).thenReturn(List.of());
    when(dao.unsetOtherPrimes(OPENING, 5L, USER)).thenReturn(1);
    when(dao.makePrime(OPENING, 5L, 2L, USER)).thenReturn(0);
    assertThatThrownBy(() -> s.save(OPENING, change(5L, 2L, "Yes"), USER)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("results.web.usr.database.record.modified");
      assertThat(v.args()).containsExactly("RESULTS_305_MULTI_TENURE", "UPDATE_PRIMARY ", "CUT_BLOCK_OPEN_ADMIN");
    });
  }

  @Test
  void updatePrimary_noOtherPrimeIsModifiedBeforeAnyRollUp() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.primeGrossAreas(OPENING)).thenReturn(List.of(GROSS));
    when(dao.primeIds(OPENING)).thenReturn(List.of(7L));
    when(dao.unsetOtherPrimes(OPENING, 5L, USER)).thenReturn(0);
    assertThatThrownBy(() -> s.save(OPENING, change(5L, 2L, "Yes"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified"));
    verify(cboa, never()).rollUpPrimeChange(anyLong(), any(), anyChar(), anyChar(), any());
  }

  // ---- REMOVE (body 530-707)

  @Test
  void remove_anyLinkedDisturbanceBlocksEveryRemoval() {
    when(dao.disturbanceLinked(OPENING)).thenReturn(true);
    assertThatThrownBy(() -> s.remove(OPENING, 5L, del("A1", "B1", "No", 2L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.disturbanceExists"));
    verify(dao, never()).unlink(anyLong(), anyLong(), anyLong(), any());
  }

  @Test
  void remove_primeCannotBeDeletedWhileOtherTenuresExist() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    assertThatThrownBy(() -> s.remove(OPENING, 5L, del("A1", "B1", "Yes", 2L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.deletePrimary"));
  }

  @Test
  void remove_nonPrimeIsReleasedToFtaRevisionChecked() {
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.unlink(OPENING, 5L, 2L, USER)).thenReturn(1);
    s.remove(OPENING, 5L, del("A1", "B1", "No", 2L), USER);
    verify(dao).unlink(OPENING, 5L, 2L, USER);
    verify(dao, never()).insertBlankRow(anyLong(), any(), any());

    when(dao.unlink(OPENING, 5L, 2L, USER)).thenReturn(0);
    assertThatThrownBy(() -> s.remove(OPENING, 5L, del("A1", "B1", "No", 2L), USER)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("results.web.usr.database.record.modified");
      assertThat(v.args()).containsExactly("RESULTS_305_MULTI_TENURE", "REMOVE", "CUT_BLOCK_OPEN_ADMIN");
    });
  }

  @Test
  void remove_lastTenureIsMandatoryForASitePlanCategory() {
    when(dao.countForOpening(OPENING)).thenReturn(1);
    when(openings.openCategory(OPENING)).thenReturn("FTML");
    when(openings.siteplanCategoryCount("FTML")).thenReturn(1);
    assertThatThrownBy(() -> s.remove(OPENING, 5L, del("A1", "B1", "Yes", 2L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.noDelete"));
    verify(dao, never()).insertBlankRow(anyLong(), any(), any());
  }

  @Test
  void remove_lastFullTenureRecreatesTheBlankPrimeRowAndReleasesTheTenure() {
    Snapshot snap = new Snapshot(GROSS, BigDecimal.ONE, null, null);
    when(dao.countForOpening(OPENING)).thenReturn(1);
    when(dao.snapshotOfRow(OPENING, 5L)).thenReturn(List.of(snap));
    when(dao.unlink(OPENING, 5L, 2L, USER)).thenReturn(1);

    s.remove(OPENING, 5L, del("A1", "B1", "Yes", 2L), USER);

    InOrder o = inOrder(dao);
    o.verify(dao).insertBlankRow(OPENING, snap, USER);
    o.verify(dao).unlink(OPENING, 5L, 2L, USER);
    verify(dao, never()).deleteRow(anyLong(), anyLong(), anyLong());
  }

  @Test
  void remove_lastPartialTenureIsPhysicallyDeleted() {
    when(dao.countForOpening(OPENING)).thenReturn(1);
    when(dao.snapshotOfRow(OPENING, 5L)).thenReturn(List.of(new Snapshot(GROSS, null, null, null)));
    when(dao.deleteRow(OPENING, 5L, 2L)).thenReturn(1);

    s.remove(OPENING, 5L, del("A1", "", "Yes", 2L), USER);

    verify(dao).insertBlankRow(eq(OPENING), any(), eq(USER));
    verify(dao).deleteRow(OPENING, 5L, 2L);
    verify(dao, never()).unlink(anyLong(), anyLong(), anyLong(), any());
  }

  @Test
  void remove_staleLastTenureRollsBackTheNewBlankRow() {
    when(dao.countForOpening(OPENING)).thenReturn(1);
    when(dao.snapshotOfRow(OPENING, 5L)).thenReturn(List.of(new Snapshot(GROSS, null, null, null)));
    when(dao.unlink(OPENING, 5L, 2L, USER)).thenReturn(0);
    assertThatThrownBy(() -> s.remove(OPENING, 5L, del("A1", "B1", "Yes", 2L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified"));
  }

  @Test
  void remove_blankIndicatorDoesNothing() {
    when(dao.countForOpening(OPENING)).thenReturn(1);
    s.remove(OPENING, 5L, del("A1", "B1", "", 2L), USER);
    verify(dao, never()).unlink(anyLong(), anyLong(), anyLong(), any());
    verify(dao, never()).deleteRow(anyLong(), anyLong(), anyLong());
  }

  @Test
  void remove_runsTheWriteTemplateFirst() {
    status("RET");
    assertThatThrownBy(() -> s.remove(OPENING, 5L, del("A1", "B1", "No", 2L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.forbidden"));
    verify(writes).begin(OPENING, KC, USER);
    verify(dao, never()).disturbanceLinked(anyLong());
  }

  @Test
  void remove_returnsTheRereadList() {
    TenureRow row = new TenureRow(9L, "A1", "", "B9", "TM1", "", "", "No", "42", 1L, "", "", "");
    when(dao.list(OPENING)).thenReturn(List.of(row));
    when(dao.countForOpening(OPENING)).thenReturn(2);
    when(dao.unlink(OPENING, 5L, 2L, USER)).thenReturn(1);
    assertThat(s.remove(OPENING, 5L, del("A1", "B1", "No", 2L), USER).rows()).containsExactly(row);
  }

  @Test
  void normalisingHelpers() {
    assertThat(MultiTenureService.upper(" a1 ")).isEqualTo("A1");
    assertThat(MultiTenureService.upper("   ")).isNull();
    assertThat(MultiTenureService.trimToNull(null)).isNull();
  }
}
