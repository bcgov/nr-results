package ca.bc.gov.nrs.results.api.opening.activity.list;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuAudit;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** RESULTS315 GET / REMOVE (V9.00810; Results315ActivitiesAction / Form). */
class Act315ServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");

  private Act315Dao dao;
  private AtuReader reader;
  private AtuValidator validator;
  private AtuStore store;
  private AtuAudit atuAudit;
  private OpeningWriteSupport writes;
  private TombstoneService tombstones;
  private StoredObjects objects;
  private Act315Service service;

  static AtuRecord atu(long id, long opening, String base) {
    Map<String, Object> r = new HashMap<>();
    r.put("ACTIVITY_TREATMENT_UNIT_ID", id);
    r.put("OPENING_ID", opening);
    r.put("SILV_BASE_CODE", base);
    r.put("RESULTS_IND", "Y");
    r.put("REVISION_COUNT", 4L);
    return AtuRecord.fromRow(r);
  }

  @BeforeEach
  void setUp() {
    dao = mock(Act315Dao.class);
    reader = mock(AtuReader.class);
    validator = mock(AtuValidator.class);
    store = mock(AtuStore.class);
    atuAudit = mock(AtuAudit.class);
    writes = mock(OpeningWriteSupport.class);
    tombstones = mock(TombstoneService.class);
    objects = mock(StoredObjects.class);
    service = new Act315Service(dao, reader, validator, store, atuAudit, writes, tombstones, objects);
    when(dao.maxDisturbanceDates(anyLong())).thenReturn(new String[] {"2020-01-01", "2020-01-01"});
    when(dao.trialComment(anyLong())).thenReturn("No");
    when(dao.rows(anyLong())).thenReturn(List.of(
        Act315SortTest.row(1, "N", "", "2027-01-01", "2027-01-01"), Act315SortTest.row(2, "Y", "", "2020-01-01", "")));
    when(writes.begin(anyLong(), any(), any())).thenReturn(new OpeningWriteContext(42L, "APP", 3L, USER));
    when(validator.validateRemove(any())).thenReturn(List.of());
  }

  @Test
  void getRunsTheTombstoneViewCheckThenListsSorted() {
    Act315List l = service.list(42L, Act315Sort.COMPLETION_DATE, USER);
    verify(tombstones).requireViewable(42L, USER);
    assertThat(l.rows()).extracting(Act315Row::activityTreatmentUnitId).containsExactly(2L, 1L);
    assertThat(l.trialComment()).isEqualTo("No");
    assertThat(l.maxDisturbanceEndDate()).isEqualTo(l.maxDisturbanceStartDate());
  }

  @Test
  void summaryGivesBaseAndIndicatorOnlyForAnActivityOfTheOpening() {
    when(reader.find(9L)).thenReturn(Optional.of(atu(9, 42, "DN")));
    assertThat(service.summary(42L, 9L, USER).silvBaseCode()).isEqualTo("DN");
    assertThatThrownBy(() -> service.summary(43L, 9L, USER)).isInstanceOf(EntityNotFoundException.class);
    when(reader.find(10L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.summary(42L, 10L, USER)).isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  void deleteIsRefusedForRetiredAndAmalgamatedOpenings() {
    for (String status : List.of("RET", "AMG")) {
      when(writes.begin(anyLong(), any(), any())).thenReturn(new OpeningWriteContext(42L, status, 3L, USER));
      assertThatThrownBy(() -> service.remove(42L, 9L, new Act315DeleteRequest(null, 4L), USER))
          .isInstanceOf(BusinessRuleException.class)
          .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
              .isEqualTo("results.error.forbidden"));
    }
    verify(store, never()).remove(any(), any());
  }

  @Test
  void deleteOfARowDeletedMeanwhileIsRecordModified() {
    when(reader.find(9L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.remove(42L, 9L, new Act315DeleteRequest(null, 4L), USER))
        .isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void validateRemoveErrorsStopTheDelete() {
    when(reader.find(9L)).thenReturn(Optional.of(atu(9, 42, "PL")));
    when(validator.validateRemove(any())).thenReturn(
        List.of(RuleViolation.error("results.web.usr.database.record.childrenExist", "Activity", "Plant Stock")));
    assertThatThrownBy(() -> service.remove(42L, 9L, new Act315DeleteRequest(null, 4L), USER))
        .isInstanceOf(BusinessRuleException.class);
    verify(store, never()).remove(any(), any());
  }

  @Test
  void deleteRemovesWithTheListedRevisionThenAddsTheDelEventAndNoOpeningUpdate() {
    when(reader.find(9L)).thenReturn(Optional.of(atu(9, 42, "PL")));
    when(store.remove(any(), any())).thenReturn(List.of("ABC"));
    Act315List l = service.remove(42L, 9L, new Act315DeleteRequest(null, 3L), USER);

    ArgumentCaptor<AtuDraft> d = ArgumentCaptor.forClass(AtuDraft.class);
    InOrder o = inOrder(writes, validator, store, atuAudit, objects);
    o.verify(writes).begin(42L, null, USER);
    o.verify(validator).validateRemove(d.capture());
    o.verify(store).remove(any(), any());
    o.verify(atuAudit).deleteEvent(42L, 9L, "PL", "IDIR\\X");
    o.verify(objects).deleteAfterCommit("ABC");
    assertThat(d.getValue().revisionCount()).isEqualTo(3L);
    verify(atuAudit, never()).updateEventIfUpdatable(anyLong(), any(), any());
    verify(writes, never()).touchOpening(anyLong(), anyLong(), any());
    assertThat(l.sortOrder()).isEqualTo(Act315Sort.COMPLETION_DATE);
  }
}
