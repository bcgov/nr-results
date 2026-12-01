package ca.bc.gov.nrs.results.api.storage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Object/row ordering (register T5). */
class StoredObjectsTest {

  private ObjectStore store;
  private StoredObjects objects;

  @BeforeEach
  void setUp() {
    store = mock(ObjectStore.class);
    objects = new StoredObjects(store);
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

  @Test
  void uploadIsRemovedWhenTheRowRollsBack() {
    objects.putForNewRow("K", new byte[] {1}, "text/plain", "a.txt");
    verify(store).put("K", new byte[] {1}, "text/plain", "a.txt");
    complete(TransactionSynchronization.STATUS_ROLLED_BACK);
    verify(store).delete("K");
  }

  @Test
  void uploadIsKeptWhenTheRowCommits() {
    objects.putForNewRow("K", new byte[] {1}, "text/plain", "a.txt");
    complete(TransactionSynchronization.STATUS_COMMITTED);
    verify(store, never()).delete(anyString());
  }

  @Test
  void deleteHappensOnlyAfterCommit() {
    objects.deleteAfterCommit("K");
    verify(store, never()).delete(any());
    complete(TransactionSynchronization.STATUS_ROLLED_BACK);
    verify(store, never()).delete(any());
  }

  @Test
  void deleteRunsOnCommit() {
    objects.deleteAfterCommit("K");
    complete(TransactionSynchronization.STATUS_COMMITTED);
    verify(store).delete("K");
  }
}
