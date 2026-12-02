package ca.bc.gov.nrs.results.api.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.notification.MailMessage;
import ca.bc.gov.nrs.results.api.notification.MailSmtpResultsMailer;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** docs/legacy/business-rules-java.md "B1. Scheduling", "B3"; docs/batch.md. */
class NotificationBatchJobTest {

  static final ZoneId PACIFIC = ZoneId.of("America/Vancouver");
  /** 2026-11-29 is a Sunday, 2026-11-30 a Monday. */
  static final Clock SUNDAY = Clock.fixed(Instant.parse("2026-11-29T16:00:00Z"), PACIFIC);
  static final Clock MONDAY = Clock.fixed(Instant.parse("2026-11-30T16:00:00Z"), PACIFIC);

  private final Batch601Dao dao = mock(Batch601Dao.class);
  private final Batch601Composer composer = mock(Batch601Composer.class);
  private final MailSmtpResultsMailer mailer = mock(MailSmtpResultsMailer.class);
  private final PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
  private final List<MailMessage> sent = new ArrayList<>();
  private boolean relayAccepts = true;

  @BeforeEach
  void setUp() {
    when(dao.clientNames()).thenReturn(null);
    doAnswer(i -> {
      sent.add(i.getArgument(0));
      Consumer<Boolean> outcome = i.getArgument(1);
      outcome.accept(relayAccepts);
      return null;
    }).when(mailer).sendAfterCommit(any(MailMessage.class), any());
  }

  private NotificationBatchJob job(boolean enabled, Clock clock) {
    return new NotificationBatchJob(dao, composer, mailer, new TransactionTemplate(tx), new TransactionTemplate(tx),
        enabled, 1, clock);
  }

  private static Batch601DistrictNotice notice(String email, boolean overdue, boolean submitted, Long... events) {
    return new Batch601DistrictNotice("1817", "Mackenzie", email, "rnr@gov.bc.ca",
        overdue ? Map.of("OPENING_ITEMS", "x") : null, submitted ? Map.of("SUBMITTED_AMENDMENTS", "y") : null,
        List.of(events));
  }

  @Test
  void killSwitchSkipsEverything() {
    NotificationBatchJob.RunSummary s = job(false, SUNDAY).run();
    assertThat(s.ran()).isFalse();
    verifyNoInteractions(dao, composer, mailer);
  }

