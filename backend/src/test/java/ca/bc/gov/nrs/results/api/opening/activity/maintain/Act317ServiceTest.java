package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import static ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Fixtures.planned;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuAudit;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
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
import org.springframework.context.support.StaticMessageSource;
import org.springframework.security.access.AccessDeniedException;

/** RESULTS_317_MNT_ACT_RSLTS SAVE / REMOVE / GET over the activities core (V9.00812; docs/activities.md §4). */
class Act317ServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final Act317Service.Caller CALLER = new Act317Service.Caller(USER, false, false);
  private static final TombstoneKeys KEYS = new TombstoneKeys("1817", "", "", "", "", "", "", "42", "", "", "", "",
      "");
  private static final Tombstone TOMB = new Tombstone(KEYS, "APP", "Approved", "", "", "", "10.0", "", "", "FTML", 5L,
      true, true);

  private AtuReader reader;
  private AtuValidator validator;
  private AtuStore store;
  private AtuAudit atuAudit;
  private Act317Dao dao;
  private Act317PlantStock plantStock;
  private OpeningWriteSupport writes;
  private TombstoneService tombstones;
  private StoredObjects objects;
  private Act317Service service;

  @BeforeEach
  void setUp() {
    reader = mock(AtuReader.class);
    validator = mock(AtuValidator.class);
    store = mock(AtuStore.class);
    atuAudit = mock(AtuAudit.class);
    dao = mock(Act317Dao.class);
    plantStock = mock(Act317PlantStock.class);
    writes = mock(OpeningWriteSupport.class);
    tombstones = mock(TombstoneService.class);
    objects = mock(StoredObjects.class);
    CodeListService codes = mock(CodeListService.class);
    when(codes.list(anyString())).thenReturn(List.of());
    StaticMessageSource messages = new StaticMessageSource();
    messages.addMessage(Act317Service.SAVE_SUCCESS, java.util.Locale.CANADA, "Save successful.");
    messages.addMessage(Act317Service.DELETE_SUCCESS, java.util.Locale.CANADA, "Delete successful.");
    messages.addMessage(Act317Service.PROJECT_STATUS_UPDATED, java.util.Locale.CANADA,
        "Modifying this entry has updated the Project Status.");
    service = new Act317Service(reader, validator, store, atuAudit, dao, plantStock, writes, tombstones, codes, objects,
        messages, Clock.fixed(LocalDate.of(2026, 11, 30).atStartOfDay(ZoneId.systemDefault()).toInstant(),
        ZoneId.systemDefault()));
    when(writes.begin(eq(42L), any(), any())).thenReturn(
        new OpeningWriteSupport.OpeningWriteContext(42L, "APP", 5L, USER));
    when(tombstones.requireViewable(eq(42L), any())).thenReturn(TOMB);
    when(validator.validate(any())).thenReturn(List.of());
    when(validator.validateRemove(any())).thenReturn(List.of());
    when(dao.touchOpening(42L, "IDIR\\JSMITH")).thenReturn(1);
    when(reader.mapRenderInd(anyLong())).thenReturn("N");
    doAnswer(inv -> {
      ((AtuDraft) inv.getArgument(0)).activityTreatmentUnitId(9L);
      return 9L;
    }).when(store).add(any(), any());
  }

  private void stored(String base, String resultsInd, Long project) {
    Map<String, Object> row = new HashMap<>();
    row.put("ACTIVITY_TREATMENT_UNIT_ID", 9L);
    row.put("OPENING_ID", 42L);
    row.put("SILV_BASE_CODE", base);
    row.put("RESULTS_IND", resultsInd);
    row.put("REVISION_COUNT", 3L);
    row.put("SILVICULTURE_PROJECT_ID", project);
    row.put("PROJECT_UNIT_ID", project == null ? null : 2L);
    row.put("SILV_TREE_SPECIES_CODE", "FDI");
    row.put("SILV_ACTIVITY_MEASUREMENT_CODE", "HA");
    row.put("UNIT_BID_PRICE", new BigDecimal("1.5"));
    row.put("PLANNED_DATE", java.sql.Date.valueOf("2026-05-01"));
    row.put("PLANNED_TREATMENT_AMOUNT", new BigDecimal("10.5"));
    row.put("ACTUAL_TREATMENT_COST", new BigDecimal("1234"));
    when(reader.find(9L)).thenReturn(Optional.of(AtuRecord.fromRow(row)));
  }

  private AtuDraft savedDraft(boolean add) {
    ArgumentCaptor<AtuDraft> c = ArgumentCaptor.forClass(AtuDraft.class);
    if (add) verify(store).add(c.capture(), eq(USER));
    else verify(store).change(c.capture(), eq(USER));
    return c.getValue();
  }

  @Test
  void addPlannedActivityRoutesToPlannedColumnsAuditsAndTouchesTheOpening() {
    stored("SU", "N", null); // the re-read after the add
    Act317Views.Screen s = service.save(42L, null, planned().build(), CALLER);
    InOrder o = inOrder(writes, atuAudit, validator, store, dao);
    o.verify(writes).begin(eq(42L), any(), eq(USER));
    o.verify(atuAudit).updateEventIfUpdatable(42L, "APP", "IDIR\\JSMITH");
    o.verify(validator).validate(any());
    o.verify(store).add(any(), eq(USER));
    o.verify(dao).touchOpening(42L, "IDIR\\JSMITH");
    AtuDraft d = savedDraft(true);
    assertThat(d.resultsInd()).isEqualTo("N");
    assertThat(d.value(AtuColumn.ORG_UNIT_NO)).isEqualTo(1817L);
    assertThat(d.pa(AtuPa.COMPLETION_DATE)).isEqualTo(LocalDate.of(2026, 5, 1));
    assertThat(d.pa(AtuPa.TREATMENT_AMOUNT)).isEqualTo(new BigDecimal("10.5"));
    assertThat(d.revisionCount()).isNull();
    assertThat(s.messages()).extracting(UiMessage::text).containsExactly("Save successful.");
    verify(plantStock, never()).deleteFor(anyLong(), any());
  }

  @Test
  void changeKeepsSessionOnlyValuesFromTheStoredRowAndRoutesActualValues() {
    stored("SU", "N", 77L);
    var b = new Act317Fixtures.SaveBuilder();
    b.revisionCount = 3L;
    b.completionDate = "2026-06-01";
    b.treatmentAmount = "9";
    b.fund = "FIL";
    b.plannedDate = "2026-05-01";
    b.plannedAmount = "10.5";
    service.save(42L, 9L, b.build(), CALLER);
    AtuDraft d = savedDraft(false);
    assertThat(d.revisionCount()).isEqualTo(3L);
    assertThat(d.resultsInd()).isEqualTo("Y");
    assertThat(d.silvBaseCode()).isEqualTo("SU");
    assertThat(d.value(AtuColumn.SILVICULTURE_PROJECT_ID)).isEqualTo(77L);
    assertThat(d.value(AtuColumn.PROJECT_UNIT_ID)).isEqualTo(2L);
    assertThat(d.value(AtuColumn.SILV_TREE_SPECIES_CODE)).isEqualTo("FDI");
    assertThat(d.value(AtuColumn.UNIT_BID_PRICE)).isEqualTo(new BigDecimal("1.5"));
    assertThat(d.pa(AtuPa.COMPLETION_DATE)).isEqualTo(LocalDate.of(2026, 6, 1));
    assertThat(d.pa(AtuPa.TREATMENT_AMOUNT)).isEqualTo(new BigDecimal("9"));
    assertThat(d.value(AtuColumn.ACT_PLANTED_NO)).isNull();
  }

  @Test
  void javaValidatorsStopBeforeAnyWrite() {
    var b = planned();
    b.plannedDate = "";
    assertThatThrownBy(() -> service.save(42L, null, b.build(), CALLER)).isInstanceOf(BusinessRuleException.class);
    verify(atuAudit, never()).updateEventIfUpdatable(anyLong(), any(), any());
    verify(store, never()).add(any(), any());
  }

  @Test
  void projectOrgUnitErrorStillRunsTheCoreThenRollsBackWithItsErrorsFirst() {
    var b = planned();
    b.projectId = "SU2006DKA0001";
    when(dao.orgUnitCode(1817L)).thenReturn("DCR");
    when(validator.validate(any())).thenReturn(List.of(RuleViolation.error("results.web.usr.database.record.BaseFund")));
    assertThatThrownBy(() -> service.save(42L, null, b.build(), CALLER_PROJECT))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations()).extracting(
            RuleViolation::key).containsExactly("results.web.usr.database.record.projectId",
            "results.web.usr.database.record.BaseFund"));
    when(validator.validate(any())).thenReturn(List.of());
    assertThatThrownBy(() -> service.save(42L, null, b.build(), CALLER_PROJECT))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations()).extracting(
            RuleViolation::key).containsExactly("results.web.usr.database.record.projectId"));
    verify(dao, never()).touchOpening(anyLong(), any());
  }

  private static final Act317Service.Caller CALLER_PROJECT = new Act317Service.Caller(USER, false, true);

  @Test
  void projectStatusWarningStillSavesPlantStockAndOpening() {
    stored("PL", "N", 77L);
    when(reader.projectStatusOf("PL2006DCR0001")).thenReturn("PLN", "ACT");
    var b = planned();
    b.base = "PL";
    b.revisionCount = 3L;
    b.projectId = "PL2006DCR0001";
    b.row("PLI", "10", "", "Y", "", "", "");
    Act317Views.Screen s = service.save(42L, 9L, b.build(), CALLER_PROJECT);
    InOrder o = inOrder(store, plantStock, dao);
    o.verify(store).change(any(), eq(USER));
    o.verify(plantStock).deleteFor(9L, "N");
    o.verify(plantStock).save(eq(9L), eq("N"), any(), eq(USER));
    o.verify(dao).touchOpening(42L, "IDIR\\JSMITH");
    assertThat(s.messages()).extracting(UiMessage::text).containsExactly(
        "Modifying this entry has updated the Project Status.", "Save successful.");
  }

  @Test
  void actualPlantingReadsActPlantedBeforeTheChange() {
    stored("PL", "N", null);
    when(dao.actualPlanted(9L)).thenReturn(new BigDecimal("400"));
    var b = new Act317Fixtures.SaveBuilder();
    b.revisionCount = 3L;
    b.completionDate = "2026-06-01";
    b.treatmentAmount = "9";
    b.technique = "CG";
    b.fund = "FIL";
    b.plannedDate = "2026-05-01";
    b.plannedAmount = "10.5";
    service.save(42L, 9L, b.build(), CALLER);
    assertThat(savedDraft(false).value(AtuColumn.ACT_PLANTED_NO)).isEqualTo(new BigDecimal("400"));
    verify(plantStock).deleteFor(9L, "Y");
  }

  @Test
  void openingTouchWithNoRowIsRecordModifiedWithoutArguments() {
    when(dao.touchOpening(42L, "IDIR\\JSMITH")).thenReturn(0);
    assertThatThrownBy(() -> service.save(42L, null, planned().build(), CALLER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations())
            .containsExactly(RuleViolation.error("results.web.usr.database.record.modified")));
  }

  @Test
  void userPermissionDistrictJurisdictionOrClientOrAdmin() {
    UserContext other = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 99L, "D", "", "");
    assertThat(Act317Service.userPermission(new Act317Service.Caller(other, false, false), TOMB)).isFalse();
    assertThat(Act317Service.userPermission(new Act317Service.Caller(other, true, false), TOMB)).isTrue();
    UserContext region = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 99L, "R", "", "");
    assertThat(Act317Service.userPermission(new Act317Service.Caller(region, false, false), TOMB)).isTrue();
    UserContext licensee = new UserContext("BCEID\\X", "RESULTS_UPDATE", false, null, "", "00001234", "00");
    assertThat(Act317Service.userPermission(new Act317Service.Caller(licensee, false, false), TOMB)).isTrue();
    assertThat(Act317Service.userPermission(CALLER, TOMB)).isTrue();
    assertThatThrownBy(() -> service.save(42L, null, planned().build(), new Act317Service.Caller(other, false, false)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void anActivityOfAnotherOpeningIsRecordModified() {
    Map<String, Object> row = new HashMap<>();
    row.put("ACTIVITY_TREATMENT_UNIT_ID", 9L);
    row.put("OPENING_ID", 43L);
    when(reader.find(9L)).thenReturn(Optional.of(AtuRecord.fromRow(row)));
    assertThatThrownBy(() -> service.screen(42L, 9L, CALLER)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(e.getViolations().get(0).key()).isEqualTo("results.web.usr.database.record.modified2"));
  }

  @Test
  void deletePlantingRemovesStockFirstThenCoreWithActingUserThenDelEventAndOpening() {
    stored("PL", "N", null);
    when(store.remove(any(), any())).thenReturn(List.of("ABC"));
    Act317Views.Deleted d = service.delete(42L, 9L, new Act317Requests.Delete(null, 3L), CALLER);
    InOrder o = inOrder(atuAudit, plantStock, validator, store, dao, objects);
    o.verify(atuAudit).updateEventIfUpdatable(42L, "APP", "IDIR\\JSMITH");
    o.verify(plantStock).deleteAll(9L);
    o.verify(validator).validateRemove(any());
    ArgumentCaptor<AtuDraft> c = ArgumentCaptor.forClass(AtuDraft.class);
    o.verify(store).remove(c.capture(), eq(USER));
    o.verify(atuAudit).deleteEvent(42L, 9L, "PL", "IDIR\\JSMITH");
    o.verify(dao).touchOpening(42L, "IDIR\\JSMITH");
    o.verify(objects).deleteAfterCommit("ABC");
    assertThat(c.getValue().revisionCount()).isEqualTo(3L);
    assertThat(d.messages()).extracting(UiMessage::text).containsExactly("Delete successful.");
  }

  @Test
  void deleteOtherBaseKeepsStockSoValidateRemoveRefuses() {
    stored("SU", "N", null);
    when(validator.validateRemove(any())).thenReturn(List.of(RuleViolation.error(
        "results.web.usr.database.record.childrenExist", "Activity", "Plant Stock")));
    assertThatThrownBy(() -> service.delete(42L, 9L, new Act317Requests.Delete(null, 3L), CALLER))
        .isInstanceOf(BusinessRuleException.class);
    verify(plantStock, never()).deleteAll(anyLong());
    verify(store, never()).remove(any(), any());
  }

  @Test
  void staleDeleteRollsBack() {
    stored("SU", "N", null);
    doThrow(new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.modified2")))
        .when(store).remove(any(), any());
    assertThatThrownBy(() -> service.delete(42L, 9L, new Act317Requests.Delete(null, 1L), CALLER))
        .isInstanceOf(BusinessRuleException.class);
    verify(atuAudit, never()).deleteEvent(anyLong(), anyLong(), any(), any());
  }

  @Test
  void getFormatsLikeTheLegacyBean() {
    stored("PL", "N", null);
    when(dao.stock(9L, "N")).thenReturn(List.of(Map.of("PLANT_RSLT_SEQ_NO", new BigDecimal("1"),
        "SILV_TREE_SPECIES_CODE", "PLI", "NUMBER_PLANTED", new BigDecimal("500"), "VEG_LOT_ID", "V1200")));
    Act317Views.Screen s = service.screen(42L, 9L, CALLER);
    Act317Views.Activity a = s.activity();
    assertThat(a.actualTreatmentCost()).isEqualTo("1,234");
    assertThat(a.plannedDate()).isEqualTo("2026-05-01");
    assertThat(a.plannedTreatmentAmount()).isEqualTo("10.5");
    assertThat(a.completionDate()).isEmpty();
    assertThat(a.plantingStock()).hasSize(1);
    assertThat(a.plantingStock().get(0).seedlotNumber()).isEqualTo("V1200");
    assertThat(s.stockBlocksDelete()).isTrue();
    assertThat(s.userPermission()).isTrue();
    verify(reader).projectIdOf(isNull());
  }
}
