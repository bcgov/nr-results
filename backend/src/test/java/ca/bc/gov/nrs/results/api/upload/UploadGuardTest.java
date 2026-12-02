package ca.bc.gov.nrs.results.api.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.service.v1.VirusScanner;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class UploadGuardTest {

  private final VirusScanner scanner = mock(VirusScanner.class);
  private final UploadGuard guard = new UploadGuard(scanner);

  private static String key(BusinessRuleException e) {
    return e.getViolations().get(0).key();
  }

  @Test
  void emptyFileUsesTheLegacyMessage() {
    var f = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[0]);
    assertThatThrownBy(() -> guard.check(f, UploadPolicy.OPENING_ATTACHMENT))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(key(e)).isEqualTo("results.web.error.emptyFile"));
  }

  @Test
  void openingAttachmentsAreLimitedTo4Mb() {
    var f = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[4 * 1024 * 1024 + 1]);
    assertThatThrownBy(() -> guard.check(f, UploadPolicy.OPENING_ATTACHMENT))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
          assertThat(key(e)).isEqualTo("results.web.error.fileSize");
          assertThat(e.getViolations().get(0).args()).containsExactly("4");
        });
    when(scanner.check(any(), anyString())).thenReturn(Optional.empty());
    assertThat(guard.check(f, UploadPolicy.FRPA_ATTACHMENT).size()).isEqualTo(4 * 1024 * 1024 + 1);
  }

  @Test
  void virusAndScannerOutageAreRejected() {
    var f = new MockMultipartFile("file", "x.doc", null, new byte[] {1});
    when(scanner.check(any(), anyString())).thenReturn(Optional.of(
        new VirusScanner.Rejection(VirusScanner.CODE_VIRUS_DETECTED, "virus")));
    assertThatThrownBy(() -> guard.check(f, UploadPolicy.FRPA_ATTACHMENT))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(key(e)).isEqualTo("results.error.badFile"));
    when(scanner.check(any(), anyString())).thenReturn(Optional.of(
        new VirusScanner.Rejection(VirusScanner.CODE_SCAN_UNAVAILABLE, "down")));
    assertThatThrownBy(() -> guard.check(f, UploadPolicy.FRPA_ATTACHMENT))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(key(e)).isEqualTo("results.error.scanUnavailable"));
  }

  @Test
  void cleanUploadKeepsNameAndGuessesType() {
    when(scanner.check(any(), anyString())).thenReturn(Optional.empty());
    var f = new MockMultipartFile("file", "C:\\Users\\me\\Site plan.pdf", null, "x".getBytes());
    ScannedUpload u = guard.check(f, UploadPolicy.OPENING_ATTACHMENT);
    assertThat(u.fileName()).isEqualTo("Site plan.pdf");
    assertThat(u.contentType()).isEqualTo("application/pdf");
  }

  @Test
  void attachmentNamesFitFiftyBytes() {
    String accented = "é".repeat(40);   // 40 chars, 80 bytes
    String cut = UploadGuard.legacyAttachmentName(accented);
    assertThat(cut.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(50);
    assertThat(UploadGuard.legacyAttachmentName("a".repeat(60))).hasSize(50);
  }
}
