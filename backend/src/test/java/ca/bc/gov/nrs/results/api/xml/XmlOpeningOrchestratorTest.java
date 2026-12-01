package ca.bc.gov.nrs.results.api.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlActivityArea;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningArea;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlStandardsArea;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.TransactionStatus;
import org.w3c.dom.Element;

/** Legacy call order (OpeningProcessor / OpeningCOP / PROCESS_XML C.2) and savepoint semantics, areas mocked. */
class XmlOpeningOrchestratorTest {

  XmlOpeningArea op;
  XmlStandardsArea st;
  XmlActivityArea ac;
  XmlSecurity security;
  TransactionStatus tx;
  Object savepoint = new Object();
  XmlOpeningOrchestrator orchestrator;

  @SuppressWarnings("unchecked")
  static <T> ObjectProvider<T> provider(T t) {
    ObjectProvider<T> p = mock(ObjectProvider.class);
    when(p.getIfAvailable()).thenReturn(t);
    return p;
  }

  @BeforeEach
  void setUp() {
    op = mock(XmlOpeningArea.class);
    st = mock(XmlStandardsArea.class);
    ac = mock(XmlActivityArea.class);
    security = mock(XmlSecurity.class);
    tx = mock(TransactionStatus.class);
    when(tx.createSavepoint()).thenReturn(savepoint);
    doAnswer(a -> {
      ((XmlOpeningWork) a.getArgument(0)).openingId = 42L;
      return null;
    }).when(op).resolve(any());
    orchestrator = new XmlOpeningOrchestrator(provider(op), provider(st), provider(ac),
        new XmlGmlGeometryReader(XmlGmlGeometryReaderTest.valid()), security);
  }

  static XmlSubmissionContext ctx(boolean validationOnly) {
    return new XmlSubmissionContext(10, null, "IDIR\\X", null, null, 5L, "f.xml", LocalDateTime.now(), true,
        validationOnly);
  }

  static XmlSubmissionRecord rec() {
    return new XmlSubmissionRecord(10, XmlSubmissionStatus.PRO, false, "IDIR\\X", "", "", null, true, List.of(),
        null, true, 5L, "D", null, null, "DCK", "x", "f.xml", 1, 1, Instant.EPOCH, null, null, 1, null, null);
  }

  /** The first opening of the full sample (definition, disturbance, activity, polygon, milestone). */
  static Element sampleOpening(String from, String to) throws Exception {
    String xml = new String(XmlSchemaValidatorTest.sample("valid-full.xml"), StandardCharsets.UTF_8).replace(from, to);
    return new XmlSubmissionDocument(new XmlDocumentParser().parse(xml.getBytes(StandardCharsets.UTF_8)))
        .openings().get(0);
  }

  static Element sampleOpening() throws Exception {
    return sampleOpening("", "");
  }

  static org.mockito.stubbing.Answer<Void> message(XmlMessage.Kind kind, String text) {
    return a -> {
      ((XmlOpeningWork) a.getArgument(0)).add(XmlMessage.literal(kind, text));
      return null;
    };
  }

