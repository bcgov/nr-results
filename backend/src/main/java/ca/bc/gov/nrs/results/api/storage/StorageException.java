package ca.bc.gov.nrs.results.api.storage;

/** Object storage failure. The message is safe to show; the cause is logged. */
public class StorageException extends RuntimeException {

  public StorageException(String message, Throwable cause) {
    super(message, cause);
  }

  public StorageException(String message) {
    super(message);
  }

  /** The object does not exist. */
  public static class NotFound extends StorageException {
    public NotFound(String key) {
      super("The stored file could not be found.");
    }
  }

  /** The S3 variables are not set for this environment. */
  public static class NotConfigured extends StorageException {
    public NotConfigured() {
      super("File storage is not configured for this environment (set S3_ENDPOINT, S3_BUCKET,"
          + " S3_ACCESS_KEY_ID and S3_SECRET_ACCESS_KEY).");
    }
  }
}
