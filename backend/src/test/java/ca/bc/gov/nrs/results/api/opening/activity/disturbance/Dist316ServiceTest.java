package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuAudit;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** RESULTS316 GET / GET_DEFAULTS / SAVE / REMOVE (V9.00811; Results316DisturbRsltsAction). */
class Dist316ServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final Clock CLOCK =
      Clock.fixed(LocalDate.of(2026, 11, 30).atStartOfDay(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());

  private Dist316Dao dao;
  private Dist316EditDisturbance edit;
  private AtuReader reader;
  private AtuValidator validator;
  private AtuStore store;
  private AtuAudit atuAudit;
  private MilestoneRecalc milestones;
  private CboaMaintenance cboa;
  private OpeningWriteSupport writes;
  private TombstoneService tombstones;
  private StoredObjects objects;
  private Dist316Service service;

  static AtuRecord dn(long id, long opening, String base) {
    Map<String, Object> r = new HashMap<>();
    r.put("ACTIVITY_TREATMENT_UNIT_ID", id);
    r.put("OPENING_ID", opening);
    r.put("SILV_BASE_CODE", base);
    r.put("RESULTS_IND", "Y");
    r.put("DISTURBANCE_CODE", "B");
    r.put("REVISION_COUNT", 4L);
    return AtuRecord.fromRow(r);
  }

  static Map<String, Object> getRow() {
    Map<String, Object> r = new HashMap<>();
    r.put("SILV_BASE_CODE", "DN");
    r.put("DISTURBANCE_CODE", "B");
    r.put("TREATMENT_AMOUNT", new BigDecimal("12.50"));
    r.put("ATU_START_DATE", Timestamp.valueOf("2020-01-01 00:00:00"));
    r.put("RESULTS_IND", "Y");
    r.put("DISTURBANCE_COMPLETED_IND", "N");
    r.put("REVISION_COUNT", 5L);
    return r;
  }

  static Dist316SaveRequest req(String done) {
    return new Dist316SaveRequest(null, 4L, 3L, "", "", "", "", "2020-01-01", done.equals("Y") ? "2020-02-01" : "",
        "12.5", "a1", "", "b1", "B", done);
  }

  @BeforeEach
  void setUp() {
    dao = mock(Dist316Dao.class);
    edit = mock(Dist316EditDisturbance.class);
    reader = mock(AtuReader.class);
    validator = mock(AtuValidator.class);
    store = mock(AtuStore.class);
    atuAudit = mock(AtuAudit.class);
    milestones = mock(MilestoneRecalc.class);
    cboa = mock(CboaMaintenance.class);
    writes = mock(OpeningWriteSupport.class);
    tombstones = mock(TombstoneService.class);
    CodeListService codes = mock(CodeListService.class);
    objects = mock(StoredObjects.class);
    service = new Dist316Service(dao, edit, reader, validator, store, atuAudit, milestones, cboa, writes, tombstones,
        codes, objects, CLOCK);
    when(codes.list(anyString())).thenReturn(List.of());
    when(writes.begin(anyLong(), any(), any())).thenReturn(new OpeningWriteContext(42L, "APP", 3L, USER));
    when(dao.opening(42L)).thenReturn(new Dist316Dao.OpeningInfo(1817L, "FTML"));
    when(dao.get(anyLong(), anyLong())).thenReturn(getRow());
    when(dao.baseDescription("DN")).thenReturn("Denudation");
    when(dao.cboaId(42L, "A1", null, "B1")).thenReturn(77L);
    when(reader.mapRenderInd(anyLong())).thenReturn("N");
    when(edit.validate(any(), any())).thenReturn(List.of());
    when(validator.validate(any())).thenReturn(List.of());
    when(validator.validateRemove(any())).thenReturn(List.of());
    when(store.add(any(), any())).thenReturn(9L);
  }

  @Test
  void newDisturbanceTakesThePrimeLicenceOnlyWithACutBlock() {
    when(dao.primeLicence(42L)).thenReturn(new String[] {"A1", "1", "B1"});
    Dist316Screen s = service.newDisturbance(42L, USER);
    verify(tombstones).requireViewable(42L, USER);
    assertThat(s.drForestFileId()).isEqualTo("A1");
    assertThat(s.drCutBlockId()).isEqualTo("B1");
    assertThat(s.silvBaseCodeDesc()).isEqualTo("DN - Denudation");
    assertThat(s.revisionCount()).isNull();
    when(dao.primeLicence(42L)).thenReturn(new String[] {"A1", "1", null});
    assertThat(service.newDisturbance(42L, USER).drForestFileId()).isEmpty();
  }

  @Test
  void getFormatsTheRowAndFlagsTheLegacyNotFoundWarning() {
    Dist316Screen s = service.get(42L, 9L, USER);
    assertThat(s.silvBaseCodeDesc()).isEqualTo("DN - Denudation");
    assertThat(s.treatmentAmount()).isEqualTo("12.5");
    assertThat(s.disturbanceStartDate()).isEqualTo("2020-01-01");
    assertThat(s.notFoundWarning()).isFalse();
    Map<String, Object> blank = new HashMap<>(Map.of("SILV_BASE_CODE", "DN", "REVISION_COUNT", 1L));
    when(dao.get(42L, 10L)).thenReturn(blank);
    assertThat(service.get(42L, 10L, USER).notFoundWarning()).isTrue();
  }

  @Test
  void getOfAnotherBaseOrMissingActivityIsNotFound() {
    Map<String, Object> pl = new HashMap<>(getRow());
    pl.put("SILV_BASE_CODE", "PL");
    when(dao.get(42L, 11L)).thenReturn(pl);
    assertThatThrownBy(() -> service.get(42L, 11L, USER)).isInstanceOf(EntityNotFoundException.class);
    when(dao.get(42L, 12L)).thenReturn(null);
    assertThatThrownBy(() -> service.get(42L, 12L, USER)).isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  void formErrorsStopBeforeTheKeyCheck() {
    Dist316SaveRequest bad = new Dist316SaveRequest(null, null, 3L, "", "", "", "", "", "", "", "", "", "", "", "N");
    assertThatThrownBy(() -> service.save(42L, null, bad, USER)).isInstanceOf(BusinessRuleException.class);
    verify(writes, never()).begin(anyLong(), any(), any());
  }

  @Test
  void addFollowsTheLegacyOrder() {
    service.save(42L, null, req("Y"), USER);
    ArgumentCaptor<AtuDraft> d = ArgumentCaptor.forClass(AtuDraft.class);
    ArgumentCaptor<Dist316EditDisturbance.Input> in = ArgumentCaptor.forClass(Dist316EditDisturbance.Input.class);
    InOrder o = inOrder(writes, atuAudit, edit, validator, store, milestones, cboa);
    o.verify(writes).begin(42L, null, USER);
    o.verify(atuAudit).updateEventIfUpdatable(42L, "APP", "IDIR\\X");
    o.verify(edit).validate(in.capture(), any());
    o.verify(validator).validate(d.capture());
    o.verify(store).add(any(), any());
    o.verify(milestones).updateCutblockStatus(42L, USER);
    o.verify(cboa).reconcile(42L, null, USER);
    o.verify(writes).touchOpening(42L, 3L, USER);
    assertThat(in.getValue().resultsInd()).isEqualTo("Y");
    assertThat(in.getValue().silvBaseCode()).isEqualTo("DN");
    assertThat(in.getValue().openCategoryCode()).isEqualTo("FTML");
    assertThat(in.getValue().forestFileId()).isEqualTo("A1");
    AtuDraft draft = d.getValue();
    assertThat(draft.value(AtuColumn.RESULTS_IND)).isEqualTo("Y");
    assertThat(draft.value(AtuColumn.ORG_UNIT_NO)).isEqualTo(1817L);
    assertThat(draft.value(AtuColumn.CUT_BLOCK_OPEN_ADMIN_ID)).isEqualTo(77L);
    assertThat(draft.value(AtuColumn.ATU_START_DATE)).isEqualTo(LocalDate.of(2020, 1, 1));
    assertThat(draft.revisionCount()).isEqualTo(1L);
  }

  @Test
  void cutBlockStatusOnlyWhenComplete() {
    service.save(42L, null, req("N"), USER);
    verify(milestones, never()).updateCutblockStatus(anyLong(), any());
    verify(cboa).reconcile(42L, null, USER);
  }

  @Test
  void editErrorsStopTheSave() {
    when(edit.validate(any(), any())).thenReturn(List.of(RuleViolation.error(Dist316EditDisturbance.DIST_CODE)));
    assertThatThrownBy(() -> service.save(42L, null, req("N"), USER)).isInstanceOf(BusinessRuleException.class);
    verify(store, never()).add(any(), any());
    verify(cboa, never()).reconcile(anyLong(), any(), any());
  }

  @Test
  void changeValidationErrorsCarryTheKeyedRecordModified() {
    when(reader.find(9L)).thenReturn(Optional.of(dn(9, 42, "DN")));
    when(validator.validate(any())).thenReturn(List.of(RuleViolation.error("results.web.usr.database.record.BaseTechMthd")));
    assertThatThrownBy(() -> service.save(42L, 9L, req("N"), USER))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> {
          List<RuleViolation> v = ((BusinessRuleException) e).getViolations();
          assertThat(v).hasSize(2);
          assertThat(v.get(1).key()).isEqualTo("results.web.usr.database.record.modified");
          assertThat(v.get(1).args()).containsExactly("results_316_disturb_rslts", "CHANGE", "ACTIVITY_TREATMENT_UNIT");
        });
    verify(store, never()).change(any(), any());
  }

  @Test
  void changeKeepsTheStoredResultsIndicatorAndUsesTheScreenRevision() {
    when(reader.find(9L)).thenReturn(Optional.of(dn(9, 42, "DN")));
    service.save(42L, 9L, req("N"), USER);
    ArgumentCaptor<AtuDraft> d = ArgumentCaptor.forClass(AtuDraft.class);
    verify(store).change(d.capture(), any());
    assertThat(d.getValue().revisionCount()).isEqualTo(4L);
    assertThat(d.getValue().isSet(AtuColumn.RESULTS_IND)).isTrue();
    assertThat(d.getValue().value(AtuColumn.RESULTS_IND)).isEqualTo("Y");
    verify(writes).touchOpening(42L, 3L, USER);
  }

  @Test
  void changeOfANonDisturbanceIsNotFound() {
    when(reader.find(9L)).thenReturn(Optional.of(dn(9, 42, "PL")));
    assertThatThrownBy(() -> service.save(42L, 9L, req("N"), USER)).isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  void removeRunsTheMilestonesAgainAndTouchesTheOpening() {
    when(reader.find(9L)).thenReturn(Optional.of(dn(9, 42, "DN")));
    when(store.remove(any(), any())).thenReturn(List.of("K1"));
    service.remove(42L, 9L, new Dist316DeleteRequest(null, 4L, 3L), USER);
    InOrder o = inOrder(writes, atuAudit, validator, store, milestones, objects);
    o.verify(writes).begin(42L, null, USER);
    o.verify(atuAudit).updateEventIfUpdatable(42L, "APP", "IDIR\\X");
    o.verify(validator).validateRemove(any());
    o.verify(store).remove(any(), any());
    o.verify(atuAudit).deleteEvent(42L, 9L, "DN", "IDIR\\X");
    o.verify(milestones).updateOpeningMilestones(42L, USER);
    o.verify(writes).touchOpening(42L, 3L, USER);
    o.verify(objects).deleteAfterCommit("K1");
  }

  @Test
  void removeWithoutOpeningRevisionIsRecordModified() {
    when(reader.find(9L)).thenReturn(Optional.of(dn(9, 42, "DN")));
    when(store.remove(any(), any())).thenReturn(List.of());
    assertThatThrownBy(() -> service.remove(42L, 9L, new Dist316DeleteRequest(null, 4L, null), USER))
        .isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void amountTheOracleConversionRefuses() {
    assertThat(Dist316Service.amount(" 12.5 ")).isEqualByComparingTo("12.5");
    assertThat(Dist316Service.amount("")).isNull();
    assertThatThrownBy(() -> Dist316Service.amount("1f")).isInstanceOf(BusinessRuleException.class);
  }
}
