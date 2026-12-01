package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.SUBMITTER;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.layer;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.rationale;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.spatial;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.spp;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.su;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.with;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311ArchiveDao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311Dao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311LayerDao;
import ca.bc.gov.nrs.results.api.opening.stocking.edit.Su311MilestoneDao;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.AmdSuValues;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.ExistingSuRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.RegimeOffsets;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;

/** RESULTS_PROCESS_XML.process_standards (C.5): statement order and the submission-type branches. */
class XmlStandardsProcessorTest {

  private final XmlStandardsDao dao = mock(XmlStandardsDao.class);
  private final XmlStandardsRules rules = mock(XmlStandardsRules.class);
  private final Su311Dao su311 = mock(Su311Dao.class);
  private final Su311LayerDao layers = mock(Su311LayerDao.class);
  private final Su311MilestoneDao milestones = mock(Su311MilestoneDao.class);
  private final Su311ArchiveDao archive = mock(Su311ArchiveDao.class);
  private final AuditService audit = mock(AuditService.class);
  private final XmlStandardsProcessor processor =
      new XmlStandardsProcessor(dao, rules, su311, layers, milestones, archive, audit);
  private final XmlStandardsState s = new XmlStandardsState();

  @BeforeEach
  void setUp() {
    when(dao.regimeOffsets(any())).thenReturn(RegimeOffsets.NONE);
  }

  private XmlOpeningWork run(String action, String trueAction) {
    when(rules.trueActionCode(any(), eq(action), any())).thenReturn(trueAction);
    XmlOpeningWork w = work(definition(action, ""), action);
    processor.process(w, s);
    return w;
  }

  private void existing(long id, Long regime) {
    when(dao.liveSuExists(id)).thenReturn(true);
    when(dao.suRegime(id, false)).thenReturn(Optional.of(Optional.ofNullable(regime)));
  }

  private String event() {
    ArgumentCaptor<AuditEventRequest> r = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(r.capture());
    return r.getValue().actionCode() + "|" + r.getValue().description() + "|" + r.getValue().xmlSubmissionId() + "|"
        + r.getValue().emailSentInd() + "|" + r.getValue().amendmentNumber() + "|" + r.getValue().openingStatus();
  }

  @Test
  void newOpeningInsertsTheSuAndItsDefaults() {
    SuRow a = spatial(su(1L, "A"));
    s.sus.add(a);
    XmlOpeningWork w = run("I", "I");
    assertThat(w.messages()).isEmpty();
    InOrder o = inOrder(dao, milestones, audit, layers, archive);
    o.verify(dao).insertSsu(any(), eq(SUBMITTER));
    o.verify(milestones).createMilestones(eq(OPENING), eq(1L), eq(null), any(UserContext.class));
    o.verify(audit).auditRegimeChange(OPENING, null, null, "ES", 77L, "Y", SUBMITTER, false);
    o.verify(audit).stop();
    o.verify(dao).insertEcology(a, false, SUBMITTER);
    o.verify(dao).deleteLayersNotSubmitted(1L, List.of(), false);
    o.verify(dao).removeAllLayers(1L, false);
    o.verify(layers).createNoRegime(eq(OPENING), eq(1L), any(UserContext.class));
    o.verify(dao).upsertGeometry(a, false, SUBMITTER);
    o.verify(audit).stop();
    o.verify(archive).archive(OPENING, "ES", null, 77L, SUBMITTER);
    verify(audit, never()).startEvent(any());
  }

  @Test
  void submittedObligationCreatesThoseMilestones() {
    s.sus.add(with(su(1L, "A"), null, BigDecimal.ONE, BigDecimal.ONE, "Y", 3, 12, 20));
    run("I", "I");
    InOrder o = inOrder(dao);
    o.verify(dao).insertMilestone(OPENING, 1L, "PH", null, null, SUBMITTER);
    o.verify(dao).insertMilestone(OPENING, 1L, "RG", null, 3, SUBMITTER);
    o.verify(dao).insertMilestone(OPENING, 1L, "FG", 12, 20, SUBMITTER);
    verify(milestones, never()).createMilestones(anyLong(), anyLong(), any(), any());
  }

