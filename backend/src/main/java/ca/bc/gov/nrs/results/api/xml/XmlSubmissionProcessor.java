package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.w3c.dom.Element;

/**
 * One processing attempt of a stored submission: legacy {@code ResultsAgent.handleMessage} after the pre-parse
 * checks (done at upload), {@code ResultsSubmissionMetadataProcessor}, then {@link XmlOpeningOrchestrator} per
 * opening, and {@code ResultsStatusAgent} (docs/legacy/esf-submissions.md §3).
 *
 * <h2>Transaction model (§3.2)</h2>
 * One database transaction for the whole file ({@link TransactionTemplate}, REQUIRES_NEW), a savepoint per opening;
 * a good opening stays even if a later one fails (PTL). Any exception (legacy: an SQLException that reached JDBC,
 * savepoint failures) is <em>recoverable</em>: the whole transaction rolls back, the record goes back to SUB with a
 * backoff, and the file is re-run from the start; after {@code results.xml.retry.max-attempts} the submission is
 * rejected with an explanation (legacy retried on the queue forever and notified the admin).
 *
 * <h2>Outcome after commit</h2>
 * The outcome and the final record are written after the commit. If a pod dies in between, the record stays PRO and
 * the sweep resumes it; a RESULTS_ELECTRONIC_SUBMISSION row for the id (written by C.3 when an opening was posted)
 * shows the work committed, so the file is not applied twice: the submission is closed as PTL with an explanation.
 */
@Component
public class XmlSubmissionProcessor {

  private static final Logger LOG = LoggerFactory.getLogger(XmlSubmissionProcessor.class);
  static final ZoneId ZONE = ZoneId.of("America/Vancouver");

  private final XmlSubmissionStore store;
  private final XmlDocumentParser parser;
  private final XmlSecurityDao securityDao;
  private final XmlOpeningOrchestrator orchestrator;
  private final XmlMessageRenderer renderer;
  private final XmlStatusAgent statusAgent;
  private final XmlSubmissionMailer mailer;
  private final TransactionTemplate fileTx;
  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;
  private final int maxAttempts;
  private final Duration backoff;
  private final Duration maxBackoff;
  private final Clock clock;

  @Autowired
  public XmlSubmissionProcessor(XmlSubmissionStore store, XmlDocumentParser parser, XmlSecurityDao securityDao,
      XmlOpeningOrchestrator orchestrator, XmlMessageRenderer renderer, XmlStatusAgent statusAgent,
      XmlSubmissionMailer mailer, PlatformTransactionManager txManager, NamedParameterJdbcTemplate jdbc,
      MessageSource messages,
      @Value("${results.xml.retry.max-attempts:5}") int maxAttempts,
      @Value("${results.xml.retry.backoff:PT1M}") Duration backoff,
      @Value("${results.xml.retry.max-backoff:PT30M}") Duration maxBackoff) {
    this(store, parser, securityDao, orchestrator, renderer, statusAgent, mailer, fileTx(txManager), jdbc, messages,
        maxAttempts, backoff, maxBackoff, Clock.systemUTC());
  }

  XmlSubmissionProcessor(XmlSubmissionStore store, XmlDocumentParser parser, XmlSecurityDao securityDao,
      XmlOpeningOrchestrator orchestrator, XmlMessageRenderer renderer, XmlStatusAgent statusAgent,
      XmlSubmissionMailer mailer, TransactionTemplate fileTx, NamedParameterJdbcTemplate jdbc,
      MessageSource messages, int maxAttempts, Duration backoff, Duration maxBackoff, Clock clock) {
    this.store = store;
    this.parser = parser;
    this.securityDao = securityDao;
    this.orchestrator = orchestrator;
    this.renderer = renderer;
    this.statusAgent = statusAgent;
    this.mailer = mailer;
    this.fileTx = fileTx;
    this.jdbc = jdbc;
    this.messages = messages;
    this.maxAttempts = Math.max(1, maxAttempts);
    this.backoff = backoff;
    this.maxBackoff = maxBackoff;
    this.clock = clock;
  }

  private static TransactionTemplate fileTx(PlatformTransactionManager tm) {
    TransactionTemplate t = new TransactionTemplate(tm);
    t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return t;
  }

  /** What one attempt did. */
  public enum Result { NOT_DUE, PROCESSED, RETRY_SCHEDULED, FAILED }

