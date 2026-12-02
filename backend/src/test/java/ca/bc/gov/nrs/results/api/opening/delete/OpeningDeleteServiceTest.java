package ca.bc.gov.nrs.results.api.opening.delete;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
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
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** RESULTS301 Delete: Results301OpeningInquiryAction.handleDelete + MAINLINE('REMOVE'). */
class OpeningDeleteServiceTest {

  private static final long ID = 42L;
  private static final UserContext USER = new UserContext("IDIR\\APPR", "RESULTS_APPROVAL", true, 1817L, "D", "", "");
  private static final TombstoneKeys LOADED = new TombstoneKeys("1817", "00012345", "00", " 82A", "007", "1.2",
      "  12", "42", "", "A12345", "1", "TM1", "B1");
  private static final TombstoneKeyCheck CHECK = new TombstoneKeyCheck(ID, LOADED, LOADED);
  private static final OpeningDeleteRequest REQ = new OpeningDeleteRequest(CHECK, 9L);
  private static final String KEY_A = "0123456789ABCDEF0123456789ABCDEF";
  private static final String KEY_B = "FEDCBA9876543210FEDCBA9876543210";

  private OpeningWriteSupport writes;
  private OpeningDeleteRules rules;
  private OpeningDeleteCascade cascade;
  private AuditService audit;
  private ObjectStore store;
  private OpeningDeleteService service;

  @BeforeEach
  void setUp() {
    writes = mock(OpeningWriteSupport.class);
    rules = mock(OpeningDeleteRules.class);
    cascade = mock(OpeningDeleteCascade.class);
    audit = mock(AuditService.class);
    store = mock(ObjectStore.class);
    service = new OpeningDeleteService(writes, rules, cascade, audit, new StoredObjects(store));
    when(writes.begin(eq(ID), any(), any())).thenReturn(new OpeningWriteContext(ID, "APP", 9L, USER));
    when(cascade.delete(anyLong(), any(), any())).thenReturn(List.of(KEY_A, KEY_B, KEY_A, "not-a-guid"));
    TransactionSynchronizationManager.initSynchronization();
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  private void complete(int status) {
    for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
      if (status == TransactionSynchronization.STATUS_COMMITTED) s.afterCommit();
      s.afterCompletion(status);
    }
  }

  private static OpeningDeleteRules.Caller approver() {
    return new OpeningDeleteRules.Caller(USER, false, true);
  }

  @Test
  void runsTheLegacyStepsInOrder() {
    service.delete(ID, REQ, approver());
    InOrder o = inOrder(writes, rules, audit, cascade);
    o.verify(writes).begin(ID, CHECK, USER);
    o.verify(rules).assertDeleteEnabled(ID, "APP", approver());
    o.verify(rules).verifyDelete(ID);
    o.verify(audit).startEvent(any());
    o.verify(cascade).delete(ID, 9L, USER);
  }

  @Test
  void delEventCarriesTheLegacyDescriptionAndTheOpeningStatus() {
    service.delete(ID, REQ, approver());
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("DEL");
    assertThat(ev.getValue().openingId()).isEqualTo(ID);
    assertThat(ev.getValue().openingStatus()).isEqualTo("APP");
    assertThat(ev.getValue().updateUserId()).isEqualTo("IDIR\\APPR");
    assertThat(ev.getValue().description()).isEqualTo("Opening is deleted : Opening # =  82A 007 1.2   12"
        + " ,Admin District # = 1817 ,  Licensee = 00012345 00Licence # = A12345,  Cutting permit = 1,"
        + " Timber Mark = TM1 , Cut Block = B1");
  }

  @Test
  void descriptionWithEmptyKeysKeepsLegacySpacing() {
    assertThat(OpeningDeleteService.deletedDescription(TombstoneKeys.ofOpeningId(7L))).isEqualTo(
        "Opening is deleted : Opening # =     ,Admin District # =  ,  Licensee =  Licence # = ,  Cutting permit = ,"
            + " Timber Mark =  , Cut Block = ");
  }

  @Test
  void systemAdminSkipsVerifyDelete() {
    service.delete(ID, REQ, new OpeningDeleteRules.Caller(USER, true, false));
    verify(rules, never()).verifyDelete(anyLong());
    verify(cascade).delete(ID, 9L, USER);
  }

  @Test
  void verifyDeleteFailureStopsBeforeTheAuditEventAndTheCascade() {
    doThrow(new BusinessRuleException(RuleViolation.error(OpeningDeleteRules.ACTIVE, "Forest Covers")))
        .when(rules).verifyDelete(ID);
    assertThatThrownBy(() -> service.delete(ID, REQ, approver())).isInstanceOf(BusinessRuleException.class);
    verify(audit, never()).startEvent(any());
    verifyNoInteractions(cascade);
  }

  @Test
  void keyChangedStopsEverything() {
    when(writes.begin(eq(ID), any(), any())).thenThrow(
        new BusinessRuleException(RuleViolation.error("results.web.error.user.keychanged")));
    assertThatThrownBy(() -> service.delete(ID, REQ, approver())).isInstanceOf(BusinessRuleException.class);
    verifyNoInteractions(rules, cascade, audit);
  }

  @Test
  void objectsAreDeletedOnlyAfterCommitOncePerValidKey() {
    service.delete(ID, REQ, approver());
    verify(store, never()).delete(any());
    complete(TransactionSynchronization.STATUS_COMMITTED);
    verify(store).delete(KEY_A);
    verify(store).delete(KEY_B);
    verify(store, never()).delete("not-a-guid");
    assertThat(org.mockito.Mockito.mockingDetails(store).getInvocations()).hasSize(2);
  }

  @Test
  void objectsAreKeptWhenTheDeleteRollsBack() {
    service.delete(ID, REQ, approver());
    complete(TransactionSynchronization.STATUS_ROLLED_BACK);
    verify(store, never()).delete(any());
  }

  @Test
  void aRevisionConflictPropagatesSoNoObjectIsScheduled() {
    when(cascade.delete(anyLong(), any(), any())).thenThrow(
        new BusinessRuleException(RevisionCheck.modified("RESULTS_201_INBOX_SRCH", "REMOVE", "OPENING")));
    assertThatThrownBy(() -> service.delete(ID, REQ, approver())).isInstanceOf(BusinessRuleException.class);
    assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
  }
}