  @Test
  void correctionReplacesEverything() {
    SuRow a = with(su(1L, "A"), 100L, new BigDecimal("8"), null, "N", null, 5, 9);
    s.sus.add(a);
    s.layers.add(layer(1L, "A", "I", 9L));
    s.species.add(spp(1L, "A", "I", 9L, "FDC", "Y", "1"));
    s.species.add(spp(1L, "A", "I", 9L, "CW", "Y", "1"));
    existing(1L, 90L);
    when(dao.hasMilestone(1L, "RG")).thenReturn(true);
    when(dao.layerExists(9L, false)).thenReturn(true);
    when(dao.speciesExists(9L, "CW", false)).thenReturn(true);
    when(dao.existingSus(OPENING)).thenReturn(List.of(new ExistingSuRow(1L, "A", 90L, null, 1L),
        new ExistingSuRow(2L, "B", 90L, null, 4L)));
    when(dao.ecologyRevision(2L)).thenReturn(3L);
    XmlOpeningWork w = run("U", "C");
    assertThat(w.messages()).isEmpty();
    assertThat(event()).isEqualTo("COR|Stocking information modified.|77|Y|null|null");
    InOrder o = inOrder(dao, milestones, su311, audit, archive);
    o.verify(dao).unlinkForestCover(2L, OPENING);
    o.verify(dao).removeAllLayers(2L, false);
    o.verify(milestones).removeSu(2L);
    o.verify(su311).removeSu(2L, 4L, 3L);
    o.verify(audit).startEvent(any());
    // A correction keeps variance_ind; regime, net area and soil always set (soil default from the regime).
    o.verify(dao).updateSsu(1L, 1L, "A", true, 100L, true, new BigDecimal("8"), null, null, SUBMITTER);
    o.verify(milestones).updateSuMilestones(eq(OPENING), eq(1L), eq("N"), eq("Y"), eq(null), eq(null), eq(null),
        eq(5), eq(9), any(UserContext.class));
    o.verify(audit).auditRegimeChange(OPENING, 100L, 90L, "ES", 77L, "Y", SUBMITTER, false);
    o.verify(dao).updateEcology(a, false, SUBMITTER);
    o.verify(dao).deleteLayersNotSubmitted(1L, List.of("I"), false);
    o.verify(dao).updateLayer(s.layers.get(0), false, SUBMITTER);
    o.verify(dao).deleteSpeciesNotSubmitted(9L, "Y", List.of("FDC", "CW"), false);
    o.verify(dao).deleteSpeciesNotSubmitted(9L, "N", List.of(), false);
    o.verify(dao).insertSpecies(s.species.get(0), 9L, 1, false, SUBMITTER);
    o.verify(dao).updateSpecies(s.species.get(1), 9L, 2, false, SUBMITTER);
    o.verify(archive).archive(OPENING, "COR", null, 77L, SUBMITTER);
  }

  @Test
  void freeGrowingAnywhereBlocksDeletion319() {
    s.sus.add(su(1L, "A"));
    when(dao.existingSus(OPENING)).thenReturn(List.of(new ExistingSuRow(2L, "B", null, null, 1L)));
    when(dao.anyFgDeclared(2L, false)).thenReturn(true);
    XmlOpeningWork w = run("I", "I");
    assertThat(texts(w.messages())).containsExactly("319|Cannot delete SUs that have FG declared.");
    verify(su311, never()).removeSu(anyLong(), anyLong(), any());
    verify(dao).insertSsu(any(), any());
  }

  @Test
  void sitePlanUpdateIsUpdAuditedVariation() {
    SuRow a = su(1L, "A");
    s.sus.add(a);
    existing(1L, 100L);
    when(rules.isSitePlan(OPENING)).thenReturn(true);
    XmlOpeningWork w = run("U", "V");
    assertThat(w.messages()).isEmpty();
    assertThat(event()).startsWith("UPD|");
    verify(dao, never()).existingSus(anyLong());
    verify(dao).updateSsu(1L, 1L, "A", true, null, true, new BigDecimal("10"), new BigDecimal("5"), "Y", SUBMITTER);
    verify(dao).deleteLayersNotSubmitted(1L, List.of(), false);
    verify(archive).archive(OPENING, "UPD", null, 77L, SUBMITTER);
  }

