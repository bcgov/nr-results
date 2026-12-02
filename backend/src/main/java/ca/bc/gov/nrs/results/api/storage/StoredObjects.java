package ca.bc.gov.nrs.results.api.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Keeps objects and database rows consistent (fixes legacy register item T5,
 * where a failed upload was ignored while the row committed, and images were
 * deleted before the row).
 *
 * <ul>
 *   <li>{@link #putForNewRow}: stores the object now (so the row never points
 *       at nothing) and deletes it again if the transaction rolls back.</li>
 *   <li>{@link #deleteAfterCommit}: deletes the object only once the row
 *       change has committed. A failed delete leaves an orphan object, which
 *       is logged; it never leaves a row pointing at a missing object.</li>
 * </ul>
 */
@Component
public class StoredObjects {

  private static final Logger LOG = LoggerFactory.getLogger(StoredObjects.class);

  private final ObjectStore store;

  public StoredObjects(ObjectStore store) {
    this.store = store;
  }

  public void putForNewRow(String key, byte[] content, String contentType, String fileName) {
    requireTransaction();
    store.put(key, content, contentType, fileName);
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCompletion(int status) {
        if (status != STATUS_COMMITTED) {
          try {
            store.delete(key);
          } catch (RuntimeException e) {
            LOG.warn("Rolled-back upload left orphan object {}", key, e);
          }
        }
      }
    });
  }

  public void deleteAfterCommit(String key) {
    requireTransaction();
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCommit() {
        try {
          store.delete(key);
        } catch (RuntimeException e) {
          LOG.warn("Row deleted but object {} could not be removed (orphan)", key, e);
        }
      }
    });
  }

  private static void requireTransaction() {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      throw new IllegalStateException("Object writes that pair with a row must run in a transaction.");
    }
  }
}