  @Test
  void theOverdueDayReadsAllFiveLists() {
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList())).thenReturn(List.of());
    NotificationBatchJob.RunSummary s = job(true, SUNDAY).run();
    assertThat(s.weekly()).isTrue();
    verify(dao).overdueAmalgamations(any());
    verify(dao).overdueAmendments(any());
    verify(dao).overdueReliefApplications(any());
    verify(dao).overdueStandardsProposals(any());
    verify(dao).submittedAmendments(any());
  }

  @Test
  void otherDaysReadOnlyTheSubmittedAmendments() {
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList())).thenReturn(List.of());
    NotificationBatchJob.RunSummary s = job(true, MONDAY).run();
    assertThat(s.weekly()).isFalse();
    verify(dao, never()).overdueAmalgamations(any());
    verify(dao, never()).overdueAmendments(any());
    verify(dao, never()).overdueReliefApplications(any());
    verify(dao, never()).overdueStandardsProposals(any());
    verify(dao).submittedAmendments(any());
  }

  @Test
  void aFailingCursorLeavesOnlyThatListEmpty() {
    when(dao.overdueAmendments(any())).thenThrow(new RuntimeException("ORA-01427"));
    List<Batch601Item> submitted = List.of(new Batch601Item(Batch601ItemType.SUBMITTED_AMENDMENTS, "1", "d", null,
        "1", "1817", "n", "e", List.of()));
    when(dao.submittedAmendments(any())).thenReturn(submitted);
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList())).thenReturn(List.of());
    job(true, SUNDAY).run();
    verify(composer).compose(List.of(), List.of(), List.of(), List.of(), submitted);
  }

  @Test
  void sendsTheDigestToDistrictCcRegionThenTheNoticeToDistrictOnly() {
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList()))
        .thenReturn(List.of(notice("dmk@gov.bc.ca", true, true, 10L, 11L)));
    when(dao.markEmailSent(List.of(10L, 11L))).thenReturn(2);
    NotificationBatchJob.RunSummary s = job(true, SUNDAY).run();
    assertThat(sent).hasSize(2);
    assertThat(sent.get(0).template()).isEqualTo("resultsEmailTemplate");
    assertThat(sent.get(0).to()).containsExactly("dmk@gov.bc.ca");
    assertThat(sent.get(0).cc()).containsExactly("rnr@gov.bc.ca");
    assertThat(sent.get(1).template()).isEqualTo("batchDistrictAmendSubmitEmail");
    assertThat(sent.get(1).to()).containsExactly("dmk@gov.bc.ca");
    assertThat(sent.get(1).cc()).isEmpty();
    assertThat(s).isEqualTo(new NotificationBatchJob.RunSummary(true, true, 1, 2, 2, 2));
    verify(dao).markEmailSent(List.of(10L, 11L));
  }

  @Test
  void eventsAreNotMarkedWhenTheNoticeWasNotSent() {
    relayAccepts = false;
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList()))
        .thenReturn(List.of(notice("dmk@gov.bc.ca", false, true, 10L)));
    NotificationBatchJob.RunSummary s = job(true, MONDAY).run();
    assertThat(sent).hasSize(1);
    assertThat(s.emailsSent()).isZero();
    verify(dao, never()).markEmailSent(any());
  }

  @Test
  void aDistrictWithoutAnAddressGetsNothingAndItsEventsStayUnmarked() {
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList()))
        .thenReturn(List.of(notice("", true, true, 10L), notice("dmk@gov.bc.ca", false, true, 12L)));
    job(true, SUNDAY).run();
    assertThat(sent).hasSize(1);
    verify(dao).markEmailSent(List.of(12L));
    verify(dao, never()).markEmailSent(List.of(10L));
  }

  @Test
  @SuppressWarnings("unchecked")
  void aSendFailureMovesOnToTheNextDistrict() {
    doAnswer(i -> {
      MailMessage m = i.getArgument(0);
      if (m.to().contains("bad@gov.bc.ca")) throw new IllegalStateException("relay down");
      sent.add(m);
      ((Consumer<Boolean>) i.getArgument(1)).accept(true);
      return null;
    }).when(mailer).sendAfterCommit(any(MailMessage.class), any());
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList()))
        .thenReturn(List.of(notice("bad@gov.bc.ca", true, false), notice("dmk@gov.bc.ca", true, false)));
    job(true, SUNDAY).run();
    assertThat(sent).extracting(m -> m.to().get(0)).containsExactly("dmk@gov.bc.ca");
  }

  @Test
  void scheduledNeverThrows() {
    when(dao.submittedAmendments(any())).thenReturn(List.of());
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList()))
        .thenThrow(new IllegalStateException("boom"));
    job(true, MONDAY).scheduled();
  }

  @Test
  void legacyCalendarDayNumbering() {
    assertThat(NotificationBatchJob.legacyDayOfWeek(DayOfWeek.SUNDAY)).isEqualTo(1);
    assertThat(NotificationBatchJob.legacyDayOfWeek(DayOfWeek.MONDAY)).isEqualTo(2);
    assertThat(NotificationBatchJob.legacyDayOfWeek(DayOfWeek.SATURDAY)).isEqualTo(7);
  }

  @Test
  void theOverdueDayIsConfigurable() {
    when(composer.compose(anyList(), anyList(), anyList(), anyList(), anyList())).thenReturn(List.of());
    NotificationBatchJob monday = new NotificationBatchJob(dao, composer, mailer, new TransactionTemplate(tx),
        new TransactionTemplate(tx), true, 2, MONDAY);
    assertThat(monday.run().weekly()).isTrue();
    assertThatThrownBy(() -> new NotificationBatchJob(dao, composer, mailer, new TransactionTemplate(tx),
        new TransactionTemplate(tx), true, 0, MONDAY)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new NotificationBatchJob(dao, composer, mailer, new TransactionTemplate(tx),
        new TransactionTemplate(tx), true, 8, MONDAY)).isInstanceOf(IllegalArgumentException.class);
  }

  // ------------------------------------------------------------------ wiring

  @Test
  void scheduledByTheCronPropertyUnderTheShedLockLock() throws Exception {
    Method m = NotificationBatchJob.class.getMethod("scheduled");
    Scheduled scheduled = m.getAnnotation(Scheduled.class);
    assertThat(scheduled.cron()).isEqualTo("${results.batch.cron:0 0 8 * * *}");
    assertThat(scheduled.zone()).isEqualTo("${results.batch.zone:America/Vancouver}");
    SchedulerLock lock = m.getAnnotation(SchedulerLock.class);
    assertThat(lock.name()).isEqualTo("results601NotificationBatch").isEqualTo(NotificationBatchJob.LOCK_NAME);
    assertThat(lock.lockAtMostFor()).isEqualTo("${results.batch.lock-at-most-for:PT1H}");
    assertThat(lock.lockAtLeastFor()).isEqualTo("${results.batch.lock-at-least-for:PT5M}");
    assertThat(Batch601SchedulingConfiguration.class.getAnnotation(EnableScheduling.class)).isNotNull();
    assertThat(Batch601SchedulingConfiguration.class.getAnnotation(EnableSchedulerLock.class)).isNotNull();
  }

  @Test
  void applicationPropertiesCarryTheLegacyDefaults() throws Exception {
    Properties p = new Properties();
    // the test classpath's application.properties shadows main's; read main's from the module directory
    try (InputStream in = new java.io.FileInputStream("src/main/resources/application.properties")) {
      p.load(in);
    }
    assertThat(p.getProperty("results.batch.enabled")).isEqualTo("${RESULTS_BATCH_ENABLED:true}");
    assertThat(p.getProperty("results.batch.cron")).isEqualTo("${RESULTS_BATCH_CRON:0 0 8 * * *}");
    assertThat(p.getProperty("results.batch.zone")).isEqualTo("${RESULTS_BATCH_ZONE:America/Vancouver}");
    assertThat(p.getProperty("results.batch.overdue-day-of-week"))
        .isEqualTo("${RESULTS_BATCH_OVERDUE_DAY_OF_WEEK:1}");
  }
}