  @Test
  void minorAmendmentKeepsSoilRegimeMilestonesAndLayers() {
    SuRow a = with(su(1L, "A"), 300L, null, new BigDecimal("9"), null, null, null, null);
    s.sus.add(a);
    existing(1L, 100L);
    when(dao.liveMaxSoil(1L)).thenReturn(new BigDecimal("6"));
    XmlOpeningWork w = run("M", "M");
    assertThat(w.messages()).isEmpty();
    assertThat(event()).startsWith("MIN|");
    verify(dao).updateSsu(1L, 1L, "A", false, 300L, false, null, new BigDecimal("6"), "Y", SUBMITTER);
    verify(milestones, never()).updateSuMilestones(anyLong(), anyLong(), any(), any(), any(), any(), any(), any(),
        any(), any());
    verify(audit, never()).auditRegimeChange(anyLong(), any(), any(), any(), any(), any(), any(), anyBoolean());
    verify(dao, never()).deleteLayersNotSubmitted(anyLong(), any(), anyBoolean());
    verify(dao).updateEcology(a, false, SUBMITTER);
  }

  @Test
  void minorAmendmentToAnFrpa197RegimeIs197() {
    SuRow a = with(su(1L, "A"), 300L, null, new BigDecimal("9"), null, null, null, null);
    s.sus.add(a);
    existing(1L, 100L);
    when(su311.isElection197(new BigDecimal("300"))).thenReturn(true);
    run("M", "M");
    assertThat(event()).startsWith("197|");
    verify(dao).updateSsu(1L, 1L, "A", true, 300L, false, null, null, "Y", SUBMITTER);
    verify(milestones).updateSuMilestones(anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any(),
        any());
    verify(dao).deleteLayersNotSubmitted(1L, List.of(), false);
    verify(archive).archive(OPENING, "197", null, 77L, SUBMITTER);
  }

  @Test
  void updateOnlyOnASilvPrescriptionIsMinor() {
    s.sus.add(su(1L, "A"));
    existing(1L, null);
    when(rules.intentionIsUpdateOnly(any(), any())).thenReturn(true);
    run("U", "M");
    assertThat(event()).startsWith("MIN|");
    verify(dao, never()).existingSus(anyLong());
  }

  @Test
  void sitePlanAmendmentCreatesTheAmendmentHistory() {
    s.sus.add(su(1L, "A"));
    existing(1L, 100L);
    when(rules.isSitePlanAmendment(OPENING, "A")).thenReturn(true);
    when(archive.createAmendmentHistory(OPENING, SUBMITTER)).thenReturn(4);
    run("A", "A");
    assertThat(event()).isEqualTo("SPA|Stocking information modified.|77|Y|4|null");
    verify(archive).archive(OPENING, "SPA", 4, 77L, SUBMITTER);
  }

  @Test
  void prescriptionAmendmentWritesTheAmdTablesOnly() {
    SuRow a = spatial(with(su(1L, "A"), null, new BigDecimal("8"), null, "Y", 3, null, 18));
    s.sus.add(a);
    s.layers.add(layer(1L, "A", "I", 9L));
    when(rules.isPrescriptionAmendment(eq(OPENING), eq("A"))).thenReturn(true);
    when(dao.amendmentNumber(OPENING)).thenReturn(2);
    when(dao.amdSuExists(1L)).thenReturn(true);
    when(dao.regimeOffsets(any())).thenReturn(new RegimeOffsets("N", 1, 2, 3, 4, 5));
    when(dao.existingAmdSus(OPENING)).thenReturn(List.of(new ExistingSuRow(5L, "Z", null, null, 2L)));
    XmlOpeningWork w = run("A", "A");
    assertThat(w.messages()).isEmpty();
    assertThat(event()).isEqualTo("AMD|Stocking information modified.|77|Y|2|AMD");
    InOrder o = inOrder(dao);
    o.verify(dao).deleteAmdSu(5L, 2L);
    o.verify(dao).updateSsuAmd(a, new AmdSuValues(null, null, new BigDecimal("8"), 2, 18, 4, 5, 3, "Y", null),
        SUBMITTER);
    o.verify(dao).updateEcology(a, true, SUBMITTER);
    o.verify(dao).upsertGeometry(a, true, SUBMITTER);
    o.verify(dao).deleteLayersNotSubmitted(1L, List.of("I"), true);
    o.verify(dao).insertLayer(s.layers.get(0), true, SUBMITTER);
    verify(dao, never()).insertSsu(any(), any());
    verify(dao, never()).updateSsu(anyLong(), anyLong(), any(), anyBoolean(), any(), anyBoolean(), any(), any(),
        any(), any());
    verify(archive, never()).archive(anyLong(), any(), any(), any(), any());
  }

