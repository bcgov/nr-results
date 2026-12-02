package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.OpeningRow;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.Regime;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.SuValues;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.CopyLayersRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.DiscardRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.LayerRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.RationaleSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SpeciesSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SuDeleteRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.SuSaveRequest;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.WriteResult;
import ca.bc.gov.nrs.results.api.opening.stocking.view.ApprovedSu;
import ca.bc.gov.nrs.results.api.opening.stocking.view.ApprovedSuReader;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** RESULTS_312_SS_AMEND_RQST / _SUB_LAYERS_AMD / _SUB_SPECIES_AMD / COPY 'RESULTS312' actions (V9.00805-807, 856). */
class Amd312ServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final long OPENING = 42L;
  private static final long SSU = 7L;
  private static final TombstoneKeyCheck KC =
      new TombstoneKeyCheck(OPENING, TombstoneKeys.ofOpeningId(OPENING), TombstoneKeys.ofOpeningId(OPENING));
  private static final BecFields BEC = new BecFields("IDF", "dk", "", "", "", "", "");

  private Amd312Dao dao;
  private ApprovedSuReader approved;
  private Amd312StandardEdits edits;
  private OpeningWriteSupport writes;
  private AuditService audit;
  private TombstoneService tombstones;
  private ExhibitASpatial exhibitA;
  private Amd312Service s;

  @BeforeEach
  void setUp() {
    dao = mock(Amd312Dao.class);
    approved = mock(ApprovedSuReader.class);
    edits = mock(Amd312StandardEdits.class);
    writes = mock(OpeningWriteSupport.class);
    audit = mock(AuditService.class);
    tombstones = mock(TombstoneService.class);
    exhibitA = mock(ExhibitASpatial.class);
    s = new Amd312Service(dao, approved, edits, writes, audit, tombstones, exhibitA);
    status("AMD");
    when(dao.amendmentNumber(OPENING)).thenReturn(3);
    when(dao.milestones(anyLong())).thenReturn(List.of());
    when(dao.validateBgc(any())).thenAnswer(i -> i.getArgument(0));
    when(dao.opening(OPENING)).thenReturn(new OpeningRow("AMD", 5L, "FTML", LocalDate.of(2010, 1, 1)));
    when(edits.edit(anyLong(), any(), any(), any(), any(), any(), any(), any()))
        .thenAnswer(i -> new Amd312StandardEdits.Result(List.of(), i.getArgument(4)));
    Tombstone t = new Tombstone(new TombstoneKeys("1817", "00012345", "00", "", "", "", "", "42", "", "", "", "", ""),
        "AMD", "", "", "", "", "", "", "", "FTML", 5L, true, true);
    when(tombstones.get(eq(OPENING), any())).thenReturn(t);
    when(dao.insertSu(any(), any())).thenReturn(99L);
    when(dao.insertLayer(any(), anyLong(), anyLong(), any(), any(), any())).thenReturn(500L);
  }

  private void status(String st) {
    when(writes.begin(eq(OPENING), any(), eq(USER))).thenReturn(new OpeningWriteContext(OPENING, st, 5L, USER));
  }

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  private AuditEventRequest event() {
    ArgumentCaptor<AuditEventRequest> c = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(c.capture());
    return c.getValue();
  }

  private static Map<String, Object> suRow(Long regime, String ind) {
    Map<String, Object> m = new HashMap<>();
    m.put("STOCKING_STANDARD_UNIT_ID", new BigDecimal(SSU));
    m.put("STANDARDS_UNIT_ID", "A");
    m.put("STANDARDS_REGIME_ID", regime == null ? null : new BigDecimal(regime));
    m.put("REGEN_OBLIGATION_IND", ind);
    m.put("REGEN_DELAY_OFFSET_YRS", new BigDecimal(3));
    m.put("FREE_GROWING_EARLY_OFFSET_YRS", new BigDecimal(5));
    m.put("FREE_GROWING_LATE_OFFSET_YRS", new BigDecimal(15));
    m.put("NO_REGEN_EARLY_OFFSET_YRS", new BigDecimal(1));
    m.put("NO_REGEN_LATE_OFFSET_YRS", new BigDecimal(2));
    m.put("AMENDMENT_RATIONALE_COMMENT", "Because.");
    return m;
  }

  private static SuSaveRequest save(Long ssu, String regime) {
    return new SuSaveRequest(KC, ssu, ssu == null ? null : 2L, null, ssu == null ? null : 4L, 5L, "a", "10.0", "",
        regime, "Y", "3", "5", "15", "", "", BEC);
  }

  // ── gate ──

  @Test
  void noAmendmentNumberIsStatusChangedBeforeAnything() {
    when(dao.amendmentNumber(OPENING)).thenReturn(null);
    assertThatThrownBy(() -> s.saveSu(OPENING, save(SSU, ""), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.opening.status.changed"));
    assertThatThrownBy(() -> s.get(OPENING, null, null, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.opening.status.changed"));
    verify(audit, never()).startEvent(any());
  }

  // ── Save_Su ──

  @Test
  void addingAnSuWithoutRegimeInsertsTheAmdRowsAndABlankSingleLayer() {
    WriteResult r = s.saveSu(OPENING, save(null, ""), USER);

    AuditEventRequest ev = event();
    assertThat(ev.actionCode()).isEqualTo("AMD");
    assertThat(ev.description()).isEqualTo("Stocking information added.");
    assertThat(ev.amendmentNumber()).isEqualTo(3);
    assertThat(ev.openingStatus()).isEqualTo("AMD");
    ArgumentCaptor<SuValues> v = ArgumentCaptor.forClass(SuValues.class);
    InOrder o = inOrder(dao, writes);
    o.verify(dao).insertSu(v.capture(), eq(USER));
    o.verify(dao).insertEcology(isNull(), eq(OPENING), eq(99L), eq(BEC), eq(USER));
    o.verify(dao).insertLayer(isNull(), eq(OPENING), eq(99L), eq("I"), any(), eq(USER));
    o.verify(writes).touchOpening(OPENING, 5L, "AMD", USER);
    // forceFormats: SU upper-cased, max soil disturbance 5 on a new SU; variance N on add.
    assertThat(v.getValue().standardsUnitId()).isEqualTo("A");
    assertThat(v.getValue().maxAllowSoilDistPct()).isEqualByComparingTo("5");
    assertThat(v.getValue().varianceInd()).isEqualTo("N");
    assertThat(v.getValue().regenObligationInd()).isEqualTo("Y");
    verify(dao, never()).deleteLayersOfSu(anyLong());
    assertThat(r.stockingStandardUnitId()).isEqualTo(99L);
    assertThat(r.regimeChanged()).isFalse();
  }

  private void woodlot() {
    Tombstone t = new Tombstone(new TombstoneKeys("1817", "00012345", "00", "", "", "", "", "42", "", "", "", "", ""),
        "AMD", "", "", "", "", "", "", "", "FTWL", 5L, true, true);
    when(tombstones.get(eq(OPENING), any())).thenReturn(t);
  }

  private static SuSaveRequest withExhibitA(SuSaveRequest r) {
    return new SuSaveRequest(r.keyCheck(), r.stockingStandardUnitId(), r.revisionCountSsua(), r.stockingEcologyId(),
        r.revisionCountSe(), r.openingRevisionCount(), r.standardsUnitId(), r.netArea(), r.maxAllowSoilDistPct(),
        r.standardsRegimeId(), r.regenObligationInd(), r.regenDelayOffsetYrs(), r.freeGrowEarlyOffsetYrs(),
        r.freeGrowLateOffsetYrs(), r.noRegenEarlyOffsetYrs(), r.noRegenLateOffsetYrs(), r.bec(), "Y");
  }

  @Test
  void exhibitASpatialOnAWoodlotAddCopiesTheAmendmentGeometryAfterTheSsuAmdInsert() {
    woodlot();
    WriteResult r = s.saveSu(OPENING, withExhibitA(save(null, "")), USER);
    InOrder o = inOrder(dao, exhibitA);
    o.verify(dao).insertSu(any(), eq(USER));
    o.verify(exhibitA).createSsuAmendGeometry(OPENING, 99L, "IDIR\\JSMITH");
    o.verify(dao).insertEcology(isNull(), eq(OPENING), eq(99L), eq(BEC), eq(USER));
    assertThat(r.exhibitARequested()).isTrue();
  }

  @Test
  void exhibitASpatialOnAWoodlotChangeCopiesTheAmendmentGeometryAfterTheSsuAmdUpdate() {
    woodlot();
    when(dao.readSu(SSU)).thenReturn(suRow(null, "Y"));
    s.saveSu(OPENING, withExhibitA(save(SSU, "")), USER);
    InOrder o = inOrder(dao, exhibitA);
    o.verify(dao).updateSu(eq(SSU), eq(2L), any(), eq(USER));
    o.verify(exhibitA).createSsuAmendGeometry(OPENING, SSU, "IDIR\\JSMITH");
    o.verify(dao).updateEcology(eq(SSU), any(), any(), eq(USER));
  }

  @Test
  void exhibitASpatialIsIgnoredOutsideAWoodlot() {
    WriteResult r = s.saveSu(OPENING, withExhibitA(save(null, "")), USER);
    verify(exhibitA, never()).createSsuAmendGeometry(anyLong(), anyLong(), any());
    assertThat(r.exhibitARequested()).isFalse();
  }

  @Test
  void changingTheRegimeCopiesItsValuesAuditsTheChangeAndRecreatesTheLayers() {
    when(dao.readSu(SSU)).thenReturn(suRow(100L, "Y"));
    when(dao.regime(200L)).thenReturn(new Regime(200L, "R", "APP", null, null, "Y", new BigDecimal(4),
        new BigDecimal(11), new BigDecimal(20), null, null, "", 0));
    // RG declared: the live regen delay is kept (alert 115715).
    when(dao.milestones(SSU)).thenReturn(List.of(
        new Amd312Milestones.Row("RG", null, new BigDecimal(2), "Y", LocalDate.of(2015, 1, 1), "IDIR\\X")));
    when(dao.regimeLayers(200L)).thenReturn(List.of());

    WriteResult r = s.saveSu(OPENING, save(SSU, "200"), USER);

    assertThat(event().description()).isEqualTo("Stocking information modified.");
    ArgumentCaptor<SuValues> v = ArgumentCaptor.forClass(SuValues.class);
    InOrder o = inOrder(dao, audit, writes);
    o.verify(dao).updateSu(eq(SSU), eq(2L), v.capture(), eq(USER));
    o.verify(audit).auditRegimeChange(OPENING, 200L, 100L, "AMD", null, "N", "IDIR\\JSMITH", false);
    o.verify(dao).updateEcology(SSU, 4L, BEC, USER);
    o.verify(dao).deleteLayersOfSu(SSU);
    o.verify(dao).regimeLayers(200L);
    o.verify(writes).touchOpening(OPENING, 5L, "AMD", USER);
    assertThat(v.getValue().freeGrowEarlyOffsetYrs()).isEqualByComparingTo("11");
    assertThat(v.getValue().regenDelayOffsetYrs()).isEqualByComparingTo("2");
    assertThat(v.getValue().varianceInd()).isEqualTo("Y");
    assertThat(v.getValue().amendmentRationaleComment()).isEqualTo("Because.");
    assertThat(r.regimeChanged()).isTrue();
  }

  @Test
  void editStandardErrorsStopBeforeAnyWrite() {
    when(dao.readSu(SSU)).thenReturn(suRow(null, "Y"));
    when(edits.edit(anyLong(), any(), any(), any(), any(), any(), any(), any())).thenReturn(
        new Amd312StandardEdits.Result(List.of(RuleViolation.error("results.web.usr.database.record.SUExists"),
            RuleViolation.error("results.web.usr.database.gross.area")), BEC));
    assertThatThrownBy(() -> s.saveSu(OPENING, save(SSU, ""), USER)).satisfies(e -> assertThat(keys(e))
        .containsExactly("results.web.usr.database.record.SUExists", "results.web.usr.database.gross.area"));
    verify(dao, never()).updateSu(anyLong(), anyLong(), any(), any());
    verify(writes, never()).touchOpening(anyLong(), anyLong(), any(), any());
  }

  @Test
  void obligationChangeAfterDeclarationFailsAfterTheWritesSoTheyRollBack() {
    when(dao.readSu(SSU)).thenReturn(suRow(null, "Y"));
    when(dao.milestones(SSU)).thenReturn(List.of(
        new Amd312Milestones.Row("RG", null, new BigDecimal(2), "N", LocalDate.of(2015, 1, 1), "IDIR\\X")));
    SuSaveRequest r = new SuSaveRequest(KC, SSU, 2L, null, 4L, 5L, "A", "10", "5", "", "N", "", "", "", "1", "2", BEC);
    assertThatThrownBy(() -> s.saveSu(OPENING, r, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.MilestoneNR"));
    verify(dao).updateSu(eq(SSU), eq(2L), any(), eq(USER));
    verify(writes, never()).touchOpening(anyLong(), anyLong(), any(), any());
  }

  // ── rationale Save ──

  @Test
  void rationaleSaveKeepsTheLoadedValuesAndBlanksTheInactiveGroup() {
    when(dao.readSu(SSU)).thenReturn(suRow(null, "Y"));
    s.saveRationale(OPENING, new RationaleSaveRequest(KC, SSU, 2L, 5L, "New reason"), USER);
    assertThat(event().description()).isEqualTo("Stocking information modified.");
    ArgumentCaptor<SuValues> v = ArgumentCaptor.forClass(SuValues.class);
    verify(dao).updateSuObligation(eq(SSU), eq(2L), v.capture(), eq(USER));
    assertThat(v.getValue().amendmentRationaleComment()).isEqualTo("New reason");
    assertThat(v.getValue().regenDelayOffsetYrs()).isEqualByComparingTo("3");
    assertThat(v.getValue().noRegenLateOffsetYrs()).isNull();
    verify(writes).touchOpening(OPENING, 5L, "AMD", USER);
  }

  // ── Delete_Su ──

  @Test
  void deleteSuAppendsFgDeclaredThenStillRunsRemoveEditsButSkipsTheForestCoverCheck() {
    status("SUB");
    when(dao.milestones(SSU)).thenReturn(List.of(new Amd312Milestones.Row("FG", null, null, "Y", null, null)));
    assertThatThrownBy(() -> s.deleteSu(OPENING, new SuDeleteRequest(KC, SSU, 2L, 4L, 5L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly(
            "results.web.usr.database.record.cannot.deleteSU.milestone.FG",
            "results.web.usr.database.record.deleteSUStatus"));
    verify(dao, never()).forestCoverCount(anyLong());
    verify(audit, never()).startEvent(any());
  }

  @Test
  void deleteSuRefusedWhenLiveForestCoverExists() {
    when(dao.forestCoverCount(SSU)).thenReturn(1);
    assertThatThrownBy(() -> s.deleteSu(OPENING, new SuDeleteRequest(KC, SSU, 2L, 4L, 5L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.deleteSUChildFC"));
  }

  @Test
  void deleteSuAuditsThenRemovesTheAmendedSu() {
    s.deleteSu(OPENING, new SuDeleteRequest(KC, SSU, 2L, 4L, 5L), USER);
    assertThat(event().description()).isEqualTo("Stocking information deleted.");
    InOrder o = inOrder(audit, dao, writes);
    o.verify(audit).startEvent(any());
    o.verify(dao).deleteLayersOfSu(SSU);
    o.verify(dao).deleteSu(SSU, 4L, 2L);
    o.verify(writes).touchOpening(OPENING, 5L, "AMD", USER);
  }

  // ── Delete Amendment ──

  @Test
  void discardWritesADelEventDeletesWithAuditingOffThenReopensTheOpening() {
    AuditContext ctx = new AuditContext(1L, OPENING, null, 3, "AMD", null, "IDIR\\JSMITH");
    when(audit.preserve()).thenReturn(ctx);
    s.discard(OPENING, new DiscardRequest(KC, 5L), USER);
    AuditEventRequest ev = event();
    assertThat(ev.actionCode()).isEqualTo("DEL");
    assertThat(ev.description()).isEqualTo("Proposed Amendment Deleted.");
    assertThat(ev.amendmentNumber()).isEqualTo(3);
    InOrder o = inOrder(audit, dao);
    o.verify(audit).stop();
    o.verify(dao).deleteAmendment(OPENING, 3);
    o.verify(audit).recover(ctx);
    o.verify(dao).reopenAsApproved(OPENING, 5L, USER);
  }

  @Test
  void discardIsRefusedWhileSubmitted() {
    status("SUB");
    assertThatThrownBy(() -> s.discard(OPENING, new DiscardRequest(KC, 5L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.opening.status.changed"));
    verify(dao, never()).deleteAmendment(anyLong(), org.mockito.ArgumentMatchers.anyInt());
  }

  // ── layers ──

  @Test
  void deleteLayerIsRefusedWhileSpeciesExist() {
    when(dao.speciesCounts(9L)).thenReturn(new long[] {1, 2});
    assertThatThrownBy(() -> s.deleteLayer(OPENING, new LayerRequest(KC, SSU, "4", 9L, 1L, 5L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly(
            "results.web.error.usr.no.pref.species.allowed.for.delete",
            "results.web.error.usr.no.acc.species.allowed.for.delete"));
  }

  @Test
  void deleteLayerBlanksTheValuesAndFlagsTheSu() {
    when(dao.speciesCounts(9L)).thenReturn(new long[] {0, 0});
    when(dao.layerSu(9L)).thenReturn(SSU);
    s.deleteLayer(OPENING, new LayerRequest(KC, SSU, "4", 9L, 1L, 5L), USER);
    assertThat(event().description()).isEqualTo("Stocking layer information deleted.");
    @SuppressWarnings({"unchecked", "rawtypes"})
    ArgumentCaptor<List<Object>> values = ArgumentCaptor.forClass((Class) List.class);
    verify(dao).updateLayer(eq(9L), eq(1L), values.capture(), eq(USER));
    assertThat(values.getValue()).hasSize(10).containsOnlyNulls();
    verify(dao).flagSuAmended(SSU, true);
  }

  @Test
  void convertWithBothKindsOfLayersIsIndeterminate() {
    when(dao.layersOfSu(SSU)).thenReturn(List.of(layer(1L, "I"), layer(2L, "4")));
    assertThatThrownBy(() -> s.convertLayers(OPENING, new LayerRequest(KC, SSU, "I", 1L, 1L, 5L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly(
            "results.web.usr.database.record.indeterminateLayer"));
    assertThat(event().description()).isNull();
  }

  @Test
  void convertToSingleKeepsTheHighestLayerAsIAndDeletesTheOthers() {
    when(dao.layersOfSu(SSU)).thenReturn(List.of(layer(1L, "1"), layer(4L, "4"), layer(3L, "3")));
    s.convertLayers(OPENING, new LayerRequest(KC, SSU, "4", 4L, 1L, 5L), USER);
    verify(dao).recodeLayer(4L, "I", USER);
    verify(dao).deleteLayer(3L);
    verify(dao).deleteLayer(1L);
    // the 4-argument UPDATE_AUDIT_INFO: no status predicate
    verify(writes).touchOpening(OPENING, 5L, USER);
  }

  @Test
  void copyStopsAtTheFirstNonEmptyTarget() {
    when(dao.readLayer(9L)).thenReturn(layer(9L, "4"));
    Map<String, Object> full = layer(3L, "3");
    full.put("TARGET_STOCKING", new BigDecimal(1200));
    when(dao.layersOfSu(SSU)).thenReturn(List.of(full));
    assertThatThrownBy(() -> s.copyLayers(OPENING, new CopyLayersRequest(KC, SSU, 9L, List.of("3")), USER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0))
            .isEqualTo(RuleViolation.error("results.web.usr.database.record.layerRecordExists", "3")));
    assertThat(event().description()).isEqualTo("Stocking species information modified.");
  }

  private static Map<String, Object> layer(long id, String code) {
    Map<String, Object> m = new HashMap<>();
    m.put("STOCKING_LAYER_ID", new BigDecimal(id));
    m.put("STOCKING_LAYER_CODE", code);
    m.put("OPENING_ID", new BigDecimal(OPENING));
    return m;
  }

  // ── species ──

  @Test
  void aSpeciesInTheOtherListIsReportedWithTheOtherListsLabel() {
    when(dao.speciesInList(9L, "FD", "Y", "!")).thenReturn(false);
    when(dao.speciesInList(9L, "FD", "N", null)).thenReturn(true);
    assertThatThrownBy(() -> s.saveSpecies(OPENING, true,
        new SpeciesSaveRequest(KC, SSU, "3", 9L, "FD", "", "1.5", null, 5L), USER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0))
            .isEqualTo(RuleViolation.error("results.web.usr.database.species.exists", "Acceptable")));
  }

  @Test
  void addingASpeciesFlagsTheSuWithoutRevisionAndTouchesTheOpening() {
    when(dao.layerSu(9L)).thenReturn(SSU);
    s.saveSpecies(OPENING, false, new SpeciesSaveRequest(KC, SSU, "3", 9L, "PL", "", "", null, 5L), USER);
    verify(dao).insertSpecies(9L, "PL", "N", null, USER);
    verify(dao).flagSuAmended(SSU, false);
    verify(writes).touchOpening(OPENING, 5L, "AMD", USER);
  }

  // ── compare with approved ──

  @Test
  void approvedValuesMatchTheLayerByCodeAndSplitTheSpeciesLists() {
    ApprovedSu live = new ApprovedSu(SSU, OPENING, "A", 100L, new BigDecimal("12.50"), new BigDecimal(5), "N", 1L,
        new ApprovedSu.Ecology(1L, null, "IDF", "dk", null, null, null, null, null, 1L),
        new ApprovedSu.Obligations("Y", new BigDecimal(3), null, new BigDecimal(5), new BigDecimal(15), null, null,
            null, null),
        List.of(new ApprovedSu.Layer(9L, "4", new BigDecimal(1200), null, null, null, null, null, null, null, null,
            null, 1L, List.of(new ApprovedSu.Species(1L, "FD", "Y", new BigDecimal("1.5"), 1L),
                new ApprovedSu.Species(1L, "PL", "N", null, 1L)))));
    Amd312Model.Approved a = Amd312Service.approved(java.util.Optional.of(live), "4");
    assertThat(a.netArea()).isEqualTo("12.5");
    assertThat(a.standardsRegimeId()).isEqualTo("100");
    assertThat(a.freeGrowLateOffsetYrs()).isEqualTo("15");
    assertThat(a.bec().bgcSubzoneCode()).isEqualTo("dk");
    assertThat(a.layer().targetStocking()).isEqualTo("1200");
    assertThat(a.preferred()).containsExactly(new Amd312Model.ApprovedSpecies("FD", "1.5"));
    assertThat(a.acceptable()).containsExactly(new Amd312Model.ApprovedSpecies("PL", ""));
    assertThat(Amd312Service.approved(java.util.Optional.of(live), "3").layer())
        .isEqualTo(Amd312Model.ApprovedLayer.EMPTY);
    assertThat(Amd312Service.approved(java.util.Optional.empty(), "4").found()).isFalse();
  }
}
