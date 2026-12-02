package ca.bc.gov.nrs.results.api.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import ca.bc.gov.nrs.results.api.storage.StorageException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Object-storage layout, the index and the submission id allocation (esf-submissions.md §4; register: no DDL). */
class XmlSubmissionStoreTest {

  /** In-memory {@link ObjectStore}. */
  static final class MemoryStore implements ObjectStore {
    final Map<String, byte[]> objects = new ConcurrentHashMap<>();

    @Override
    public void put(String key, byte[] content, String contentType, String fileName) {
      objects.put(key, content.clone());
    }

    @Override
    public InputStream get(String key) {
      byte[] b = objects.get(key);
      if (b == null) throw new StorageException.NotFound(key);
      return new ByteArrayInputStream(b);
    }

    @Override
    public boolean exists(String key) {
      return objects.containsKey(key);
    }

    @Override
    public void delete(String key) {
      objects.remove(key);
    }

    @Override
    public boolean isConfigured() {
      return true;
    }
  }

  /** A lock provider that grants unless {@link #busy}. */
  static final class FakeLocks implements LockProvider {
    final AtomicBoolean busy = new AtomicBoolean();

    @Override
    public Optional<SimpleLock> lock(net.javacrumbs.shedlock.core.LockConfiguration c) {
      return busy.get() ? Optional.empty() : Optional.of(() -> { });
    }
  }

  static XmlLocks locks(FakeLocks p) {
    return new XmlLocks(new DefaultLockingTaskExecutor(p));
  }

  static ObjectMapper mapper() {
    return new ObjectMapper().registerModule(new JavaTimeModule());
  }

  MemoryStore objects;
  FakeLocks lockProvider;
  XmlSubmissionStore store;

  @BeforeEach
  void setUp() {
    objects = new MemoryStore();
    lockProvider = new FakeLocks();
    store = new XmlSubmissionStore(objects, locks(lockProvider), mapper());
  }

  static XmlSubmissionRecord record(long id, XmlSubmissionStatus status, String user) {
    return new XmlSubmissionRecord(id, status, false, user, "Name", "a@b", "c@d", false,
        List.of(XmlGrant.of("RESULTS_UPDATE_FOREST_CLIENT-00012345")), "RESULTS_UPDATE", false, null, "",
        "00012345", "00", "DCK", "00012345", "f.xml", 10, 1, Instant.parse("2026-01-01T00:00:00Z"), null, null, 0,
        null, null);
  }

  @Test
  void recordsOutcomesAndOriginalsRoundTripUnderTheirKeys() {
    store.putOriginal(7, new byte[] {1, 2}, "f.xml");
    store.save(record(7, XmlSubmissionStatus.SUB, "BCEID\\A"));
    store.putOutcome(new XmlSubmissionOutcome(7, XmlSubmissionStatus.ACC, "t", "h", List.of(), List.of(
        new XmlSubmissionOutcome.Opening(1, 42L, "Opening ID: 42", "k", "text", true, List.of(), List.of(
            new XmlSubmissionOutcome.RenderTarget("OPENING", "OpeningDefinition", 0, "x", "I")))), false,
        Instant.EPOCH));
    assertThat(objects.objects.keySet()).contains("xml-submissions/7/original.xml",
        "xml-submissions/7/submission.json", "xml-submissions/7/outcome.json", "xml-submissions/index.json");
    assertThat(store.readOriginal(7)).containsExactly(1, 2);
    XmlSubmissionRecord r = store.record(7).orElseThrow();
    assertThat(r.grants()).singleElement().satisfies(g -> assertThat(g.client()).isEqualTo("00012345"));
    assertThat(store.outcome(7).orElseThrow().openings().get(0).wouldRender()).hasSize(1);
    assertThat(store.record(8)).isEmpty();
  }

  @Test
  void theIndexKeepsOneRowPerSubmissionNewestFirst() {
    store.save(record(1, XmlSubmissionStatus.SUB, "A"));
    store.save(record(2, XmlSubmissionStatus.SUB, "B"));
    store.save(record(1, XmlSubmissionStatus.SUB, "A").started(Instant.EPOCH).completed(XmlSubmissionStatus.ACC,
        Instant.EPOCH, null));
    assertThat(store.index()).extracting(XmlSubmissionSummary::submissionId).containsExactly(2L, 1L);
    assertThat(store.index().get(1).status()).isEqualTo(XmlSubmissionStatus.ACC);
  }

  @Test
  void aBusyIndexLockIsReported() {
    lockProvider.busy.set(true);
    XmlLocks fast = locks(lockProvider);
    assertThatThrownBy(() -> fast.await("x", Duration.ofSeconds(1), Duration.ofMillis(300), () -> 1))
        .isInstanceOf(XmlLocks.LockBusyException.class);
    assertThat(fast.tryRun("x", Duration.ofSeconds(1), () -> { })).isFalse();
  }

  NamedParameterJdbcTemplate jdbcWithMax(long max) {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class))).thenReturn(max);
    return jdbc;
  }

  @Test
  void idsStartAboveTheElectronicSubmissionMaximumAndNeverRepeat() {
    XmlSubmissionIdAllocator ids = new XmlSubmissionIdAllocator(jdbcWithMax(500), store, locks(lockProvider), 0);
    assertThat(ids.allocate()).isEqualTo(501);
    assertThat(ids.allocate()).isEqualTo(502);
  }

  @Test
  void anExistingRecordIsSkippedAndTheFloorApplies() {
    store.putRecord(record(1, XmlSubmissionStatus.REJ, "A"));
    store.putRecord(record(2, XmlSubmissionStatus.REJ, "A"));
    // Empty table, lost high-water mark: never 0, never an id already in storage.
    XmlSubmissionIdAllocator ids = new XmlSubmissionIdAllocator(jdbcWithMax(0), store, locks(lockProvider), 0);
    assertThat(ids.allocate()).isEqualTo(3);
    XmlSubmissionIdAllocator floored = new XmlSubmissionIdAllocator(jdbcWithMax(0), store, locks(lockProvider),
        900_000);
    assertThat(floored.allocate()).isEqualTo(900_001);
  }
}
