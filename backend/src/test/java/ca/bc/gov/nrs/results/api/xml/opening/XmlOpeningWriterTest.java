package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.rendered;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.state;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.work;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.OpeningTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.TenureTemp;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/** RESULTS_PROCESS_XML, opening half (§9 C.2-C.4b, C.8): statements in legacy order, audit, errors. */
class XmlOpeningWriterTest {

  private static final long ID = 5000L;
  private static final XmlGeometryValue GEOM = new XmlGeometryValue("POLYGON ((0 0, 1 0, 1 1, 0 0))", 1000003005);

  private XmlOpeningJdbc db;
  private AuditService audit;
  private GeoAudit geo;
  private CboaMaintenance cboa;
  private MilestoneRecalc milestones;
  private Ssu310Service amendments;
  private XmlOpeningWriter writer;
  private final AtomicInteger standardsRuns = new AtomicInteger();

  @BeforeEach
  void setUp() {
    db = new XmlOpeningJdbc();
    audit = mock(AuditService.class);
    geo = mock(GeoAudit.class);
    cboa = mock(CboaMaintenance.class);
    milestones = mock(MilestoneRecalc.class);
    amendments = mock(Ssu310Service.class);
    writer = new XmlOpeningWriter(db.jdbc, audit, geo, cboa, milestones, amendments);
    db.objects.put(XmlOpeningWriter.ORG_UNIT_EXISTS, 1);
    db.objects.put(XmlOpeningWriter.USER_DATA_COUNT, 0);
    db.objects.put(XmlOpeningWriter.NEXT_CBOA_ID, 900L);
    db.rows.put(XmlOpeningWriter.OPENING_ROW_LOCK, List.of(row("OPENING_ID", ID)));
    db.rows.put(XmlOpeningWriter.OPENING_ROW, List.of(row("OPENING_ID", ID)));
    db.rows.put(XmlOpeningWriter.CBOA_ROW, List.of(row("CUT_BLOCK_OPEN_ADMIN_ID", 900L)));
  }

  private XmlOpeningWork prepared(String action, XmlOpeningState[] out) {
    XmlOpeningWork w = work(definition("<rst:actionCode>" + action + "</rst:actionCode>"));
    w.openingId = ID;
    w.actionCode = action;
    XmlOpeningState s = state(w);
    OpeningTemp t = new OpeningTemp();
    t.openingId = ID;
    t.adminDistrictNo = XmlOpeningFixtures.DISTRICT;
    t.actionCode = action;
    t.submittedBy = XmlOpeningFixtures.SUBMITTER;
    t.resultsSubmissionId = XmlOpeningFixtures.SUBMISSION;
    t.spExemptInd = "N";
    t.spatialPresentInd = "N";
    t.revisionCount = 3;
    t.prevTreeSpp2Code = "FD";
    s.opening = t;
    out[0] = s;
    return w;
  }

  private void process(XmlOpeningWork w, XmlOpeningState s) {
    if (writer.preamble(w, s)) writer.processOpening(w, s, standardsRuns::incrementAndGet);
  }

  @Test
  void newOpeningRunsTheLegacySequence() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("I", s);
    s[0].geometry = GEOM;
    s[0].opening.spatialPresentInd = "Y";
    process(w, s[0]);

    assertThat(w.messages()).isEmpty();
    assertThat(standardsRuns).hasValue(1);
    assertThat(db.dml()).containsExactly(XmlOpeningWriter.INSERT_USER_DATA, XmlOpeningWriter.INSERT_OPENING,
        XmlOpeningWriter.INSERT_GEOMETRY, XmlOpeningWriter.INSERT_CBOA);
    InOrder o = inOrder(audit, db.jdbc, geo);
    ArgumentCaptor<AuditEventRequest> es = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(es.capture());
    o.verify(audit).stop();
    o.verify(db.jdbc).update(eq(XmlOpeningWriter.INSERT_OPENING), any(MapSqlParameterSource.class));
    o.verify(audit).recover(any());
    o.verify(db.jdbc).update(eq(XmlOpeningWriter.INSERT_GEOMETRY), any(MapSqlParameterSource.class));
    o.verify(geo).inserted(GeoTable.OPENING_GEOMETRY, ID);
    o.verify(audit).record(eq("CUT_BLOCK_OPEN_ADMIN"), eq("I"), isNull(), any());
    assertThat(es.getValue().actionCode()).isEqualTo("ES");
    assertThat(es.getValue().description()).isEqualTo("Opening ID 5000 created");
    assertThat(es.getValue().emailSentInd()).isEqualTo("Y");
    assertThat(es.getValue().xmlSubmissionId()).isEqualTo(XmlOpeningFixtures.SUBMISSION);
    assertThat(es.getValue().updateUserId()).isEqualTo(XmlOpeningFixtures.SUBMITTER);