  /** Runs one attempt if the submission is due (call holding the submission's cluster lock). */
  public Result attempt(long id) {
    XmlSubmissionRecord rec = store.record(id).orElse(null);
    if (rec == null || rec.status().isFinal()) return Result.NOT_DUE;
    Instant now = clock.instant();
    if (rec.status() == XmlSubmissionStatus.SUB && rec.nextAttemptAt() != null && rec.nextAttemptAt().isAfter(now)) {
      return Result.NOT_DUE;
    }
    boolean resumed = rec.attempts() > 0;
    rec = rec.started(now);
    store.save(rec);
    final XmlSubmissionRecord started = rec;
    try {
      if (resumed && !rec.validationOnly() && alreadyCommitted(id)) {
        finish(started, interruptedOutcome(started));
        return Result.PROCESSED;
      }
      byte[] bytes = store.readOriginal(id);
      XmlSubmissionDocument doc = new XmlSubmissionDocument(parser.parse(bytes));
      FileRun run = fileTx.execute(tx -> runFile(started, doc, tx));
      finish(started, outcome(started, run));
      return Result.PROCESSED;
    } catch (RuntimeException | java.io.IOException | org.xml.sax.SAXException e) {
      LOG.warn("XML submission {} attempt {} failed (recoverable)", id, started.attempts(), e);
      return recoverable(started, e);
    }
  }

  /** One file's report and the orchestrator results behind it. */
  record FileRun(XmlStatusAgent.Report report, List<XmlOpeningOrchestrator.Result> results) {}

  /** The DB work of one file, in its transaction. */
  FileRun runFile(XmlSubmissionRecord rec, XmlSubmissionDocument doc,
      org.springframework.transaction.TransactionStatus tx) {
    // ResultsSubmissionMetadataProcessor.getOrgUnit: failure stops everything (§3.1).
    Long orgUnitNo = securityDao.orgUnitNo(doc.districtCode());
    if (orgUnitNo == null) {
      List<String> meta = List.of(renderer.agentText("error-orgUnit"),
          text("results.xml.district.unknown", doc.districtCode()));
      return new FileRun(new XmlStatusAgent.Report(rec.submissionId(), rec.validationOnly(), List.of(), meta,
          List.of(), false), List.of());
    }
    UserContext user = new UserContext(rec.submittedBy(), rec.effectiveRole(), rec.ministry(), rec.userOrgUnitNo(),
        rec.userOrgLevel(), rec.clientNumber(), rec.clientLocnCode());
    XmlSubmissionContext ctx = new XmlSubmissionContext(rec.submissionId(), user, rec.submittedBy(),
        rec.clientNumber(), rec.clientLocnCode(), orgUnitNo, rec.fileName(),
        LocalDateTime.ofInstant(rec.submittedAt(), ZONE), rec.clientNumber() == null, rec.validationOnly());
    List<XmlStatusAgent.OpeningReport> reports = new ArrayList<>();
    List<XmlOpeningOrchestrator.Result> results = new ArrayList<>();
    for (Element opening : doc.openings()) {
      XmlOpeningOrchestrator.Result r = orchestrator.run(ctx, rec, opening, tx);
      results.add(r);
      reports.add(report(r));
    }
    return new FileRun(new XmlStatusAgent.Report(rec.submissionId(), rec.validationOnly(), List.of(), List.of(),
        reports, false), results);
  }

  private XmlStatusAgent.OpeningReport report(XmlOpeningOrchestrator.Result r) {
    List<String> gml = new ArrayList<>();
    List<String> validation = new ArrayList<>();
    List<String> application = new ArrayList<>();
    for (XmlMessage m : r.work().messages()) {
      String t = renderer.render(m);
      switch (m.kind()) {
        case GML -> gml.add(t);
        case VALIDATION -> validation.add(t);
        default -> application.add(t);
      }
    }
    return new XmlStatusAgent.OpeningReport(XmlFeatureKeys.opening(r.work().opening(), r.work().openingId), gml,
        validation, application, false);
  }

