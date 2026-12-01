package ca.bc.gov.nrs.results.api.storage;

import java.util.UUID;
import java.util.regex.Pattern;

/** Object key conventions (docs/reference/object-storage.md). */
public final class ObjectKeys {

  private static final Pattern LEGACY_GUID = Pattern.compile("[0-9A-F]{32}");

  private ObjectKeys() {}

  /**
   * A key in the legacy convention for attachments and map images: a flat,
   * upper-case, dash-less UUID at the bucket root
   * ({@code ObjectStorageHandler.generateGuid} in nr-results). The same value
   * is stored in the database row.
   */
  public static String newLegacyGuid() {
    return UUID.randomUUID().toString().replace("-", "").toUpperCase();
  }

  public static boolean isLegacyGuid(String key) {
    return key != null && LEGACY_GUID.matcher(key).matches();
  }

  /**
   * An uploaded submission file (new: legacy left files with ESF). A separate
   * prefix so it can never collide with the flat GUID keys.
   */
  public static String submission(long submissionId, String fileName) {
    return "submissions/" + submissionId + "/" + safeName(fileName);
  }

  /** The file name with path separators and control characters removed. */
  static String safeName(String fileName) {
    String n = fileName == null ? "" : fileName;
    int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
    n = n.substring(slash + 1).replaceAll("[\\p{Cntrl}]", "").trim();
    return n.isEmpty() ? "file" : n;
  }
}
