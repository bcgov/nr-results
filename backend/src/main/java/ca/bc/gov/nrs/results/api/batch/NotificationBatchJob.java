package ca.bc.gov.nrs.results.api.batch;

import ca.bc.gov.nrs.results.api.batch.Batch601Dao.ClientNames;
import ca.bc.gov.nrs.results.api.notification.MailMessage;
import ca.bc.gov.nrs.results.api.notification.MailSmtpResultsMailer;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The legacy notification batch ({@code tasks.xml} {@code notification-task} → {@code NotificationTask} →
 * {@code BatchMain.start} → {@code DBProcTask} + {@code EmailByDistrict}), as a scheduled job. Spec:
 * docs/legacy/business-rules-java.md "Batch and scheduled jobs" B1-B3, docs/legacy/plsql-catalog.md
 * "RESULTS_601_BATCH_SCRIPT"; behaviour and deploy settings in docs/batch.md.
 *
 * <ul>
 *   <li>Schedule: {@code results.batch.cron} in {@code results.batch.zone} (default 08:00 Pacific daily; legacy
 *   ran once per daily application start at 08:00). Every pod schedules it; the ShedLock lock
 *   {@value #LOCK_NAME} lets exactly one run it.</li>
 *   <li>Day check ({@code BatchMain}): on {@code results.batch.overdue-day-of-week} (legacy
 *   {@code batch.email.results.overdue.dayofweek}, {@code Calendar} numbering, 1 = Sunday) the four overdue
 *   lists <b>and</b> the submitted amendments ({@code MAINLINE('GET_OVERDUE_AMLG_OPNS')}); other days only the
 *   submitted amendments ({@code GET_SUBMITTED_AMENDMENTS}).</li>
 *   <li>Per district in first-seen order: the overdue digest (To district, CC region) then the submitted
 *   amendments notice (To district only). Nothing is sent when the district address is blank. A failure is
 *   logged and the loop goes on.</li>
 *   <li>{@code EMAIL_SENT_IND}: legacy {@code set_email_sent_ind} committed 'Y' on every SUB event of the last
 *   24 hours, autonomously, before reading the rows or sending anything; here the SUB events behind a district's
 *   submitted-amendments notice are set 'Y' in their own transaction only after that e-mail was accepted by the
 *   relay (the mailer's outcome callback).</li>
 *   <li>Kill switches: {@code results.batch.enabled} (the whole job) and {@code results.mail.send-enabled} (the
 *   e-mails are logged, not sent, and no event is marked).</li>
 * </ul>
 */
@Component
public class NotificationBatchJob {

  private static final Logger log = LoggerFactory.getLogger(NotificationBatchJob.class);

  /** The ShedLock lock name (row in {@code THE.RESULTS_SHEDLOCK}). */
  public static final String LOCK_NAME = "results601NotificationBatch";

  static final String OVERDUE_TEMPLATE = "resultsEmailTemplate";
  static final String SUBMITTED_TEMPLATE = "batchDistrictAmendSubmitEmail";

  /** What one run did (for logs and tests). */
  public record RunSummary(boolean ran, boolean weekly, int districts, int emailsQueued, int emailsSent,
      int eventsMarked) {
    static RunSummary skipped() {
      return new RunSummary(false, false, 0, 0, 0, 0);
    }
  }

  private final Batch601Dao dao;
  private final Batch601Composer composer;
  private final MailSmtpResultsMailer mailer;
  private final TransactionTemplate readTransaction;
  private final TransactionTemplate markTransaction;
  private final boolean enabled;
  private final int overdueDayOfWeek;
  private final Clock clock;

  @Autowired
  public NotificationBatchJob(Batch601Dao dao, Batch601Composer composer, MailSmtpResultsMailer mailer,
      PlatformTransactionManager txManager,
      @Value("${results.batch.enabled:true}") boolean enabled,
      @Value("${results.batch.overdue-day-of-week:1}") int overdueDayOfWeek,
      @Value("${results.batch.zone:America/Vancouver}") String zone) {
    this(dao, composer, mailer, readOnly(txManager), requiresNew(txManager), enabled, overdueDayOfWeek,
        Clock.system(ZoneId.of(zone)));
  }

  NotificationBatchJob(Batch601Dao dao, Batch601Composer composer, MailSmtpResultsMailer mailer,
      TransactionTemplate readTransaction, TransactionTemplate markTransaction, boolean enabled,
      int overdueDayOfWeek, Clock clock) {
    if (overdueDayOfWeek < 1 || overdueDayOfWeek > 7) {
      throw new IllegalArgumentException("results.batch.overdue-day-of-week must be 1 (Sunday) to 7 (Saturday): "
          + overdueDayOfWeek);
    }
    this.dao = dao;
    this.composer = composer;
    this.mailer = mailer;
    this.readTransaction = readTransaction;
    this.markTransaction = markTransaction;
    this.enabled = enabled;
    this.overdueDayOfWeek = overdueDayOfWeek;
    this.clock = clock;
  }

  /** The scheduled entry point (legacy {@code NotificationTask.onNotification}). */
  @Scheduled(cron = "${results.batch.cron:0 0 8 * * *}", zone = "${results.batch.zone:America/Vancouver}")
  @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${results.batch.lock-at-most-for:PT1H}",
      lockAtLeastFor = "${results.batch.lock-at-least-for:PT5M}")
  public void scheduled() {
    try {
      run();
    } catch (RuntimeException e) {
      // legacy BatchMain.start: "start() failed..." logged, nothing thrown
      log.error("Notification batch failed", e);
    }
  }

  /** One run: day check, extraction, then the per-district e-mails. */
  public RunSummary run() {
    if (!enabled) {
      log.info("Notification batch disabled (results.batch.enabled=false); not run");
      return RunSummary.skipped();
    }
    boolean weekly = legacyDayOfWeek(LocalDate.now(clock).getDayOfWeek()) == overdueDayOfWeek;
    log.info("Notification batch started ({} run)", weekly ? "weekly overdue" : "daily");

    List<Batch601DistrictNotice> notices = readTransaction.execute(s -> {
      ClientNames names = dao.clientNames();
      List<Batch601Item> amalgamations = List.of();
      List<Batch601Item> amendments = List.of();
      List<Batch601Item> relief = List.of();
      List<Batch601Item> regimes = List.of();
      if (weekly) {
        amalgamations = extract("overdue amalgamations", dao::overdueAmalgamations, names);
        amendments = extract("overdue amendments", dao::overdueAmendments, names);
        relief = extract("overdue relief applications", dao::overdueReliefApplications, names);
        regimes = extract("overdue standards proposals", dao::overdueStandardsProposals, names);
      }
      List<Batch601Item> submitted = extract("submitted amendments", dao::submittedAmendments, names);
      return composer.compose(amalgamations, amendments, relief, regimes, submitted);
    });
    if (notices == null) notices = List.of();

    int[] counts = new int[3]; // queued, sent, marked
    for (Batch601DistrictNotice n : notices) {
      if (n.districtEmail().isEmpty()) {
        // legacy deliverEmail: "if (districtEmail != null)"
        log.warn("Notification batch: district {} ({}) has no inbox address; nothing sent", n.orgUnitNo(),
            n.districtName());
        continue;
      }
      if (n.overdueValues() != null) {
        counts[0]++;
        send(new MailMessage(OVERDUE_TEMPLATE, List.of(n.districtEmail()), List.of(n.regionEmail()),
            n.overdueValues()), sent -> {
              if (sent) counts[1]++;
            });
      }
      if (n.submittedValues() != null) {
        counts[0]++;
        send(new MailMessage(SUBMITTED_TEMPLATE, List.of(n.districtEmail()), List.of(), n.submittedValues()),
            sent -> {
              if (!sent) return;
              counts[1]++;
              counts[2] += mark(n);
            });
      }
    }
    RunSummary summary = new RunSummary(true, weekly, notices.size(), counts[0], counts[1], counts[2]);
    log.info("Notification batch finished: {}", summary);
    return summary;
  }

  /** {@code java.util.Calendar.DAY_OF_WEEK}: 1 = Sunday ... 7 = Saturday. */
  static int legacyDayOfWeek(DayOfWeek day) {
    return day.getValue() % 7 + 1;
  }

  private List<Batch601Item> extract(String what, Function<ClientNames, List<Batch601Item>> query,
      ClientNames names) {
    try {
      return query.apply(names);
    } catch (RuntimeException e) {
      // legacy: each cursor's PL/SQL handler appended to p_error_message, which DBProcTask only logged
      log.error("Notification batch: reading {} failed; that list is empty this run", what, e);
      return List.of();
    }
  }

  private void send(MailMessage message, java.util.function.Consumer<Boolean> outcome) {
    try {
      // No transaction is active here, so the mailer sends now and calls back synchronously.
      mailer.sendAfterCommit(message, outcome);
    } catch (RuntimeException e) {
      log.error("Notification batch: e-mail {} to {} failed", message.template(), message.to(), e);
    }
  }

  private int mark(Batch601DistrictNotice n) {
    if (n.auditEventIds().isEmpty()) return 0;
    try {
      Integer rows = markTransaction.execute(s -> dao.markEmailSent(new ArrayList<>(n.auditEventIds())));
      return rows == null ? 0 : rows;
    } catch (RuntimeException e) {
      log.error("Notification batch: marking audit events {} e-mail sent failed", n.auditEventIds(), e);
      return 0;
    }
  }

  private static TransactionTemplate readOnly(PlatformTransactionManager txManager) {
    TransactionTemplate t = new TransactionTemplate(txManager);
    t.setReadOnly(true);
    return t;
  }

  private static TransactionTemplate requiresNew(PlatformTransactionManager txManager) {
    TransactionTemplate t = new TransactionTemplate(txManager);
    t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return t;
  }
}
