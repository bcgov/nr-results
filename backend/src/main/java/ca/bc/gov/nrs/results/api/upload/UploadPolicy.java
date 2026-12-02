package ca.bc.gov.nrs.results.api.upload;

/**
 * Per-screen upload limits, from legacy.
 *
 * @param name     for logs
 * @param maxBytes legacy application limit, or 0 for none (the container cap
 *                 spring.servlet.multipart.max-file-size still applies)
 */
public record UploadPolicy(String name, long maxBytes) {

  /**
   * RESULTS401 opening attachments: {@code ResultsConstants.MAX_FILE_UPLOAD_SIZE}
   * = 4 MB, message results.web.error.fileSize (Results401AttachmentsForm.java:76).
   */
  public static final UploadPolicy OPENING_ATTACHMENT = new UploadPolicy("opening-attachment", 4L * 1024 * 1024);

  /** RESULTS108 FRPA s.108 and RESULTS505 standards attachments: no application size limit in legacy. */
  public static final UploadPolicy FRPA_ATTACHMENT = new UploadPolicy("frpa-attachment", 0);

  public static final UploadPolicy STANDARDS_ATTACHMENT = new UploadPolicy("standards-attachment", 0);

  /** RESULTS data submissions (ex-ESF XML). Limited by the multipart cap. */
  public static final UploadPolicy SUBMISSION = new UploadPolicy("submission", 0);
}
