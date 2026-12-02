package ca.bc.gov.nrs.results.api.opening.attachment;

import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

/**
 * The "File Size (KB)" column: legacy {@code ObjectStorageHandler.getFileSizesMap}
 * (statObject per GUID; any failure counts as 0 bytes).
 *
 * <p>{@link ObjectStore} has no size call yet, so the size comes from the
 * GET response's Content-Length and the body is not read (aborted); another
 * store implementation is measured by reading the stream. Replace with an
 * {@code ObjectStore.size(key)} (HEAD) when the storage package offers one.
 */
@Component
public class AttachmentFileSizes {

  private static final Logger LOG = LoggerFactory.getLogger(AttachmentFileSizes.class);

  private final ObjectStore store;

  public AttachmentFileSizes(ObjectStore store) {
    this.store = store;
  }

  /** The object's size in bytes, or 0 when it is missing or storage fails (legacy getOrDefault 0). */
  public long bytes(String key) {
    if (key == null || key.isEmpty()) return 0;
    try (InputStream in = store.get(key)) {
      if (in instanceof ResponseInputStream<?> r && r.response() instanceof GetObjectResponse g
          && g.contentLength() != null) {
        r.abort();
        return g.contentLength();
      }
      return in.transferTo(java.io.OutputStream.nullOutputStream());
    } catch (IOException | RuntimeException e) {
      LOG.warn("Size of stored object {} unavailable: {}", key, e.getMessage());
      return 0;
    }
  }

  /**
   * The pre-S3 package's text: {@code TO_CHAR(bytes / 1024, '999,990.00')}
   * (half-up rounding), trimmed. The S3-era legacy screen printed the byte
   * count with a "KB" label; the KB value is restored here.
   */
  public static String kb(long bytes) {
    DecimalFormat f = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.CANADA));
    f.setRoundingMode(RoundingMode.HALF_UP);
    return f.format(BigDecimal.valueOf(bytes).divide(BigDecimal.valueOf(1024), 10, RoundingMode.HALF_UP));
  }
}
