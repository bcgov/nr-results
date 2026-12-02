package ca.bc.gov.nrs.results.api.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

class S3ObjectStoreTest {

  @Test
  void unconfiguredStoreStartsButRefusesCalls() {
    S3ObjectStore store = new S3ObjectStore("", "", "", "", "ca-central-1", Duration.ofSeconds(1), Duration.ofSeconds(1));
    assertThat(store.isConfigured()).isFalse();
    assertThatThrownBy(() -> store.get("X")).isInstanceOf(StorageException.NotConfigured.class)
        .hasMessageContaining("S3_ENDPOINT");
  }

  @Test
  void putSetsContentTypeAndDownloadName() {
    S3Client s3 = mock(S3Client.class);
    new S3ObjectStore(s3, "bucket").put("ABC", new byte[] {1}, "application/pdf", "C:\\docs\\Site plan.pdf");
    ArgumentCaptor<PutObjectRequest> req = ArgumentCaptor.forClass(PutObjectRequest.class);
    verify(s3).putObject(req.capture(), any(RequestBody.class));
    assertThat(req.getValue().bucket()).isEqualTo("bucket");
    assertThat(req.getValue().key()).isEqualTo("ABC");
    assertThat(req.getValue().contentType()).isEqualTo("application/pdf");
    assertThat(req.getValue().contentDisposition()).isEqualTo("inline; filename=\"Site plan.pdf\"");
  }

  @Test
  void nonAsciiNamesAreEncoded() {
    assertThat(S3ObjectStore.contentDisposition("Relevé – 2024.pdf")).contains("filename*=UTF-8''");
  }

  @Test
  void missingObjectIsNotFoundAndOtherErrorsAreSafe() {
    S3Client s3 = mock(S3Client.class);
    when(s3.getObject(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().build());
    assertThatThrownBy(() -> new S3ObjectStore(s3, "b").get("X")).isInstanceOf(StorageException.NotFound.class);

    S3Client s3b = mock(S3Client.class);
    when(s3b.getObject(any(GetObjectRequest.class)))
        .thenThrow(S3Exception.builder().statusCode(403).message("AccessDenied secret detail").build());
    assertThatThrownBy(() -> new S3ObjectStore(s3b, "b").get("X"))
        .isInstanceOf(StorageException.class).hasMessage("File storage refused the download (HTTP 403).");
  }

  @Test
  void keysFollowLegacyAndSubmissionConventions() {
    String guid = ObjectKeys.newLegacyGuid();
    assertThat(ObjectKeys.isLegacyGuid(guid)).isTrue();
    assertThat(guid).hasSize(32).isUpperCase();
    assertThat(ObjectKeys.submission(42, "../../etc/passwd")).isEqualTo("submissions/42/passwd");
    assertThat(ObjectKeys.submission(42, "  ")).isEqualTo("submissions/42/file");
  }
}
