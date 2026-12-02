package ca.bc.gov.nrs.results.api.xml;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Runs submissions in the background (legacy: the AQ-driven ResultsAgent; docs/xml-submission.md "Lifecycle"):
 * <ul>
 *   <li>{@link #submit}: right after an upload, on a bounded in-process pool ({@code results.xml.workers}, default 1:
 *       legacy processed one message at a time); a full queue leaves the submission to the sweep;</li>
 *   <li>a retry after a recoverable error is scheduled in-process at its backoff time;</li>
 *   <li>the sweep (once {@code results.xml.sweep.initial-delay} after start-up, then every
 *       {@code results.xml.sweep.interval}), guarded by the cluster lock {@code results-xml-sweep}, resumes every
 *       submission left in SUB (due) or PRO (a pod stopped mid-file) from the index.</li>
 * </ul>
 * Each attempt holds the cluster lock {@code results-xml-submission-<id>} (lease
 * {@code results.xml.processing-lease}), so a submission is never processed by two pods at once; after a pod dies,
 * the sweep can resume its submission once the lease has expired.
 */
@Component
public class XmlSubmissionDispatcher {

  private static final Logger LOG = LoggerFactory.getLogger(XmlSubmissionDispatcher.class);
  static final String SWEEP_LOCK = "results-xml-sweep";

  private final XmlSubmissionProcessor processor;
  private final XmlSubmissionStore store;
  private final XmlLocks locks;
  private final Duration lease;
  private final Duration sweepInterval;
  private final Duration initialDelay;
  private final boolean sweepEnabled;
  private final ThreadPoolExecutor workers;
  private final ScheduledExecutorService timer;

  public XmlSubmissionDispatcher(XmlSubmissionProcessor processor, XmlSubmissionStore store, XmlLocks locks,
      @Value("${results.xml.workers:1}") int workers,
      @Value("${results.xml.queue-capacity:100}") int queueCapacity,
      @Value("${results.xml.processing-lease:PT1H}") Duration lease,
      @Value("${results.xml.sweep.interval:PT5M}") Duration sweepInterval,
      @Value("${results.xml.sweep.initial-delay:PT30S}") Duration initialDelay,
      @Value("${results.xml.sweep.enabled:true}") boolean sweepEnabled) {
    this.processor = processor;
    this.store = store;
    this.locks = locks;
    this.lease = lease;
    this.sweepInterval = sweepInterval;
    this.initialDelay = initialDelay;
    this.sweepEnabled = sweepEnabled;
    int n = Math.max(1, workers);
    this.workers = new ThreadPoolExecutor(n, n, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(Math.max(1,
        queueCapacity)), r -> {
          Thread t = new Thread(r, "xml-submission-worker");
          t.setDaemon(true);
          return t;
        });
    this.timer = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "xml-submission-timer");
      t.setDaemon(true);
      return t;
    });
  }

  /** Queues a submission; false when the queue is full (the sweep will pick it up). */
  public boolean submit(long id) {
    try {
      workers.execute(() -> runOnce(id));
      return true;
    } catch (RejectedExecutionException e) {
      LOG.warn("XML submission {} not queued (queue full); the sweep will process it", id);
      return false;
    }
  }

  /** One attempt under the submission's cluster lock; schedules the retry when one is due. */
  void runOnce(long id) {
    try {
      boolean ran = locks.tryRun("results-xml-submission-" + id, lease, () -> {
        XmlSubmissionProcessor.Result r = processor.attempt(id);
        if (r == XmlSubmissionProcessor.Result.RETRY_SCHEDULED) scheduleRetry(id);
      });
      if (!ran) LOG.debug("XML submission {} is being processed elsewhere", id);
    } catch (RuntimeException e) {
      LOG.error("XML submission {} could not be processed now; the sweep will retry", id, e);
    }
  }

  private void scheduleRetry(long id) {
    store.record(id).ifPresent(r -> {
      Instant at = r.nextAttemptAt() == null ? Instant.now() : r.nextAttemptAt();
      long delayMs = Math.max(0, Duration.between(Instant.now(), at).toMillis());
      timer.schedule(() -> submit(id), delayMs, TimeUnit.MILLISECONDS);
    });
  }

  @EventListener(ApplicationReadyEvent.class)
  public void startSweep() {
    if (!sweepEnabled) return;
    timer.scheduleWithFixedDelay(this::sweep, initialDelay.toMillis(), sweepInterval.toMillis(),
        TimeUnit.MILLISECONDS);
  }

  /** Queues every SUB (due) and PRO submission; one pod at a time. */
  public void sweep() {
    try {
      if (!store.isConfigured()) return;
      locks.tryRun(SWEEP_LOCK, sweepInterval, () -> {
        Instant now = Instant.now();
        for (XmlSubmissionSummary s : store.index()) {
          boolean due = s.status() == XmlSubmissionStatus.PRO
              || (s.status() == XmlSubmissionStatus.SUB && (s.nextAttemptAt() == null || !s.nextAttemptAt().isAfter(now)));
          if (due) submit(s.submissionId());
        }
      });
    } catch (RuntimeException e) {
      LOG.warn("XML submission sweep failed; next run in {}", sweepInterval, e);
    }
  }

  @PreDestroy
  void stop() {
    timer.shutdownNow();
    workers.shutdown();
  }
}
