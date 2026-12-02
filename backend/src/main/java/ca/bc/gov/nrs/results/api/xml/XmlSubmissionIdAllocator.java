package ca.bc.gov.nrs.results.api.xml;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The submission id, which ESF used to allocate (docs/legacy/esf-submissions.md §1.1, §4: "must not collide with
 * existing ESF ids in RESULTS_ELECTRONIC_SUBMISSION, and 0 is reserved for ROSC"). No sequence may be added (binding
 * decision), so under the cluster lock {@code results-xml-submission-id}:
 * <ol>
 *   <li>{@code candidate = max(MAX(RESULTS_ELECTRONIC_SUBMISSION.RESULTS_SUBMISSION_ID), stored high-water mark,
 *       results.xml.submission-id.floor) + 1}, never below 1;</li>
 *   <li>skip upward while {@code xml-submissions/<id>/submission.json} exists (a lost high-water mark, or rejected /
 *       validation-only submissions that never reached the table);</li>
 *   <li>store the new high-water mark before releasing the lock.</li>
 * </ol>
 * Residual risks (docs/xml-submission.md): the lock lease ({@value #LEASE_SECONDS} s) expiring while an allocation
 * still runs; ESF still allocating ids during the cut-over (set {@code results.xml.submission-id.floor} above ESF's
 * range or stop ESF first); someone inserting RESULTS_ELECTRONIC_SUBMISSION rows with higher ids outside this app
 * after we allocated (the C.3 insert would then hit the primary key: a recoverable error, retried with a new attempt
 * but the same id).
 */
@Component
public class XmlSubmissionIdAllocator {

  static final String LOCK = "results-xml-submission-id";
  static final long LEASE_SECONDS = 60;

  private final NamedParameterJdbcTemplate jdbc;
  private final XmlSubmissionStore store;
  private final XmlLocks locks;
  private final long floor;

  public XmlSubmissionIdAllocator(NamedParameterJdbcTemplate jdbc, XmlSubmissionStore store, XmlLocks locks,
      @Value("${results.xml.submission-id.floor:0}") long floor) {
    this.jdbc = jdbc;
    this.store = store;
    this.locks = locks;
    this.floor = floor;
  }

  public long allocate() {
    return locks.await(LOCK, Duration.ofSeconds(LEASE_SECONDS), Duration.ofSeconds(30), () -> {
      Long dbMax = jdbc.queryForObject(
          "SELECT NVL(MAX(results_submission_id), 0) FROM the.results_electronic_submission",
          new MapSqlParameterSource(), Long.class);
      long id = Math.max(Math.max(dbMax == null ? 0 : dbMax, store.readCounter()), floor) + 1;
      if (id < 1) id = 1;
      while (store.recordExists(id)) id++;
      store.writeCounter(id);
      return id;
    });
  }
}
