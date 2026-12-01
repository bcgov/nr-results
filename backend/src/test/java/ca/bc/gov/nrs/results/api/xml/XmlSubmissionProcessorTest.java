package ca.bc.gov.nrs.results.api.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcErrorText;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.w3c.dom.Element;

/** File transaction, outcome, retry/backoff and the committed-before-crash check (esf-submissions.md §3.2-§3.5). */
class XmlSubmissionProcessorTest {

  static final Instant NOW = Instant.parse("2026-03-01T10:00:00Z");

  XmlSubmissionStoreTest.MemoryStore objects;
  XmlSubmissionStore store;
  XmlSecurityDao securityDao;
  XmlOpeningOrchestrator orchestrator;
  XmlSubmissionMailer mailer;
  PlatformTransactionManager tm;
  NamedParameterJdbcTemplate jdbc;
  XmlSubmissionProcessor processor;

  @BeforeEach
  void setUp() throws Exception {
    objects = new XmlSubmissionStoreTest.MemoryStore();
    store = new XmlSubmissionStore(objects,
        XmlSubmissionStoreTest.locks(new XmlSubmissionStoreTest.FakeLocks()), XmlSubmissionStoreTest.mapper());
    securityDao = mock(XmlSecurityDao.class);
    when(securityDao.orgUnitNo("DCK")).thenReturn(1825L);
    orchestrator = mock(XmlOpeningOrchestrator.class);
    mailer = mock(XmlSubmissionMailer.class);
    tm = mock(PlatformTransactionManager.class);
    when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Integer.class))).thenReturn(0);
    ResourceBundleMessageSource m = XmlMessageRenderingTest.messages();
    XmlErrorReferenceDao dao = mock(XmlErrorReferenceDao.class);
    XmlMessageRenderer renderer = new XmlMessageRenderer(new FcErrorText(m), dao, m);
    processor = new XmlSubmissionProcessor(store, new XmlDocumentParser(), securityDao, orchestrator, renderer,
        new XmlStatusAgent(renderer, new XmlHelpUrlProcessor("", false)), mailer, new TransactionTemplate(tm), jdbc,
        m, 3, Duration.ofMinutes(1), Duration.ofMinutes(30), Clock.fixed(NOW, ZoneOffset.UTC));
    store.putOriginal(5, XmlSchemaValidatorTest.sample("valid-full.xml"), "valid-full.xml");
    store.save(XmlSubmissionStoreTest.record(5, XmlSubmissionStatus.SUB, "BCEID\\A"));
  }

  XmlOpeningOrchestrator.Result result(Element opening, XmlSubmissionContext ctx, boolean posted,
      XmlMessage... messages) {
    XmlOpeningWork w = new XmlOpeningWork(ctx, opening);
    w.openingId = 42L;
    for (XmlMessage m : messages) w.add(m);
    return new XmlOpeningOrchestrator.Result(w, posted ? XmlOpeningOrchestrator.Stage.POSTED
        : XmlOpeningOrchestrator.Stage.VALIDATE, posted, List.of());
  }

  @Test
  void aCleanFileIsAcceptedCommittedOnceAndMailed() {
    when(orchestrator.run(any(), any(), any(), any())).thenAnswer(a -> result(a.getArgument(2), a.getArgument(0), true));
    assertThat(processor.attempt(5)).isEqualTo(XmlSubmissionProcessor.Result.PROCESSED);
    verify(tm).commit(any());
    XmlSubmissionOutcome o = store.outcome(5).orElseThrow();
    assertThat(o.status()).isEqualTo(XmlSubmissionStatus.ACC);
    assertThat(o.openings()).singleElement().satisfies(op -> {
      assertThat(op.openingId()).isEqualTo(42L);
      assertThat(op.accepted()).isTrue();
      assertThat(op.messageKey()).isEqualTo("opening-processing-success");
      assertThat(op.openingLabel()).isEqualTo("Opening ID: 42 / OPN #: 92L 045 1.2-17 / Lic: A12345 CP: 12 Blk: B1"
          + " / TM:  Blk:");
    });
    assertThat(o.statusText()).startsWith("Outcome of submission: 5:\n\nOpening ID: 42");
    XmlSubmissionRecord r = store.record(5).orElseThrow();
    assertThat(r.status()).isEqualTo(XmlSubmissionStatus.ACC);
    assertThat(r.attempts()).isEqualTo(1);
    verify(mailer).sendOutcome(any(), any());
    // The context the areas get.
    ArgumentCaptor<XmlSubmissionContext> ctx = ArgumentCaptor.forClass(XmlSubmissionContext.class);
    verify(orchestrator).run(ctx.capture(), any(), any(), any(TransactionStatus.class));
    assertThat(ctx.getValue().submissionId()).isEqualTo(5);
    assertThat(ctx.getValue().adminDistrictNo()).isEqualTo(1825L);
    assertThat(ctx.getValue().clientNumber()).isEqualTo("00012345");
    assertThat(ctx.getValue().userIsMinistry()).isFalse();
  }

  @Test
  void aFailedOpeningRejectsTheFileWithItsMessages() {
    when(orchestrator.run(any(), any(), any(), any())).thenAnswer(a -> result(a.getArgument(2), a.getArgument(0),
        false, XmlMessage.literal(XmlMessage.Kind.VALIDATION, "bad polygon")));
    processor.attempt(5);
    XmlSubmissionOutcome o = store.outcome(5).orElseThrow();
    assertThat(o.status()).isEqualTo(XmlSubmissionStatus.REJ);
    assertThat(o.openings().get(0).messages()).extracting(XmlSubmissionOutcome.Message::text)
        .containsExactly("bad polygon");
    assertThat(o.openings().get(0).messageKey()).isEqualTo("opening-validation-failure");
  }

  @Test
  void anUnknownDistrictRejectsTheFileWithoutOpenings() {
    when(securityDao.orgUnitNo("DCK")).thenReturn(null);
    processor.attempt(5);
    XmlSubmissionOutcome o = store.outcome(5).orElseThrow();
    assertThat(o.status()).isEqualTo(XmlSubmissionStatus.REJ);
    assertThat(o.fileMessages()).hasSize(2);
    assertThat(o.fileMessages().get(0)).startsWith("The district code");
    verify(orchestrator, never()).run(any(), any(), any(), any());
  }

  @Test
  void aRecoverableErrorRollsBackAndRetriesWithBackoffThenGivesUp() {
    when(orchestrator.run(any(), any(), any(), any())).thenThrow(new IllegalStateException("ORA-03113"));
    assertThat(processor.attempt(5)).isEqualTo(XmlSubmissionProcessor.Result.RETRY_SCHEDULED);
    verify(tm).rollback(any());
    XmlSubmissionRecord r = store.record(5).orElseThrow();
    assertThat(r.status()).isEqualTo(XmlSubmissionStatus.SUB);
    assertThat(r.nextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
    assertThat(store.outcome(5).orElseThrow().recoverable()).isTrue();
    // Not due yet.
    assertThat(processor.attempt(5)).isEqualTo(XmlSubmissionProcessor.Result.NOT_DUE);
    // Force due and fail twice more: the third attempt is the last.
    store.save(store.record(5).orElseThrow().retryLater(NOW.minusSeconds(1), "x"));
    assertThat(processor.attempt(5)).isEqualTo(XmlSubmissionProcessor.Result.RETRY_SCHEDULED);
    assertThat(store.record(5).orElseThrow().nextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
    store.save(store.record(5).orElseThrow().retryLater(NOW.minusSeconds(1), "x"));
    assertThat(processor.attempt(5)).isEqualTo(XmlSubmissionProcessor.Result.FAILED);
    XmlSubmissionRecord done = store.record(5).orElseThrow();
    assertThat(done.status()).isEqualTo(XmlSubmissionStatus.REJ);
    assertThat(store.outcome(5).orElseThrow().fileMessages().get(0)).contains("after 3 attempts");
    verify(mailer).sendOutcome(any(), any());
  }

  @Test
  void validationOnlyReportsAValidationResultNotAPosting() {
    XmlSubmissionRecord r = store.record(5).orElseThrow();
    store.save(new XmlSubmissionRecord(5, XmlSubmissionStatus.SUB, true, r.submittedBy(), r.submitterName(),
        r.submitterEmail(), r.contactEmail(), r.idir(), r.grants(), r.effectiveRole(), r.ministry(), r.userOrgUnitNo(),
        r.userOrgLevel(), r.clientNumber(), r.clientLocnCode(), r.districtCode(), r.submittedClientCode(),
        r.fileName(), r.fileSize(), r.openingCount(), r.submittedAt(), null, null, 0, null, null));
    // The orchestrator rolled the opening back (validation-only): not posted, no message.
    when(orchestrator.run(any(), any(), any(), any())).thenAnswer(a -> result(a.getArgument(2), a.getArgument(0),
        false));
    processor.attempt(5);
    XmlSubmissionOutcome o = store.outcome(5).orElseThrow();
    assertThat(o.status()).isEqualTo(XmlSubmissionStatus.ACC);
    assertThat(o.openings().get(0).messageKey()).isEqualTo("opening-validation-success");
    assertThat(o.openings().get(0).messageText()).contains("Validation only");
    assertThat(o.openings().get(0).wouldRender()).isEmpty();
    verify(tm).commit(any());
  }

  @Test
  void backoffDoublesAndIsCapped() {
    assertThat(processor.delay(1)).isEqualTo(Duration.ofMinutes(1));
    assertThat(processor.delay(3)).isEqualTo(Duration.ofMinutes(4));
    assertThat(processor.delay(10)).isEqualTo(Duration.ofMinutes(30));
  }

  @Test
  void aResumedSubmissionThatAlreadyCommittedIsNotAppliedTwice() {
    store.save(store.record(5).orElseThrow().started(NOW.minusSeconds(3600)));
    when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Integer.class))).thenReturn(1);
    assertThat(processor.attempt(5)).isEqualTo(XmlSubmissionProcessor.Result.PROCESSED);
    verify(orchestrator, never()).run(any(), any(), any(), any());
    assertThat(store.record(5).orElseThrow().status()).isEqualTo(XmlSubmissionStatus.PTL);
    assertThat(store.outcome(5).orElseThrow().fileMessages().get(0)).contains("submission ID 5");
  }

  @Test
  void finalSubmissionsAreNotReprocessed() {
    store.save(store.record(5).orElseThrow().completed(XmlSubmissionStatus.ACC, NOW, null));
    assertThat(processor.attempt(5)).isEqualTo(XmlSubmissionProcessor.Result.NOT_DUE);
    assertThat(processor.attempt(6)).isEqualTo(XmlSubmissionProcessor.Result.NOT_DUE);
  }

  @Test
  void mailFailureDoesNotFailTheSubmission() {
    when(orchestrator.run(any(), any(), any(), any())).thenAnswer(a -> result(a.getArgument(2), a.getArgument(0), true));
    when(mailer.sendOutcome(any(), any())).thenThrow(new IllegalStateException("smtp"));
    assertThat(processor.attempt(5)).isEqualTo(XmlSubmissionProcessor.Result.PROCESSED);
    assertThat(store.record(5).orElseThrow().status()).isEqualTo(XmlSubmissionStatus.ACC);
  }
}
