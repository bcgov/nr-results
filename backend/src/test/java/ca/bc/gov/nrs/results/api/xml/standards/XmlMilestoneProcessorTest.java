package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.SUBMITTER;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.opening;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.su;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDeclaration;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.MilestoneRow;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** RESULTS_PROCESS_XML.process_milestone (C.8b, PROD). */
class XmlMilestoneProcessorTest {

  private static final LocalDate DATE = LocalDate.of(2023, 6, 1);
  private static final AuditContext PREVIOUS = new AuditContext(1L, OPENING, null, null, "APP", null, "U");

  private final XmlStandardsDao dao = mock(XmlStandardsDao.class);
  private final MilestoneDeclaration declarations = mock(MilestoneDeclaration.class);
  private final AuditService audit = mock(AuditService.class);
  private final XmlMilestoneProcessor processor = new XmlMilestoneProcessor(dao, declarations, audit);
  private final XmlStandardsState s = new XmlStandardsState();

  @BeforeEach
  void setUp() {
    when(audit.preserve()).thenReturn(PREVIOUS);
    when(dao.milestoneDeclareInd(any(), any())).thenReturn(Optional.of("Y"));
  }

  private static MilestoneRow m(String su, String type, LocalDate date, String comment) {
    return new MilestoneRow(su, type, OPENING, date, comment, "Y", 77L, SUBMITTER);
  }

  private XmlOpeningWork run() {
    XmlOpeningWork w = work(opening(""), "U");
    processor.process(w, s);
    return w;
  }

  @Test
  void noMilestonesDoesNothing() {
    XmlOpeningWork w = run();
    assertThat(w.processedMilestone).isFalse();
    verify(audit, never()).startEvent(any());
  }

  @Test
  void declaresInLegacyOrder() {
    s.sus.add(su(3L, "A"));
    s.milestones.add(m("A", "FG", DATE, "done"));
    s.milestones.add(m("B", "RG", DATE, null));
    when(dao.ssuIdsForLabel(OPENING, "B")).thenReturn(List.of(5L, 6L));
    when(dao.fgDueEarly(3L)).thenReturn(LocalDate.of(2020, 1, 1));
    XmlOpeningWork w = run();
    assertThat(w.messages()).isEmpty();
    assertThat(w.processedMilestone).isTrue();
    ArgumentCaptor<AuditEventRequest> r = ArgumentCaptor.forClass(AuditEventRequest.class);
    InOrder o = inOrder(audit, dao, declarations);
    o.verify(audit).preserve();
    o.verify(audit).startEvent(r.capture());
    o.verify(dao).declareMilestone(3L, "FG", DATE, "Y", 77L, SUBMITTER);
    o.verify(declarations).declareSuFg(eq(OPENING), eq(null), any(UserContext.class));
    o.verify(declarations).insertComment(eq(3L), eq("FG"), eq("done"), any(UserContext.class));
    o.verify(dao).declareMilestone(6L, "RG", DATE, "Y", 77L, SUBMITTER);
    o.verify(audit).stop();
    o.verify(audit).recover(PREVIOUS);
    assertThat(r.getValue().actionCode()).isEqualTo("MIL");
    assertThat(r.getValue().description()).isEqualTo("Milestone was modified");
    assertThat(r.getValue().xmlSubmissionId()).isEqualTo(77L);
    assertThat(r.getValue().emailSentInd()).isEqualTo("Y");
    verify(audit, times(1)).startEvent(any());
  }

  @Test
  void futureDateStops() {
    s.milestones.add(m("A", "FG", DATE, "x"));
    when(dao.isFuture(DATE)).thenReturn(true);
    assertThat(texts(run().messages())).containsExactly("Declared Date must be less than or equal to Today's Date");
    verify(dao, never()).declareMilestone(any(), anyString(), any(), any(), anyLong(), anyString());
    verify(audit, never()).recover(any());
  }

  @Test
  void missingMilestoneIsNoDataFound() {
    s.milestones.add(m("A", "PH", DATE, null));
    when(dao.ssuIdsForLabel(OPENING, "A")).thenReturn(List.of(5L));
    when(dao.milestoneDeclareInd(5L, "PH")).thenReturn(Optional.empty());
    assertThat(texts(run().messages())).containsExactly(
        "No Records Found on table STOCKING_MILESTONE in RESULTS_PROCESS_XML.PROCESS_MILESTONE package/procedure");
  }

  @Test
  void freeGrowingBeforeDueFailsAfterTheStatusChange() {
    s.milestones.add(m("A", "FG", DATE, "x"));
    when(dao.ssuIdsForLabel(OPENING, "A")).thenReturn(List.of(5L));
    when(dao.fgDueEarly(5L)).thenReturn(LocalDate.of(2024, 1, 1));
    assertThat(texts(run().messages())).containsExactly(
        "Free Growing Milestone declaration date cannot be earlier than due date");
    verify(declarations).declareSuFg(eq(OPENING), eq(null), any(UserContext.class));
    verify(declarations, never()).insertComment(anyLong(), any(), any(), any());
  }

  @Test
  void commentWithoutDeclarationStillInserted() {
    s.milestones.add(m("A", "RG", null, "note"));
    when(dao.ssuIdsForLabel(OPENING, "A")).thenReturn(List.of(5L));
    assertThat(run().messages()).isEmpty();
    verify(dao, never()).declareMilestone(any(), anyString(), any(), any(), anyLong(), anyString());
    verify(declarations).insertComment(eq(5L), eq("RG"), eq("note"), any(UserContext.class));
  }

  @Test
  void commentOnUnknownSuFailsLikeTheNotNullLink() {
    s.milestones.add(m("Z", "RG", null, "note"));
    assertThat(texts(run().messages())).containsExactly("An -1400, ORA-01400: cannot insert NULL into"
        + " (\"THE\".\"STOCKING_MILESTONE_CMT_LINK\".\"STOCKING_STANDARD_UNIT_ID\") error has occurred in"
        + " RESULTS_PROCESS_XML.PROCESS_MILESTONE package/procedure");
  }
}
