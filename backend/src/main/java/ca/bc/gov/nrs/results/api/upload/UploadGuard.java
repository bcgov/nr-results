package ca.bc.gov.nrs.results.api.upload;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.service.v1.VirusScanner;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * The checks every upload goes through, in legacy order, with legacy messages:
 * <ol>
 *   <li>empty file: results.web.error.emptyFile "The uploaded file was empty."</li>
 *   <li>over the screen's limit: results.web.error.fileSize "Uploaded attachments
 *       cannot be larger than {0} MB."</li>
 *   <li>virus: results.error.badFile. Legacy relied on the server antivirus
 *       quarantining the copy it wrote to disk; ClamAV replaces that (as in
 *       nr-fsp-new). Scanner unavailable: results.error.scanUnavailable, unless
 *       results.clamav.fail-open is set.</li>
 * </ol>
 * Legacy accepted any file type for attachments, so no type is refused here;
 * submission parsing validates its own format.
 */
@Component
public class UploadGuard {

  private final VirusScanner scanner;

  public UploadGuard(VirusScanner scanner) {
    this.scanner = scanner;
  }

  public ScannedUpload check(MultipartFile file, UploadPolicy policy) {
    if (file == null || file.isEmpty()) {
      throw new BusinessRuleException(RuleViolation.fieldError("file", "results.web.error.emptyFile"));
    }
    if (policy.maxBytes() > 0 && file.getSize() > policy.maxBytes()) {
      throw new BusinessRuleException(RuleViolation.fieldError("file", "results.web.error.fileSize",
          String.valueOf(policy.maxBytes() / 1024 / 1024)));
    }
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read the upload", e);
    }
    String name = cleanName(file.getOriginalFilename());
    scanner.check(bytes, name).ifPresent(rejection -> {
      String key = VirusScanner.CODE_VIRUS_DETECTED.equals(rejection.code())
          ? "results.error.badFile" : "results.error.scanUnavailable";
      throw new BusinessRuleException(RuleViolation.fieldError("file", key));
    });
    String type = MediaTypeFactory.getMediaType(name).map(MediaType::toString).orElse("application/octet-stream");
    return new ScannedUpload(name, type, bytes);
  }

  /** The client's file name without path parts or control characters. */
  static String cleanName(String original) {
    String n = original == null ? "" : original;
    int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
    n = n.substring(slash + 1).replaceAll("\\p{Cntrl}", "").trim();
    return n.isEmpty() ? "file" : n;
  }

  /**
   * The name as legacy stored it in ATTACHMENT_NAME columns: truncated to 50.
   * Legacy cut at 50 characters, which overflowed VARCHAR2(50) (byte
   * semantics) for accented names; this cuts at 50 UTF-8 bytes instead.
   */
  public static String legacyAttachmentName(String fileName) {
    String n = fileName == null ? "" : fileName;
    if (n.length() > 50) n = n.substring(0, 50);
    while (n.getBytes(StandardCharsets.UTF_8).length > 50) {
      n = n.substring(0, n.offsetByCodePoints(0, n.codePointCount(0, n.length()) - 1));
    }
    return n;
  }
}
