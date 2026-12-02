package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import ca.bc.gov.nrs.results.api.storage.StorageException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * XML submissions in object storage only (binding decision: no new tables). Layout (docs/xml-submission.md):
 * <pre>
 * xml-submissions/index.json            every submission's summary (list screen, retry sweep)
 * xml-submissions/next-id.json          id high-water mark ({@link XmlSubmissionIdAllocator})
 * xml-submissions/&lt;id&gt;/original.xml     the uploaded file, byte for byte
 * xml-submissions/&lt;id&gt;/submission.json  {@link XmlSubmissionRecord}
 * xml-submissions/&lt;id&gt;/outcome.json     {@link XmlSubmissionOutcome}
 * </pre>
 * The index is rewritten under the cluster lock {@code results-xml-index}. The {@link ObjectStore} has no listing, so
 * the index is the only enumeration.
 */
@Component
public class XmlSubmissionStore {

  static final String PREFIX = "xml-submissions/";
  static final String INDEX = PREFIX + "index.json";
  static final String COUNTER = PREFIX + "next-id.json";
  static final String INDEX_LOCK = "results-xml-index";

  private final ObjectStore store;
  private final XmlLocks locks;
  private final ObjectMapper json;

  public XmlSubmissionStore(ObjectStore store, XmlLocks locks, ObjectMapper mapper) {
    this.store = store;
    this.locks = locks;
    this.json = mapper.copy()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  public boolean isConfigured() {
    return store.isConfigured();
  }

  static String dir(long id) {
    return PREFIX + id + "/";
  }

  static String originalKey(long id) {
    return dir(id) + "original.xml";
  }

  static String recordKey(long id) {
    return dir(id) + "submission.json";
  }

  static String outcomeKey(long id) {
    return dir(id) + "outcome.json";
  }

  // ------------------------------------------------------------------ files

  public void putOriginal(long id, byte[] content, String fileName) {
    store.put(originalKey(id), content, "application/xml", fileName);
  }

  public byte[] readOriginal(long id) {
    try (InputStream in = store.get(originalKey(id))) {
      return in.readAllBytes();
    } catch (IOException e) {
      throw new StorageException("The submission file could not be read.", e);
    }
  }

  public InputStream openOriginal(long id) {
    return store.get(originalKey(id));
  }

  public boolean recordExists(long id) {
    return store.exists(recordKey(id));
  }

  public void putRecord(XmlSubmissionRecord r) {
    write(recordKey(r.submissionId()), r, "submission.json");
  }

  public Optional<XmlSubmissionRecord> record(long id) {
    return read(recordKey(id), XmlSubmissionRecord.class);
  }

  public void putOutcome(XmlSubmissionOutcome o) {
    write(outcomeKey(o.submissionId()), o, "outcome.json");
  }

  public Optional<XmlSubmissionOutcome> outcome(long id) {
    return read(outcomeKey(id), XmlSubmissionOutcome.class);
  }

  // ------------------------------------------------------------------ counter

  record Counter(long lastId) {}

  /** The id high-water mark (0 when none). Call under the allocation lock. */
  long readCounter() {
    return read(COUNTER, Counter.class).map(Counter::lastId).orElse(0L);
  }

  void writeCounter(long lastId) {
    write(COUNTER, new Counter(lastId), "next-id.json");
  }

  // ------------------------------------------------------------------ index

  /** All summaries, newest first. */
  public List<XmlSubmissionSummary> index() {
    List<XmlSubmissionSummary> rows = new ArrayList<>(readIndex());
    rows.sort(Comparator.comparingLong(XmlSubmissionSummary::submissionId).reversed());
    return rows;
  }

  /** Writes the record, then replaces its row in the index (under the index lock). */
  public void save(XmlSubmissionRecord r) {
    putRecord(r);
    XmlSubmissionSummary row = r.summary();
    locks.await(INDEX_LOCK, Duration.ofSeconds(60), Duration.ofSeconds(30), () -> {
      List<XmlSubmissionSummary> rows = new ArrayList<>(readIndex());
      rows.removeIf(s -> s.submissionId() == row.submissionId());
      rows.add(row);
      write(INDEX, rows, "index.json");
      return null;
    });
  }

  private List<XmlSubmissionSummary> readIndex() {
    try (InputStream in = store.get(INDEX)) {
      return json.readValue(in, new TypeReference<List<XmlSubmissionSummary>>() {});
    } catch (StorageException.NotFound e) {
      return List.of();
    } catch (IOException e) {
      throw new StorageException("The submission index could not be read.", e);
    }
  }

  private void write(String key, Object value, String name) {
    try {
      store.put(key, json.writeValueAsBytes(value), "application/json", name);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private <T> Optional<T> read(String key, Class<T> type) {
    try (InputStream in = store.get(key)) {
      return Optional.of(json.readValue(in, type));
    } catch (StorageException.NotFound e) {
      return Optional.empty();
    } catch (IOException e) {
      throw new StorageException("A stored submission document could not be read.", e);
    }
  }
}
