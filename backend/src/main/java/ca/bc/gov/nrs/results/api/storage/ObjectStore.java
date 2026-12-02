package ca.bc.gov.nrs.results.api.storage;

import java.io.InputStream;

/**
 * BC Gov object storage (S3-compatible). See docs/reference/object-storage.md.
 *
 * <p>Write order with the database (legacy got this wrong, register T5): put
 * the object, then insert the row, deleting the object if the transaction
 * rolls back; on delete, commit the row change first, then delete the object.
 * {@link StoredObjects} wires both orders to the transaction.
 */
public interface ObjectStore {

  /** Stores {@code content} under {@code key}; {@code fileName} becomes the download name. */
  void put(String key, byte[] content, String contentType, String fileName);

  /** Opens the object, or throws {@link StorageException.NotFound}. Caller closes the stream. */
  InputStream get(String key);

  boolean exists(String key);

  /** Deletes the object; deleting a missing key is not an error. */
  void delete(String key);

  /** True when the four S3 variables are set. */
  boolean isConfigured();
}