    var insert = db.callsOf(XmlOpeningWriter.INSERT_OPENING).get(0).params();
    assertThat(insert).containsEntry("category", null).containsEntry("defaultMaxAccess", new BigDecimal("7"))
        .containsEntry("spp2", "FD").containsEntry("district", XmlOpeningFixtures.DISTRICT);
    assertThat(XmlOpeningWriter.INSERT_OPENING).contains("NVL(:category, 'FTML')", "NVL(:spp1, :spp2)",
        "NVL2(:spp1, :spp2, NULL)", "'APP'");
    var empty = db.callsOf(XmlOpeningWriter.INSERT_CBOA).get(0).params();
    assertThat(empty).containsEntry("cboaId", 900L).containsEntry("licence", null).containsEntry("area", null);
    var user = db.callsOf(XmlOpeningWriter.INSERT_USER_DATA).get(0).params();
    assertThat(user).containsEntry("id", XmlOpeningFixtures.SUBMISSION).containsEntry("client", "00012345")
        .containsEntry("org", XmlOpeningFixtures.DISTRICT).containsEntry("file", "file.xml");
  }

  @Test
  void theElectronicSubmissionRowIsInsertedOnce() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("I", s);
    db.objects.put(XmlOpeningWriter.USER_DATA_COUNT, 1);
    process(w, s[0]);
    assertThat(db.dml()).doesNotContain(XmlOpeningWriter.INSERT_USER_DATA);
  }

  @Test
  void aUserDataFailureSkipsStepSix() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("I", s);
    db.failures.put(XmlOpeningWriter.INSERT_USER_DATA, new DataIntegrityViolationException("x",
        new SQLException("ORA-00001: unique constraint (THE.RES_PK) violated", "23000", 1)));
    process(w, s[0]);
    assertThat(rendered(w)).containsExactly("An -1, ORA-00001: unique constraint (THE.RES_PK) violated error has"
        + " occurred in RESULTS_PROCESS_XML.PROCESS_USER_DATA procedure");
    assertThat(s[0].userDataFailed).isTrue();
    assertThat(db.dml()).doesNotContain(XmlOpeningWriter.INSERT_OPENING);
  }

  @Test
  void updateWritesSubmittedValuesWithTheAccumulatedRevision() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    s[0].opening.openingGrossArea = new BigDecimal("12.5");
    db.scalars.put(XmlOpeningWriter.OPENING_STATUS_INTO, List.of("APP"));
    db.rows.put(XmlOpeningWriter.CBOA_OF_OPENING_LOCK, List.of(row("CUT_BLOCK_OPEN_ADMIN_ID", 900L)));
    db.objects.put(XmlOpeningWriter.CBOA_COUNT_OF_OPENING, 1);
    process(w, s[0]);
    assertThat(w.messages()).isEmpty();
    assertThat(db.dml()).containsExactly(XmlOpeningWriter.INSERT_USER_DATA, XmlOpeningWriter.UPDATE_OPENING,
        XmlOpeningWriter.CBOA_GROSS_AREA);
    assertThat(db.callsOf(XmlOpeningWriter.UPDATE_OPENING).get(0).params()).containsEntry("rc", 3L);
    InOrder o = inOrder(audit, db.jdbc);
    o.verify(audit).startEvent(any());
    o.verify(db.jdbc).queryForList(eq(XmlOpeningWriter.OPENING_ROW_LOCK), any(MapSqlParameterSource.class));
    o.verify(db.jdbc).update(eq(XmlOpeningWriter.UPDATE_OPENING), any(MapSqlParameterSource.class));
    o.verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    o.verify(audit).record(eq("CUT_BLOCK_OPEN_ADMIN"), eq("U"), any(), any());
    verify(audit, never()).stop();
    assertThat(standardsRuns).hasValue(1);
    assertThat(XmlOpeningWriter.UPDATE_OPENING).contains("amendment_ind = 'Y'", "AND revision_count = :rc",
        "max_allow_permnt_access_pct = NVL(:maxAccess, max_allow_permnt_access_pct)");
  }

  @Test
  void aStaleOpeningIsRecordModifiedAndStandardsAreNotPosted() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    db.scalars.put(XmlOpeningWriter.OPENING_STATUS_INTO, List.of("APP"));
    db.updates.put(XmlOpeningWriter.UPDATE_OPENING, 0);
    process(w, s[0]);
    assertThat(rendered(w)).containsExactly("The record in table OPENING has been previously modified by another user.");
    assertThat(standardsRuns).hasValue(0);
  }

  @Test
  void aMissingOpeningRowIsNoRecordsFoundOnTheTempTable() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    process(w, s[0]);
    assertThat(rendered(w)).containsExactly("No Records Found on table RESULTS_ACCUMU_OPENING_TEMP in"
        + " RESULTS_PROCESS_XML.PROCESS_OPENING package/procedure");
  }

  @Test
  void prescriptionAmendmentOfAnApprovedOpeningCreatesTheEsfAmendment() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("A", s);
    db.scalars.put(XmlOpeningWriter.OPENING_STATUS_INTO, List.of("APP"));
    db.objects.put(XmlOpeningWriter.CBOA_COUNT_OF_OPENING, 1);
    when(amendments.createAmendment(ID, XmlOpeningFixtures.SUBMITTER, true)).thenReturn(4);
    process(w, s[0]);
    assertThat(w.messages()).isEmpty();
    assertThat(w.openingStatusOverride).isEqualTo("SUB");
    assertThat(w.openingUpdateInd).isTrue();
    InOrder o = inOrder(amendments, audit, db.jdbc);
    o.verify(amendments).createAmendment(ID, XmlOpeningFixtures.SUBMITTER, true);
    o.verify(audit).stop();
    o.verify(db.jdbc).update(eq(XmlOpeningWriter.AMENDMENT_SUBMITTED), any(MapSqlParameterSource.class));
    assertThat(db.callsOf(XmlOpeningWriter.AMENDMENT_SUBMITTED).get(0).params()).containsEntry("amd", 4);
  }

  @Test
  void prescriptionAmendmentOfAnAmendedOpeningUsesTheCurrentAmendment() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("A", s);
    db.scalars.put(XmlOpeningWriter.OPENING_STATUS_INTO, List.of("AMD"));
    db.objects.put(XmlOpeningWriter.CBOA_COUNT_OF_OPENING, 1);
    when(amendments.currentAmendmentNumber(ID)).thenReturn(2);
    process(w, s[0]);
    verify(amendments, never()).createAmendment(anyLong(), any(), eq(true));
    assertThat(db.callsOf(XmlOpeningWriter.AMENDMENT_SUBMITTED).get(0).params()).containsEntry("amd", 2);
  }

  @Test
  void spatialOnlyUpdatesOnlyTheGeometry() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    s[0].opening.prevTreeSpp2Code = null;
    s[0].opening.spatialPresentInd = "Y";
    s[0].geometry = GEOM;
    s[0].openingExists = true;
    db.scalars.put(XmlOpeningWriter.GEOMETRY_REVISION, List.of(2L));
    db.scalars.put(XmlOpeningWriter.GEOMETRY_CHANGES, List.of("Y"));
    process(w, s[0]);
    assertThat(w.messages()).isEmpty();
    assertThat(db.dml()).containsExactly(XmlOpeningWriter.INSERT_USER_DATA, XmlOpeningWriter.UPDATE_GEOMETRY);
    assertThat(db.callsOf(XmlOpeningWriter.UPDATE_GEOMETRY).get(0).params()).containsEntry("rc", 2L)
        .containsEntry("wkt", GEOM.wkt()).containsEntry("srid", 1000003005);
    verify(geo).updated(eq(GeoTable.OPENING_GEOMETRY), eq(ID), any(), any(), eq(true));
    assertThat(standardsRuns).hasValue(1);
    assertThat(XmlOpeningWriter.UPDATE_GEOMETRY).contains("feature_class_skey = 2409");
  }

  @Test
  void tenureClaimsTheFtaRow() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("I", s);
    s[0].tenures.add(new TenureTemp(ID, "A1", null, null, "B1", "Y", XmlOpeningFixtures.SUBMITTER, 1));
    db.scalars.put(XmlOpeningWriter.HAULING_MARKS, List.of("TM1", "TM2"));
    AtomicInteger openingCounts = new AtomicInteger();
    db.answers.put(XmlOpeningWriter.CBOA_COUNT_OF_OPENING, p -> openingCounts.getAndIncrement() == 0 ? 0 : 1);
    db.objects.put(XmlOpeningWriter.CBOA_COUNT_OF_TENURE, 1);
    db.rows.put(XmlOpeningWriter.CBOA_OF_TENURE_LOCK, List.of(row("CUT_BLOCK_OPEN_ADMIN_ID", 77L)));
    process(w, s[0]);
    assertThat(w.messages()).isEmpty();
    assertThat(db.dml()).containsExactly(XmlOpeningWriter.INSERT_USER_DATA, XmlOpeningWriter.INSERT_OPENING,
        XmlOpeningWriter.CLAIM_TENURE);
    assertThat(db.callsOf(XmlOpeningWriter.CLAIM_TENURE).get(0).params()).containsEntry("cp", " ")
        .containsEntry("mark", "TM2").containsEntry("prime", "Y").containsEntry("id", ID);
    verify(audit).record(eq("CUT_BLOCK_OPEN_ADMIN"), eq("U"), any(), any());
  }

  @Test
  void anUnknownDistrictSkipsTheOpeningSilently() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("I", s);
    db.objects.put(XmlOpeningWriter.ORG_UNIT_EXISTS, 0);
    process(w, s[0]);
    assertThat(w.messages()).isEmpty();
    verify(audit, never()).startEvent(any());
    assertThat(standardsRuns).hasValue(0);
  }

  @Test
  void nothingAccumulatedMeansOpeningIdZero() {
    XmlOpeningWork w = work("");
    w.openingId = 10L;
    XmlOpeningState s = state(w);
    assertThat(writer.preamble(w, s)).isFalse();
    assertThat(s.processOpeningId).isZero();
  }

  @Test
  void stepSixRollsUpEveryTenureThenRecalculatesTheMilestones() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    s[0].processOpeningId = ID;
    s[0].tenures.add(new TenureTemp(ID, "A1", " ", "TM", "B1", "N", XmlOpeningFixtures.SUBMITTER, 1));
    db.rows.put(XmlOpeningWriter.STEP_SIX_CBOA, List.of(
        row("CUT_BLOCK_OPEN_ADMIN_ID", 1L, "FOREST_FILE_ID", "A1", "CUT_BLOCK_ID", "B1", "RAW_CUTTING_PERMIT_ID", " ",
            "CUTTING_PERMIT_ID", " ", "TIMBER_MARK", "TM", "OPENING_PRIME_LICENCE_IND", "Y"),
        row("CUT_BLOCK_OPEN_ADMIN_ID", 2L, "FOREST_FILE_ID", "A2", "CUT_BLOCK_ID", "B2", "RAW_CUTTING_PERMIT_ID", " ",
            "CUTTING_PERMIT_ID", " ", "TIMBER_MARK", "TM", "OPENING_PRIME_LICENCE_IND", "N")));
    writer.cutBlocksAndMilestoneDates(w, s[0]);
    InOrder o = inOrder(cboa, milestones);
    o.verify(cboa).rollUpPrimeChange(eq(ID), eq(new CboaDao.CboaKey(1L, "A1", " ", "B1", "TM", null)), eq('Y'),
        eq('N'), any());
    o.verify(cboa).rollUpPrimeChange(eq(ID), eq(new CboaDao.CboaKey(2L, "A2", " ", "B2", "TM", null)), eq('N'),
        eq('N'), any());
    o.verify(milestones).updateOpeningMilestones(eq(ID), any());
    assertThat(w.openingUpdateInd).isTrue();
    assertThat(s[0].stepSixError).isNull();
  }

  @Test
  void aMilestoneErrorIsReportedAndBlocksTheTouch() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    s[0].processOpeningId = ID;
    doThrow(new BusinessRuleException(RevisionCheck.modified("RESULTS_MILESTONES", "UPDATE_SU_MILESTONE",
        "STOCKING_MILESTONE"))).when(milestones).updateOpeningMilestones(anyLong(), any());
    writer.cutBlocksAndMilestoneDates(w, s[0]);
    assertThat(rendered(w)).containsExactly("key results.web.usr.database.record.modified:RESULTS_MILESTONES,"
        + "UPDATE_SU_MILESTONE,STOCKING_MILESTONE Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.");
    writer.finish(w, s[0]);
    assertThat(db.dml()).doesNotContain(XmlOpeningWriter.TOUCH_OPENING);
  }

  @Test
  void aCboaErrorDoesNotStopTheMilestones() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    s[0].processOpeningId = ID;
    db.rows.put(XmlOpeningWriter.STEP_SIX_CBOA, List.of(row("CUT_BLOCK_OPEN_ADMIN_ID", 1L, "FOREST_FILE_ID", "A1",
        "CUT_BLOCK_ID", "B1", "RAW_CUTTING_PERMIT_ID", " ", "CUTTING_PERMIT_ID", " ", "TIMBER_MARK", "TM",
        "OPENING_PRIME_LICENCE_IND", "Y")));
    doThrow(new org.springframework.dao.IncorrectResultSizeDataAccessException(1, 2)).when(cboa)
        .rollUpPrimeChange(anyLong(), any(), anyChar(), anyChar(), any());
    writer.cutBlocksAndMilestoneDates(w, s[0]);
    assertThat(rendered(w)).containsExactly("key results.web.usr.database.record.toomany:RESULTS_CUT_BLOCK_OPEN_ADMIN,"
        + "MAINLINE,CUT_BLOCK_OPEN_ADMIN,-1422 Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.");
    verify(milestones).updateOpeningMilestones(eq(ID), any());
    assertThat(s[0].stepSixError).isNull();
  }

  @Test
  void finishTouchesTheOpeningWithTheSubStatusAndStopsAuditing() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("A", s);
    s[0].processOpeningId = ID;
    w.openingUpdateInd = true;
    w.openingStatusOverride = "SUB";
    writer.finish(w, s[0]);
    assertThat(db.callsOf(XmlOpeningWriter.TOUCH_OPENING).get(0).params()).containsEntry("status", "SUB")
        .containsEntry("user", XmlOpeningFixtures.SUBMITTER).containsEntry("id", ID);
    verify(audit).record(eq("OPENING"), eq("U"), any(), any());
    verify(audit).stop();
    assertThat(w.messages()).isEmpty();
  }

  @Test
  void emptySubmissionIs316() {
    XmlOpeningWork w = work("");
    XmlOpeningState s = state(w);
    writer.finish(w, s);
    assertThat(rendered(w)).containsExactly("316: Action code is required");
    assertThat(db.dml()).isEmpty();
  }

  @Test
  void t1ValidationOnlyWithContentDoesNotReport316() {
    XmlOpeningWork w = work("<rst:openingItem><rst:MilestoneDeclaration/></rst:openingItem>", true);
    XmlOpeningState s = state(w);
    s.processOpeningId = 10L;
    w.processedMilestone = true;
    writer.finish(w, s);
    assertThat(w.messages()).isEmpty();
  }

  @Test
  void anAbortedRunSkipsTouchAnd316() {
    XmlOpeningWork w = work("");
    XmlOpeningState s = state(w);
    s.aborted = true;
    writer.finish(w, s);
    assertThat(w.messages()).isEmpty();
    verify(audit).stop();
  }

  @Test
  void amalgamationInsertsTheRecordsAndMovesEveryOpeningToAmg() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("O", s);
    s[0].processOpeningId = ID;
    s[0].amalgs.add(new XmlOpeningState.AmalgTemp(30L, "F", " ", "B", "Y", XmlOpeningFixtures.SUBMITTER, 1L));
    s[0].amalgs.add(new XmlOpeningState.AmalgTemp(31L, "G", " ", "C", "N", XmlOpeningFixtures.SUBMITTER, 1L));
    db.objects.put(XmlOpeningWriter.NEXT_AMALGAMATION_ID, 70L);
    writer.processAmalgamation(w, s[0]);
    assertThat(db.dml()).containsExactly(XmlOpeningWriter.INSERT_AMALGAMATION,
        XmlOpeningWriter.INSERT_AMALGAMATED_OPENING, XmlOpeningWriter.INSERT_AMALGAMATED_OPENING,
        XmlOpeningWriter.SOURCE_TO_AMG, XmlOpeningWriter.SOURCE_TO_AMG, XmlOpeningWriter.NEW_TO_AMG);
    assertThat(db.callsOf(XmlOpeningWriter.INSERT_AMALGAMATED_OPENING)).extracting(c -> c.params().get("oaId"))
        .containsOnly(70L);
    assertThat(db.callsOf(XmlOpeningWriter.INSERT_AMALGAMATION).get(0).params()).containsEntry("id", ID);
  }

  @Test
  void amalgamationIsOnlyForActionO() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("I", s);
    s[0].processOpeningId = ID;
    writer.processAmalgamation(w, s[0]);
    assertThat(db.calls).isEmpty();
  }

  @Test
  void derivedGeometryFromForestCover() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    s[0].processOpeningId = ID;
    db.rows.put(XmlOpeningWriter.FC_GEOMETRY_FACTS, List.of(row("N", 3, "OBSERVED", null)));
    db.objects.put(XmlOpeningWriter.OPENING_GEOMETRY_PRESENT, 0);
    writer.deriveOpeningGeometry(w, s[0]);
    assertThat(db.dml()).containsExactly(XmlOpeningWriter.INSERT_DERIVED_GEOMETRY);
    verify(geo).inserted(GeoTable.OPENING_GEOMETRY, ID);
    assertThat(XmlOpeningWriter.INSERT_DERIVED_GEOMETRY).contains("SDO_AGGR_UNION", "REMOVE_INNER_RINGS", "< 50");
  }

  @Test
  void derivedGeometryIsSkippedWithSubmittedOrExistingGeometry() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    s[0].processOpeningId = ID;
    db.rows.put(XmlOpeningWriter.FC_GEOMETRY_FACTS, List.of(row("N", 3, "OBSERVED", null)));
    db.objects.put(XmlOpeningWriter.OPENING_GEOMETRY_PRESENT, 1);
    writer.deriveOpeningGeometry(w, s[0]);
    db.objects.put(XmlOpeningWriter.OPENING_GEOMETRY_PRESENT, 0);
    s[0].opening.spatialPresentInd = "Y";
    writer.deriveOpeningGeometry(w, s[0]);
    assertThat(db.dml()).isEmpty();
  }

  @Test
  void invalidForestCoverGeometryAbortsTheRun() {
    XmlOpeningState[] s = new XmlOpeningState[1];
    XmlOpeningWork w = prepared("U", s);
    s[0].processOpeningId = ID;
    db.rows.put(XmlOpeningWriter.FC_GEOMETRY_FACTS, List.of(row("N", 3, "OBSERVED", null)));
    db.objects.put(XmlOpeningWriter.OPENING_GEOMETRY_PRESENT, 0);
    db.objects.put(XmlOpeningWriter.INVALID_FC_GEOMETRIES, 1);
    writer.deriveOpeningGeometry(w, s[0]);
    assertThat(rendered(w)).containsExactly("An -20100, ORA-20100: GENERATE_OPENING : Invalid Geometry(s) error has"
        + " occurred in RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION package/procedure");
    assertThat(s[0].aborted).isTrue();
  }
}