  @Test
  void newAmendmentSuWithoutLayersGetsTheRegimeLayers() {
    SuRow a = rationale(with(su(1L, "A"), 100L, BigDecimal.ONE, null, null, null, null, null), "  why  ");
    s.sus.add(a);
    when(rules.isPrescriptionAmendment(eq(OPENING), eq("A"))).thenReturn(true);
    run("A", "A");
    InOrder o = inOrder(dao);
    o.verify(dao).insertSsuAmd(a, new AmdSuValues(100L, null, BigDecimal.ONE, null, null, null, null, null, "N",
        "why"), SUBMITTER);
    o.verify(dao).insertEcology(a, true, SUBMITTER);
    o.verify(dao).removeAllLayers(1L, true);
    o.verify(dao).createAmdLayersForRegime(OPENING, 1L, 100L, SUBMITTER);
  }

  @Test
  void spatialOnlyWritesOnlyTheGeometry() {
    SuRow a = spatial(su(1L, "A"));
    s.sus.add(a);
    existing(1L, null);
    when(rules.standardSpatialOnly(any(), any())).thenReturn(true);
    run("U", "M");
    verify(dao, never()).updateSsu(anyLong(), anyLong(), any(), anyBoolean(), any(), anyBoolean(), any(), any(),
        any(), any());
    verify(dao, never()).existingSus(anyLong());
    verify(dao).upsertGeometry(a, false, SUBMITTER);
  }

  @Test
  void rationaleIsAddedAndOver2000Is303() {
    s.sus.add(rationale(su(1L, "A"), "keep"));
    run("I", "I");
    verify(su311).upsertRationale(eq(1L), eq("keep"), eq(null), any(UserContext.class));

    XmlStandardsState big = new XmlStandardsState();
    big.sus.add(rationale(su(2L, "B"), "x".repeat(2001)));
    XmlOpeningWork w = work(definition("I", ""), "I");
    processor.process(w, big);
    assertThat(texts(w.messages())).containsExactly("303|");
  }

  @Test
  void staleRowIsRecordModified() {
    s.sus.add(su(1L, "A"));
    existing(1L, null);
    doThrow(new XmlStandardsModifiedException("STOCKING_STANDARD_UNIT")).when(dao).updateSsu(anyLong(), anyLong(),
        any(), anyBoolean(), any(), anyBoolean(), any(), any(), any(), any());
    XmlOpeningWork w = run("U", "C");
    assertThat(texts(w.messages())).containsExactly(
        "The record in table STOCKING_STANDARD_UNIT has been previously modified by another user.");
    verify(archive, never()).archive(anyLong(), any(), any(), any(), any());
  }

  @Test
  void databaseErrorIsTheOthersHandlerText() {
    s.sus.add(su(1L, "A"));
    doThrow(new DuplicateKeyException("dup", new SQLException("ORA-00001: unique constraint (THE.SSU_PK) violated",
        "23000", 1))).when(dao).insertSsu(any(), anyString());
    XmlOpeningWork w = run("I", "I");
    assertThat(texts(w.messages())).containsExactly("An -1, ORA-00001: unique constraint (THE.SSU_PK) violated error"
        + " has occurred in RESULTS_PROCESS_XML.PROCESS_STANDARDS package/procedure");
    verify(dao, never()).insertEcology(any(), anyBoolean(), any());
  }

  @Test
  void speciesOrderRestartsPerList() {
    s.sus.add(su(1L, "A"));
    s.layers.add(layer(1L, "A", "2", 8L));
    s.layers.add(layer(1L, "A", "1", 9L));
    s.species.add(spp(1L, "A", "1", 9L, "FDC", "N", "1"));
    s.species.add(spp(1L, "A", "1", 9L, "CW", "N", "1"));
    run("I", "I");
    InOrder o = inOrder(dao);
    o.verify(dao).insertLayer(s.layers.get(1), false, SUBMITTER);
    o.verify(dao).insertSpecies(s.species.get(0), 9L, 1, false, SUBMITTER);
    o.verify(dao).insertSpecies(s.species.get(1), 9L, 2, false, SUBMITTER);
    o.verify(dao).insertLayer(s.layers.get(0), false, SUBMITTER);
    verify(layers, never()).createNoRegime(anyLong(), anyLong(), any());
    verify(dao, never()).updateSpecies(any(), anyLong(), anyInt(), anyBoolean(), any());
  }
}