  private XmlSubmissionOutcome outcome(XmlSubmissionRecord rec, FileRun run) {
    XmlStatusAgent.Report report = run.report();
    List<XmlOpeningOrchestrator.Result> results = run.results();
    XmlSubmissionStatus status = statusAgent.status(report);
    String text = statusAgent.text(report);
    List<XmlSubmissionOutcome.Opening> openings = new ArrayList<>();
    for (int i = 0; i < report.openings().size(); i++) {
      XmlStatusAgent.OpeningReport o = report.openings().get(i);
      XmlOpeningOrchestrator.Result r = i < results.size() ? results.get(i) : null;
      List<XmlSubmissionOutcome.Message> msgs = new ArrayList<>();
      o.gml().forEach(t -> msgs.add(new XmlSubmissionOutcome.Message("GML", t)));
      o.validation().forEach(t -> msgs.add(new XmlSubmissionOutcome.Message("VALIDATION", t)));
      o.application().forEach(t -> msgs.add(new XmlSubmissionOutcome.Message("PROCESSING", t)));
      String key = XmlStatusAgent.messageKey(o, rec.validationOnly());
      Long openingId = r == null || r.work().openingId == null || r.work().openingId == 0 ? null : r.work().openingId;
      openings.add(new XmlSubmissionOutcome.Opening(i + 1, openingId, o.label(), key, statusAgent.keyText(key),
          !o.hasErrors(), msgs, r == null ? List.of() : r.wouldRender()));
    }
    List<String> fileMessages = new ArrayList<>(report.topLevel());
    fileMessages.addAll(report.metadata());
    return new XmlSubmissionOutcome(rec.submissionId(), status, text, statusAgent.html(text), fileMessages, openings,
        false, clock.instant());
  }

  private void finish(XmlSubmissionRecord rec, XmlSubmissionOutcome o) {
    store.putOutcome(o);
    XmlSubmissionRecord done = rec.completed(o.status(), o.completedAt(), null);
    store.save(done);
    try {
      mailer.sendOutcome(done, o);
    } catch (RuntimeException e) {
      LOG.error("XML submission {}: outcome e-mail failed", rec.submissionId(), e);
    }
  }

  private Result recoverable(XmlSubmissionRecord rec, Exception e) {
    String reason = e.getClass().getSimpleName() + ": " + e.getMessage();
    Instant now = clock.instant();
    try {
      if (rec.attempts() >= maxAttempts) {
        String msg = text("results.xml.retry.exhausted", String.valueOf(rec.attempts()));
        finish(rec, fileLevelOutcome(rec, XmlSubmissionStatus.REJ, msg, true));
        return Result.FAILED;
      }
      Instant next = now.plus(delay(rec.attempts()));
      String msg = text("results.xml.retry.pending", String.valueOf(rec.attempts()), String.valueOf(maxAttempts));
      store.putOutcome(fileLevelOutcome(rec, XmlSubmissionStatus.SUB, msg, true));
      store.save(rec.retryLater(next, reason));
      return Result.RETRY_SCHEDULED;
    } catch (RuntimeException storeFailure) {
      // Object storage is down too: the record stays PRO and the sweep resumes it after the lock lease.
      LOG.error("XML submission {}: could not record the failed attempt", rec.submissionId(), storeFailure);
      return Result.RETRY_SCHEDULED;
    }
  }

  /** Backoff after attempt {@code n}: base x 2^(n-1), capped. */
  Duration delay(int n) {
    Duration d = backoff.multipliedBy(1L << Math.min(Math.max(n - 1, 0), 20));
    return d.compareTo(maxBackoff) > 0 ? maxBackoff : d;
  }

  private XmlSubmissionOutcome fileLevelOutcome(XmlSubmissionRecord rec, XmlSubmissionStatus status, String msg,
      boolean recoverable) {
    XmlStatusAgent.Report report = new XmlStatusAgent.Report(rec.submissionId(), rec.validationOnly(), List.of(msg),
        List.of(), List.of(), recoverable);
    String text = statusAgent.text(report);
    return new XmlSubmissionOutcome(rec.submissionId(), status, text, statusAgent.html(text), List.of(msg),
        List.of(), recoverable, clock.instant());
  }

  private XmlSubmissionOutcome interruptedOutcome(XmlSubmissionRecord rec) {
    return fileLevelOutcome(rec, XmlSubmissionStatus.PTL,
        text("results.xml.outcome.lost", String.valueOf(rec.submissionId())), false);
  }

  /** C.3 inserted RESULTS_ELECTRONIC_SUBMISSION for this id: an earlier attempt committed. */
  boolean alreadyCommitted(long id) {
    Integer n = jdbc.queryForObject(
        "SELECT COUNT(*) FROM the.results_electronic_submission WHERE results_submission_id = :id",
        new MapSqlParameterSource("id", id), Integer.class);
    return n != null && n > 0;
  }

  private String text(String key, String... args) {
    return messages.getMessage(key, args, key, Locale.CANADA);
  }
}
