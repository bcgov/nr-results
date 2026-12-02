package ca.bc.gov.nrs.results.api.opening.attachment;

import ca.bc.gov.nrs.results.api.upload.UploadGuard;
import java.nio.charset.StandardCharsets;

/**
 * The attachment name and MIME code RESULTS401 derived from the upload
 * ({@code Results401AttachmentsAction.handleSave}, :278-307).
 */
public final class AttachmentNames {

  /** OPENING_ATTACHMENT.ATTACHMENT_NAME is VARCHAR2(50 BYTE). */
  static final int MAX_BYTES = 50;

  private AttachmentNames() {}

  /**
   * Legacy :282-293: split at the last '.'; when base + extension is over 50,
   * the base is cut to {@code 50 - len(ext)} and the extension kept. A name
   * without a dot was never cut (and then overflowed the column, ORA-12899).
   *
   * <p>Register U2 (Fix): the limit is 50 UTF-8 bytes, not characters. Here a
   * name without a dot, or with an extension too long to keep, is cut with
   * {@link UploadGuard#legacyAttachmentName} instead of failing.
   */
  public static String legacy401Name(String fileName) {
    String file = fileName == null ? "" : fileName;
    if (bytes(file) <= MAX_BYTES) return file;
    int dot = file.lastIndexOf('.');
    if (dot == -1) return UploadGuard.legacyAttachmentName(file);
    String base = file.substring(0, dot);
    String ext = file.substring(dot);
    int room = MAX_BYTES - bytes(ext);
    if (room < 0) return UploadGuard.legacyAttachmentName(file);
    return cutToBytes(base, room) + ext;
  }

  /**
   * Legacy :296-307: the MIME code is the text after the last '.' of the
   * uploaded name ("" without a dot). The package then looked it up
   * case-insensitively in MIME_TYPE_CODE (no match: NULL).
   */
  public static String extension(String fileName) {
    if (fileName == null) return "";
    int dot = fileName.lastIndexOf('.');
    return dot == -1 ? "" : fileName.substring(dot + 1);
  }

  static String cutToBytes(String s, int maxBytes) {
    String n = s;
    while (bytes(n) > maxBytes) {
      n = n.substring(0, n.offsetByCodePoints(0, n.codePointCount(0, n.length()) - 1));
    }
    return n;
  }

  private static int bytes(String s) {
    return s.getBytes(StandardCharsets.UTF_8).length;
  }
}
