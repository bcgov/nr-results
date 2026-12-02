package ca.bc.gov.nrs.results.api.opening.attachment;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import java.io.InputStream;
import java.util.List;

/** Request and response shapes of RESULTS401 Attachments. */
public final class AttachmentViews {

  private AttachmentViews() {}

  /**
   * One attachment of the list ({@code RESULTS_401_ATTACHMENTS.GET} plus the
   * object's size). The object key (GUID) is not exposed; View goes by id.
   *
   * @param fileId        OPENING_ATTACHMENT_FILE_ID
   * @param description   ATTACHMENT_DESCRIPTION
   * @param fileName      ATTACHMENT_NAME
   * @param fileSizeKb    the stored object's size in KB as {@code TO_CHAR(bytes/1024,'999,990.00')}
   *                      (trimmed); "0.00" when the object is missing
   * @param mimeTypeCode  MIME_TYPE_CODE
   * @param updateUserid  UPDATE_USERID
   * @param revisionCount REVISION_COUNT (send back on Save / Delete)
   */
  public record Row(
      long fileId,
      String description,
      String fileName,
      String fileSizeKb,
      String mimeTypeCode,
      String updateUserid,
      long revisionCount) {}

  /** The attachment list of an opening, in OPENING_ATTACHMENT_FILE_ID order. */
  public record ListView(long openingId, List<Row> rows) {}

  /**
   * Save (the multipart part {@code request}). New attachment: no file id in
   * the URL and no revision count; Update: the row's revision count.
   *
   * @param description   ATTACHMENT_DESCRIPTION (required)
   * @param revisionCount the row's REVISION_COUNT when updating
   * @param keyCheck      legacy performKeyChangedTest
   */
  public record SaveRequest(String description, Long revisionCount, TombstoneKeyCheck keyCheck) {}

  /** Delete: the row's revision count and the key-changed check. */
  public record DeleteRequest(Long revisionCount, TombstoneKeyCheck keyCheck) {}

  /** View: the object to stream with its download name and type. Caller closes the stream. */
  public record Content(String fileName, String contentType, InputStream stream) {}
}