  @Test
  void aCleanOpeningRunsEveryStepInLegacyOrderAndIsPosted() throws Exception {
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(false), rec(), sampleOpening(), tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.POSTED);
    assertThat(r.posted()).isTrue();
    InOrder o = inOrder(tx, op, st, ac, security);
    o.verify(tx).createSavepoint();
    o.verify(op).resolve(any());
    o.verify(security).checkOpening(any());
    o.verify(op).accumulateOpeningAndTenure(any());
    o.verify(st).accumulateStandards(any());
    o.verify(ac).accumulateDisturbances(any());
    o.verify(st).accumulateMilestones(any());
    o.verify(ac).accumulateActivitiesAndPolygons(any());
    o.verify(op).accumulateAmalgamationAndMapsheet(any());
    o.verify(op).validate(any());
    o.verify(ac).validateForestCover(any());
    o.verify(ac).validateActivities(any());
    o.verify(op).processOpening(any());
    o.verify(ac).processDisturbances(any());
    o.verify(ac).processSilviculture(any());
    o.verify(ac).processForestCover(any());
    o.verify(op).deriveOpeningGeometry(any());
    o.verify(st).processMilestones(any());
    o.verify(op).processCutBlocksAndMilestoneDates(any());
    o.verify(op).processAmalgamation(any());
    o.verify(op).finish(any());
    o.verify(tx).releaseSavepoint(savepoint);
    verify(tx, never()).rollbackToSavepoint(any());
    // §11.1: the opening definition and the activity have geometry; the disturbance and polygon do not.
    assertThat(r.wouldRender()).extracting(XmlSubmissionOutcome.RenderTarget::formType)
        .containsExactly("OPENING", "ACTIVITY");
    assertThat(r.work().hasMilestoneDeclaration).isTrue();
  }

  @Test
  void accumulationStopsAtTheFirstFailingStepAndRollsBack() throws Exception {
    doAnswer(message(XmlMessage.Kind.PROCESSING, "bad SU")).when(st).accumulateStandards(any());
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(false), rec(), sampleOpening(), tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.ACCUMULATE);
    verify(tx).rollbackToSavepoint(savepoint);
    verify(op, never()).accumulateAmalgamationAndMapsheet(any());
    verify(ac, never()).accumulateDisturbances(any());
    verify(op, never()).validate(any());
  }

  @Test
  void allThreeValidationsRunBeforeTheDecision() throws Exception {
    doAnswer(message(XmlMessage.Kind.VALIDATION, "v1")).when(op).validate(any());
    doAnswer(message(XmlMessage.Kind.VALIDATION, "v2")).when(ac).validateActivities(any());
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(false), rec(), sampleOpening(), tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.VALIDATE);
    verify(ac).validateForestCover(any());
    verify(ac).validateActivities(any());
    verify(op, never()).processOpening(any());
    verify(tx).rollbackToSavepoint(savepoint);
    assertThat(r.work().messages()).extracting(XmlMessage::literal).containsExactly("v1", "v2");
  }

  @Test
  void optionalValidationsAreSkippedWithoutTheirFeatures() throws Exception {
    String xml = new String(XmlSchemaValidatorTest.sample("valid-full.xml"), StandardCharsets.UTF_8)
        .replaceAll("(?s)<rst:openingItem>\\s*<rst:ForestCoverPolygon>.*?</rst:openingItem>", "");
    Element o = new XmlSubmissionDocument(new XmlDocumentParser().parse(xml.getBytes(StandardCharsets.UTF_8)))
        .openings().get(0);
    orchestrator.run(ctx(false), rec(), o, tx);
    verify(ac, never()).validateForestCover(any());
    verify(ac).validateActivities(any());
  }

  @Test
  void processingRunsEveryStepDespiteErrorsButSkipsAmalgamation() throws Exception {
    doAnswer(message(XmlMessage.Kind.PROCESSING, "p1")).when(op).processOpening(any());
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(false), rec(), sampleOpening(), tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.PROCESS);
    verify(ac).processDisturbances(any());
    verify(ac).processSilviculture(any());
    verify(ac).processForestCover(any());
    verify(op).deriveOpeningGeometry(any());
    verify(st).processMilestones(any());
    verify(op).processCutBlocksAndMilestoneDates(any());
    verify(op, never()).processAmalgamation(any());
    verify(op).finish(any());
    verify(tx).rollbackToSavepoint(savepoint);
    assertThat(r.wouldRender()).isEmpty();
  }

  @Test
  void anAbortedProcessLeavesStepSixEarlyAndSkipsAmalgamation() throws Exception {
    doAnswer(a -> {
      XmlOpeningWork w = a.getArgument(0);
      w.add(XmlMessage.number(XmlMessage.Kind.PROCESSING, 1, null));
      w.processAborted = true;
      return null;
    }).when(op).processOpening(any());
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(false), rec(), sampleOpening(), tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.PROCESS);
    verify(ac, never()).processDisturbances(any());
    verify(op, never()).deriveOpeningGeometry(any());
    verify(op, never()).processAmalgamation(any());
    verify(op).finish(any());
    verify(tx).rollbackToSavepoint(savepoint);
  }

  @Test
  void validationOnlyRunsEverythingThenRollsBack() throws Exception {
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(true), rec(), sampleOpening(), tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.VALIDATED);
    assertThat(r.posted()).isFalse();
    assertThat(r.work().messages()).isEmpty();
    verify(op).finish(any());
    verify(tx).rollbackToSavepoint(savepoint);
    verify(tx, never()).releaseSavepoint(any());
    assertThat(r.wouldRender()).isEmpty();
  }

  @Test
  void securityFailureRollsBackBeforeAccumulation() throws Exception {
    when(security.checkOpening(any())).thenReturn(XmlMessage.literal(XmlMessage.Kind.PROCESSING, "error-security-roles"));
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(false), rec(), sampleOpening(), tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.SECURITY);
    verify(tx).rollbackToSavepoint(savepoint);
    verify(op, never()).accumulateOpeningAndTenure(any());
  }

  @Test
  void resolveFailureStopsBeforeSecurity() throws Exception {
    doAnswer(message(XmlMessage.Kind.PROCESSING, "no opening")).when(op).resolve(any());
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(false), rec(), sampleOpening(), tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.RESOLVE);
    verifyNoInteractions(security);
    verify(tx).rollbackToSavepoint(savepoint);
  }

  @Test
  void gmlErrorsSkipTheOpeningUnlessValidationOnly() throws Exception {
    Element bad = sampleOpening("1001000,501000 1000000,501000", "1001000;501000 1000000,501000");
    XmlOpeningOrchestrator.Result r = orchestrator.run(ctx(false), rec(), bad, tx);
    assertThat(r.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.GML);
    verifyNoInteractions(op, st, ac);
    verify(tx, never()).createSavepoint();

    XmlOpeningOrchestrator.Result v = orchestrator.run(ctx(true), rec(),
        sampleOpening("1001000,501000 1000000,501000", "1001000;501000 1000000,501000"), tx);
    assertThat(v.stage()).isEqualTo(XmlOpeningOrchestrator.Stage.VALIDATED);
    verify(op).finish(any());
    assertThat(v.work().messages()).extracting(XmlMessage::kind).containsExactly(XmlMessage.Kind.GML);
  }

  @Test
  void anAreaExceptionPropagatesForTheWholeFileRetry() throws Exception {
    doThrow(new IllegalStateException("ORA-03113")).when(ac).processSilviculture(any());
    assertThatThrownBy(() -> orchestrator.run(ctx(false), rec(), sampleOpening(), tx))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void missingAreasAreAnInfrastructureError() throws Exception {
    @SuppressWarnings("unchecked")
    ObjectProvider<XmlActivityArea> none = mock(ObjectProvider.class);
    XmlOpeningOrchestrator o = new XmlOpeningOrchestrator(provider(op), provider(st), none,
        new XmlGmlGeometryReader(XmlGmlGeometryReaderTest.valid()), security);
    assertThatThrownBy(() -> o.run(ctx(false), rec(), sampleOpening(), tx))
        .hasMessageContaining("XmlActivityArea");
  }
}
