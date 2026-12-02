package ca.bc.gov.nrs.results.api.storage;

import jakarta.annotation.PreDestroy;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ContentDisposition;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * {@link ObjectStore} over BC Gov object storage through the AWS SDK v2, as
 * nr-fta's {@code S3DocumentStore}: endpoint override, path-style addressing,
 * checksums only when required (S3-compatible stores reject the SDK's default
 * flexible checksums), explicit timeouts, static credentials from env.
 *
 * <p>Optional: with any of the four variables unset the app starts and every
 * call throws {@link StorageException.NotConfigured}.
 */
@Component
public class S3ObjectStore implements ObjectStore {

  private static final Logger LOG = LoggerFactory.getLogger(S3ObjectStore.class);

  private final S3Client s3;
  private final String bucket;

  @Autowired
  public S3ObjectStore(
      @Value("${results.storage.s3.endpoint:}") String endpoint,
      @Value("${results.storage.s3.bucket:}") String bucket,
      @Value("${results.storage.s3.access-key-id:}") String accessKeyId,
      @Value("${results.storage.s3.secret-access-key:}") String secretAccessKey,
      @Value("${results.storage.s3.region:ca-central-1}") String region,
      @Value("${results.storage.s3.connect-timeout:5s}") Duration connectTimeout,
      @Value("${results.storage.s3.read-timeout:60s}") Duration readTimeout) {
    this.bucket = trim(bucket);
    List<String> missing = new ArrayList<>();
    if (trim(endpoint).isEmpty()) missing.add("S3_ENDPOINT");
    if (this.bucket.isEmpty()) missing.add("S3_BUCKET");
    if (trim(accessKeyId).isEmpty()) missing.add("S3_ACCESS_KEY_ID");
    if (trim(secretAccessKey).isEmpty()) missing.add("S3_SECRET_ACCESS_KEY");
    if (!missing.isEmpty()) {
      this.s3 = null;
      if (missing.size() < 4) LOG.warn("Object storage partly configured; missing {}", missing);
      LOG.info("Object storage inactive: uploads and downloads will fail until S3_* is set");
      return;
    }
    this.s3 = S3Client.builder()
        .endpointOverride(URI.create(trim(endpoint)))
        .region(Region.of(trim(region).isEmpty() ? "ca-central-1" : trim(region)))
        .credentialsProvider(StaticCredentialsProvider.create(
            AwsBasicCredentials.create(trim(accessKeyId), trim(secretAccessKey))))
        .forcePathStyle(true)
        .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
        .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
        .httpClientBuilder(ApacheHttpClient.builder()
            .connectionTimeout(connectTimeout)
            .socketTimeout(readTimeout))
        .build();
    LOG.info("Object storage active (endpoint={}, bucket={})", trim(endpoint), this.bucket);
  }

  /** Test hook. */
  S3ObjectStore(S3Client s3, String bucket) {
    this.s3 = s3;
    this.bucket = bucket;
  }

  @Override
  public boolean isConfigured() {
    return s3 != null;
  }

  @Override
  public void put(String key, byte[] content, String contentType, String fileName) {
    client();
    try {
      s3.putObject(PutObjectRequest.builder()
              .bucket(bucket)
              .key(key)
              .contentType(contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType)
              .contentDisposition(contentDisposition(fileName))
              .build(),
          RequestBody.fromBytes(content));
    } catch (S3Exception e) {
      throw new StorageException("File storage refused the upload (HTTP " + e.statusCode() + ").", e);
    } catch (SdkException e) {
      throw new StorageException("File storage could not be reached.", e);
    }
  }

  @Override
  public InputStream get(String key) {
    client();
    try {
      return s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build());
    } catch (NoSuchKeyException e) {
      throw new StorageException.NotFound(key);
    } catch (S3Exception e) {
      if (e.statusCode() == 404) throw new StorageException.NotFound(key);
      throw new StorageException("File storage refused the download (HTTP " + e.statusCode() + ").", e);
    } catch (SdkException e) {
      throw new StorageException("File storage could not be reached.", e);
    }
  }

  @Override
  public boolean exists(String key) {
    client();
    try {
      s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
      return true;
    } catch (NoSuchKeyException e) {
      return false;
    } catch (S3Exception e) {
      if (e.statusCode() == 404) return false;
      throw new StorageException("File storage refused the request (HTTP " + e.statusCode() + ").", e);
    } catch (SdkException e) {
      throw new StorageException("File storage could not be reached.", e);
    }
  }

  @Override
  public void delete(String key) {
    client();
    try {
      s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
    } catch (S3Exception e) {
      throw new StorageException("File storage refused the delete (HTTP " + e.statusCode() + ").", e);
    } catch (SdkException e) {
      throw new StorageException("File storage could not be reached.", e);
    }
  }

  @PreDestroy
  void close() {
    if (s3 != null) s3.close();
  }

  /** Inline, under the original name; RFC 5987 encoding when it isn't plain ASCII. */
  static String contentDisposition(String fileName) {
    String name = ObjectKeys.safeName(fileName);
    return (StandardCharsets.US_ASCII.newEncoder().canEncode(name)
        ? ContentDisposition.inline().filename(name)
        : ContentDisposition.inline().filename(name, StandardCharsets.UTF_8)).build().toString();
  }

  private void client() {
    if (s3 == null) throw new StorageException.NotConfigured();
  }

  private static String trim(String s) {
    return s == null ? "" : s.trim();
  }
}
