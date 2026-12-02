package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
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
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.geometry.ExhibitASpatial;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.MessageSource;

/**
 * The RESULTS311 actions (Results311AppVarAction + RESULTS_311_APP_VAR / _SUB_LAYERS / _SUB_SPECIES /
 * RESULTS_COPY_STND_LAYER): status rule, locks, audit events per mode, write order, history snapshot.
 */
class Su311ServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final long OPENING = 42L;
  private static final long SSU = 7L;
  private static final TombstoneKeyCheck KC =
      new TombstoneKeyCheck(OPENING, TombstoneKeys.ofOpeningId(OPENING), TombstoneKeys.ofOpeningId(OPENING));
  private static final BecFields BEC = new BecFields("CWH", "vm", "", "", "", "", "");

  private Su311Dao dao;
  private Su311LayerDao layers;
  private Su311MilestoneDao milestones;
  private Su311ArchiveDao archive;
  private Su311EditStandard editStandard;
  private ValidateBgc bgc;
  private OpeningWriteSupport writes;
  private AuditService audit;
  private TombstoneService tombstones;
  private ExhibitASpatial exhibitA;
  private Su311Service s;

  @BeforeEach
  void setUp() {
    dao = mock(Su311Dao.class);
    layers = mock(Su311LayerDao.class);
    milestones = mock(Su311MilestoneDao.class);
    archive = mock(Su311ArchiveDao.class);
    editStandard = mock(Su311EditStandard.class);
    bgc = mock(ValidateBgc.class);
    writes = mock(OpeningWriteSupport.class);
    audit = mock(AuditService.class);
    tombstones = mock(TombstoneService.class);
    MessageSource messages = mock(MessageSource.class);
    when(messages.getMessage(anyString(), any(), anyString(), any())).thenAnswer(i -> i.getArgument(0));
    exhibitA = mock(ExhibitASpatial.class);
    s = new Su311Service(dao, layers, milestones, archive, editStandard, bgc, writes, audit, tombstones, messages,
        exhibitA);

    status("APP");
    opening(false);
    TombstoneKeys keys = new TombstoneKeys("1817", "00012345", "00", "93", "P", "1.2", "  12", "42", "", "A1", "",
        "", "");
    Tombstone t = new Tombstone(keys, "APP", "Approved", "ACME", "", "", "", "", "50", "FTML", 3L, true, true);
    when(tombstones.get(eq(OPENING), any())).thenReturn(t);
    when(tombstones.requireViewable(eq(OPENING), any())).thenReturn(t);
    when(milestones.derive(any())).thenReturn(Su311MilestoneDao.Derived.NONE);
    when(milestones.obligation(anyLong())).thenReturn("Y");
    when(bgc.validate(any())).thenAnswer(i -> i.getArgument(0));
    when(editStandard.check(any(), any(), any())).thenAnswer(
        i -> new Su311EditStandard.Result(List.of(), ((Su311EditStandard.Input) i.getArgument(0)).bec()));
    when(audit.startEvent(any())).thenReturn(new AuditContext(900L, OPENING, null, null, "APP", null, "IDIR\\JSMITH"));
    when(dao.units(OPENING)).thenReturn(List.of(new Su311Views.UnitRow(SSU, "A", "")));
  }

  private void status(String st) {
    when(writes.begin(eq(OPENING), any(), eq(USER))).thenReturn(new OpeningWriteContext(OPENING, st, 3L, USER));
  }

  private void opening(boolean spatialRequired) {
    opening(spatialRequired, "FTML");
  }

  private void opening(boolean spatialRequired, String category) {
    when(dao.opening(OPENING)).thenReturn(new Su311Dao.OpeningInfo("APP", 3L, "2010-01-01", category, 1817L,
        new BigDecimal("50"), "N", spatialRequired));
  }

  private static Su311Requests.SaveSu withExhibitA(Su311Requests.SaveSu r) {
    return new Su311Requests.SaveSu(r.keyCheck(), r.mode(), r.amendmentNumber(), r.openingRevisionCount(),
        r.revisionCountSsu(), r.stockingEcologyId(), r.revisionCountSe(), r.standardsUnitId(), r.netArea(),
        r.maxAllowSoilDistPct(), r.newStandardsRegimeId(), r.bec(), r.regenObligationInd(), r.regenDelayOffsetYrs(),
        r.freeGrowEarlyOffsetYrs(), r.freeGrowLateOffsetYrs(), r.noRegenEarlyOffsetYrs(), r.noRegenLateOffsetYrs(),
        "Y");
  }

  private void unit(Long regime) {
    when(dao.unit(OPENING, SSU)).thenReturn(new Su311Dao.UnitRow(SSU, OPENING, "A", BigDecimal.TEN,
        new BigDecimal("5"), "N", regime, 4L, null, null, null, null, null, 11L, 2L, BEC, "N", "N", null));
  }

  private static Su311Requests.SaveSu saveReq(String mode, String regime) {
    return new Su311Requests.SaveSu(KC, mode, null, 3L, 4L, 11L, 2L, "a", "10", "5", regime, BEC, "Y", "3", "5",
        "10", "", "");
  }

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  private List<AuditEventRequest> events() {
    ArgumentCaptor<AuditEventRequest> c = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit, org.mockito.Mockito.atLeastOnce()).startEvent(c.capture());
    return c.getAllValues();
  }

  private static Map<String, Object> layerRow(long id, String code, long rc) {
    Map<String, Object> m = new HashMap<>();
    m.put("STOCKING_LAYER_ID", id);
    m.put("STOCKING_LAYER_CODE", code);
    m.put("REVISION_COUNT", rc);
    return m;
  }

  // ── GET ───────────────────────────────────────────────────────────────

  @Test
  void theScreenIsRefusedUnlessTheOpeningIsApproved() {
    when(dao.opening(OPENING)).thenReturn(new Su311Dao.OpeningInfo("AMD", 3L, "", "FTML", 1L, null, "N", false));
    assertThatThrownBy(() -> s.screen(OPENING, SSU, "correction", USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly(Su311Service.IN_AMD_STATUS));
  }

  @Test
  void anSuThatIsNotTheOpeningsIsLegacysModifiedRecord() {
    assertThatThrownBy(() -> s.screen(OPENING, 99L, "correction", USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("sil.web.usr.database.record.modified.no.params"));
  }

  @Test
  void anUnknownModeIsABadRequest() {
    assertThatThrownBy(() -> s.screen(OPENING, SSU, "new", USER)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void minorAmendmentOfAnSuWithARegimeShowsAsSitePlanAmendment() {
    unit(123L);
    Su311Views.Screen sc = s.screen(OPENING, SSU, "minor", USER);
    assertThat(sc.mode()).isEqualTo("SPA");
    assertThat(sc.pageTitle()).isEqualTo("Site Plan Amendment");
    assertThat(sc.selected().standardsRegimeId()).isEqualTo("123");
  }

  @Test
  void noSuIsNoRecordsFound() {
    when(dao.units(OPENING)).thenReturn(List.of());
    Su311Views.Screen sc = s.screen(OPENING, null, "correction", USER);
    assertThat(sc.selected()).isNull();
    assertThat(sc.messages()).extracting(UiMessage::text).containsExactly(Su311Service.NO_RECORD);
  }

  // ── Save_Su ───────────────────────────────────────────────────────────

  @Test
  void saveSuIsRefusedWhenTheOpeningIsNotApp() {
    status("AMD");
    unit(null);
    assertThatThrownBy(() -> s.saveSu(OPENING, SSU, saveReq("correction", ""), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly(Su311Service.IN_AMD_STATUS));
    verify(audit, never()).startEvent(any());
  }

  @Test
  void correctionSavesWithoutVarianceAndInLegacyOrder() {
    unit(null);
    s.saveSu(OPENING, SSU, saveReq("correction", ""), USER);
    InOrder o = inOrder(audit, editStandard, dao, milestones, writes, archive);
    o.verify(audit).startEvent(any());
    o.verify(editStandard).check(any(), any(), any());
    o.verify(dao).updateSsu(eq(SSU), eq(4L), eq("A"), eq(null), eq(new BigDecimal("10")), eq(new BigDecimal("5")),
        eq(false), eq(USER));
    o.verify(dao).updateEcology(eq(SSU), eq(2L), any(), eq(USER));
    o.verify(milestones).regenNoRegenEdit(SSU, "Y", "Y");
    o.verify(milestones).updateSuMilestones(OPENING, SSU, "Y", "Y", 3, 5, 10, null, null, USER);
    o.verify(audit).deleteEmptyEvent(900L);
    o.verify(writes).touchOpening(OPENING, 3L, USER);
    o.verify(archive).archive(OPENING, "COR", null, "IDIR\\JSMITH");
    AuditEventRequest e1 = events().get(0);
    assertThat(e1.actionCode()).isEqualTo("COR");
    assertThat(e1.description()).isEqualTo("Stocking information modified.");
    assertThat(e1.openingStatus()).isEqualTo("APP");
    assertThat(events().get(1).actionCode()).isEqualTo("MIL");
    assertThat(events().get(1).description()).isEqualTo("Milestone was modified.");
    verify(layers, never()).removeSu(anyLong());
  }

  @Test
  void variationSetsTheVarianceIndicator() {
    unit(null);
    s.saveSu(OPENING, SSU, saveReq("variation", ""), USER);
    verify(dao).updateSsu(eq(SSU), eq(4L), any(), any(), any(), any(), eq(true), eq(USER));
    assertThat(events().get(0).actionCode()).isEqualTo("VAR");
  }

  @Test
  void minorAmendmentKeepsTheLockedFieldsStoredValues() {
    unit(null);
    Su311Requests.SaveSu req = new Su311Requests.SaveSu(KC, "minor", null, 3L, 4L, 11L, 2L, "ZZ", "10", "9",
        "", BEC, "N", "", "", "", "1", "2");
    when(milestones.hasAny(SSU)).thenReturn(true);
    when(milestones.derive(SSU)).thenReturn(new Su311MilestoneDao.Derived("Y", 3, null, 5, 10, null, null, null,
        null));
    s.saveSu(OPENING, SSU, req, USER);
    // SU "A" and soil 5 stored; the obligation Y and its offsets stored (MIN locks the child panels).
    verify(dao).updateSsu(eq(SSU), eq(4L), eq("A"), eq(null), any(), eq(new BigDecimal("5")), eq(true), eq(USER));
    verify(milestones).updateSuMilestones(OPENING, SSU, "Y", "Y", 3, 5, 10, null, null, USER);
  }

  @Test
  void javaValidatorsStopTheSaveBeforeAnyEvent() {
    unit(null);
    Su311Requests.SaveSu req = new Su311Requests.SaveSu(KC, "correction", null, 3L, 4L, 11L, 2L, "", "", "5", "",
        BEC, "Y", "3", "", "10", "", "");
    assertThatThrownBy(() -> s.saveSu(OPENING, SSU, req, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("sil.error.usr.required", "sil.error.usr.required"));
    verify(audit, never()).startEvent(any());
  }

  @Test
  void addingAnSuCreatesMilestonesEcologyAndASingleLayer() {
    when(dao.insertSsu(eq(OPENING), any(), any(), any(), any(), any())).thenReturn(8L);
    when(dao.unit(OPENING, 8L)).thenReturn(null);
    Su311Requests.SaveSu req = new Su311Requests.SaveSu(KC, "correction", null, 3L, null, null, null, "b", "4", "",
        "", BEC, "Y", "2", "", "12", "", "");
    s.addSu(OPENING, req, USER);
    InOrder o = inOrder(dao, milestones, layers, writes);
    o.verify(dao).insertSsu(OPENING, "B", null, new BigDecimal("4"), new BigDecimal("5"), USER);
    o.verify(milestones).createMilestones(OPENING, 8L, null, USER);
    o.verify(dao).insertEcology(eq(OPENING), eq(8L), any(), eq(USER));
    o.verify(layers).removeSu(8L);
    o.verify(layers).createNoRegime(OPENING, 8L, USER);
    o.verify(writes).touchOpening(OPENING, 3L, USER);
    assertThat(events().get(0).description()).isEqualTo("Stocking information added.");
  }

  @Test
  void exhibitASpatialOnAWoodlotCopiesTheSuGeometryAfterTheSsuWriteUnderTheSaveEvent() {
    opening(false, "FTWL");
    unit(null);
    Su311Views.Screen sc = s.saveSu(OPENING, SSU, withExhibitA(saveReq("correction", "")), USER);
    InOrder o = inOrder(audit, dao, exhibitA, milestones);
    o.verify(audit).startEvent(any());
    o.verify(dao).updateSsu(eq(SSU), anyLong(), any(), any(), any(), any(), anyBoolean(), eq(USER));
    o.verify(exhibitA).createSsuGeometry(OPENING, SSU, "IDIR\\JSMITH");
    o.verify(milestones).updateSuMilestones(anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any(),
        any());
    verify(exhibitA, times(1)).createSsuGeometry(anyLong(), anyLong(), any());
    // Live maps (phase 10): no "Map is being rendered" message.
    assertThat(sc.messages()).extracting(UiMessage::text).doesNotContain(Su311Service.EXHIBIT_WAITING);
  }

  @Test
  void exhibitASpatialOnANewSuIsCopiedBeforeItsMilestones() {
    opening(false, "FTWL");
    when(dao.insertSsu(eq(OPENING), any(), any(), any(), any(), any())).thenReturn(8L);
    Su311Requests.SaveSu req = new Su311Requests.SaveSu(KC, "correction", null, 3L, null, null, null, "b", "4", "",
        "", BEC, "Y", "2", "", "12", "", "");
    s.addSu(OPENING, withExhibitA(req), USER);
    InOrder o = inOrder(dao, exhibitA, milestones);
    o.verify(dao).insertSsu(eq(OPENING), any(), any(), any(), any(), any());
    o.verify(exhibitA).createSsuGeometry(OPENING, 8L, "IDIR\\JSMITH");
    o.verify(milestones).createMilestones(OPENING, 8L, null, USER);
  }

  @Test
  void exhibitASpatialIsIgnoredWhenTheCategoryIsNotAWoodlot() {
    unit(null);
    Su311Views.Screen sc = s.saveSu(OPENING, SSU, withExhibitA(saveReq("correction", "")), USER);
    verify(exhibitA, never()).createSsuGeometry(anyLong(), anyLong(), any());
    assertThat(sc.messages()).extracting(UiMessage::text).doesNotContain(Su311Service.EXHIBIT_WAITING);
  }

  @Test
  void exhibitASpatialFailureStopsTheSave() {
    opening(false, "FTWL");
    unit(null);
    org.mockito.Mockito.doThrow(new BusinessRuleException(
            RuleViolation.error("results.web.usr.database.record.ExhibitA.NoGeometry")))
        .when(exhibitA).createSsuGeometry(anyLong(), anyLong(), any());
    assertThatThrownBy(() -> s.saveSu(OPENING, SSU, withExhibitA(saveReq("correction", "")), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.ExhibitA.NoGeometry"));
    verify(archive, never()).archive(anyLong(), any(), any(), any());
  }

  @Test
  void addIsRefusedInVariationAndWhenSpatialIsRequired() {
    Su311Requests.SaveSu req = saveReq("variation", "");
    assertThatThrownBy(() -> s.addSu(OPENING, req, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly(Su311Service.FORBIDDEN));
    opening(true);
    assertThatThrownBy(() -> s.addSu(OPENING, saveReq("correction", ""), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly(Su311Service.FORBIDDEN));
  }

  @Test
  void sitePlanAmendmentGetsAnAmendmentNumberAndRegimeChangeReplacesLayersAndAuditsIt() {
    unit(100L);
    when(archive.createAmendmentHistory(OPENING, "IDIR\\JSMITH")).thenReturn(4);
    when(dao.regime(new BigDecimal("200"))).thenReturn(new Su311Views.Regime("200", "R", "Y", "2", "6", "12", "",
        "", "More"));
    Su311Views.Screen sc = s.saveSu(OPENING, SSU, saveReq("siteplan", "200"), USER);
    assertThat(events().get(0).actionCode()).isEqualTo("SPA");
    assertThat(events().get(0).amendmentNumber()).isEqualTo(4);
    // SAVE_SU's regime update, then SAVE's with the (regime-filled) screen values: both run, as legacy.
    verify(milestones, times(2)).updateSuMilestones(OPENING, SSU, "Y", "Y", 2, 6, 12, null, null, USER);
    verify(audit).auditRegimeChange(OPENING, 200L, 100L, "SPA", null, "N", "IDIR\\JSMITH", false);
    verify(layers).removeSu(SSU);
    verify(layers).createForRegime(OPENING, SSU, 200L, USER);
    verify(archive).archive(OPENING, "SPA", 4, "IDIR\\JSMITH");
    assertThat(sc.amendmentNumber()).isEqualTo(4);
    assertThat(sc.messages()).extracting(UiMessage::text)
        .containsExactly(Su311Service.REG_CHANGE, Su311Service.SAVE_SUCCESS);
  }

  @Test
  void aPostedAmendmentNumberIsReused() {
    unit(100L);
    Su311Requests.SaveSu req = new Su311Requests.SaveSu(KC, "siteplan", 6, 3L, 4L, 11L, 2L, "A", "10", "5", "100",
        BEC, "Y", "3", "5", "10", "", "");
    s.saveSu(OPENING, SSU, req, USER);
    verify(archive, never()).createAmendmentHistory(anyLong(), anyString());
    assertThat(events().get(0).amendmentNumber()).isEqualTo(6);
  }

  @Test
  void minorAmendmentToA197RegimeIsAudited197() {
    unit(null);
    when(dao.isElection197(new BigDecimal("300"))).thenReturn(true);
    Su311Requests.SaveSu req = new Su311Requests.SaveSu(KC, "minor", null, 3L, 4L, 11L, 2L, "A", "10", "5", "300",
        BEC, "Y", "3", "5", "10", "", "");
    Su311Views.Screen sc = s.saveSu(OPENING, SSU, req, USER);
    assertThat(events().get(0).actionCode()).isEqualTo("197");
    verify(audit).auditRegimeChange(OPENING, 300L, null, "197", null, "N", "IDIR\\JSMITH", false);
    verify(archive).archive(OPENING, "197", null, "IDIR\\JSMITH");
    assertThat(sc.mode()).isEqualTo("SPA");
  }

  @Test
  void anObligationChangeOverDeclaredMilestonesIsRefused() {
    unit(null);
    when(milestones.regenNoRegenEdit(SSU, "Y", "N"))
        .thenReturn(RuleViolation.error("results.web.usr.database.record.MilestoneNR"));
    Su311Requests.SaveSu req = new Su311Requests.SaveSu(KC, "correction", null, 3L, 4L, 11L, 2L, "A", "10", "5", "",
        BEC, "N", "", "", "", "1", "4");
    assertThatThrownBy(() -> s.saveSu(OPENING, SSU, req, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.MilestoneNR"));
    verify(writes, never()).touchOpening(anyLong(), anyLong(), any());
  }

  @Test
  void aMissingRevisionIsRecordModified() {
    unit(null);
    Su311Requests.SaveSu req = new Su311Requests.SaveSu(KC, "correction", null, 3L, null, 11L, 2L, "A", "10", "5",
        "", BEC, "Y", "3", "5", "10", "", "");
    assertThatThrownBy(() -> s.saveSu(OPENING, SSU, req, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified2"));
  }

  // ── Delete_Su ─────────────────────────────────────────────────────────

  @Test
  void deleteSuRemovesInLegacyOrderThenShowsTheNextSu() {
    unit(null);
    when(dao.units(OPENING)).thenReturn(List.of(new Su311Views.UnitRow(SSU, "A", ""),
        new Su311Views.UnitRow(8L, "B", "")));
    Su311Views.Screen sc = s.deleteSu(OPENING, SSU, new Su311Requests.DeleteSu(KC, "correction", null, 3L, 4L, 2L),
        USER);
    InOrder o = inOrder(audit, milestones, layers, dao, writes, archive);
    o.verify(audit).startEvent(any());
    o.verify(milestones).removeSu(SSU);
    o.verify(layers).removeSu(SSU);
    o.verify(dao).removeSu(SSU, 4L, 2L);
    o.verify(writes).touchOpening(OPENING, 3L, USER);
    o.verify(audit).startEvent(any());
    o.verify(archive).archive(OPENING, "COR", null, "IDIR\\JSMITH");
    assertThat(events().get(0).description()).isEqualTo("Stocking information deleted.");
    assertThat(events().get(1).actionCode()).isEqualTo("MIL");
    assertThat(sc.messages()).extracting(UiMessage::text).contains(Su311Service.DELETE_SUCCESS);
  }

  @Test
  void deleteSuGuards() {
    unit(null);
    Su311Requests.DeleteSu req = new Su311Requests.DeleteSu(KC, "correction", null, 3L, 4L, 2L);
    when(dao.freeGrowingDeclared(SSU)).thenReturn(true);
    assertThatThrownBy(() -> s.deleteSu(OPENING, SSU, req, USER)).satisfies(
        e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.cannot.deleteSU.milestone.FG"));
    when(dao.freeGrowingDeclared(SSU)).thenReturn(false);
    when(dao.hasForestCover(SSU)).thenReturn(true);
    assertThatThrownBy(() -> s.deleteSu(OPENING, SSU, req, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.deleteSUChildFC"));
    when(dao.hasForestCover(SSU)).thenReturn(false);
    assertThatThrownBy(() -> s.deleteSu(OPENING, SSU, new Su311Requests.DeleteSu(KC, "variation", null, 3L, 4L, 2L),
        USER)).satisfies(e -> assertThat(keys(e)).containsExactly(Su311Service.FORBIDDEN));
    verify(dao, never()).removeSu(anyLong(), anyLong(), any());
  }

  @Test
  void nextAfterPicksTheFollowingSuOrTheFirst() {
    List<Su311Views.UnitRow> list = List.of(new Su311Views.UnitRow(1, "A", ""), new Su311Views.UnitRow(2, "B", ""),
        new Su311Views.UnitRow(3, "C", ""));
    assertThat(Su311Service.nextAfter(list, 1)).isEqualTo(2L);
    assertThat(Su311Service.nextAfter(list, 2)).isEqualTo(3L);
    assertThat(Su311Service.nextAfter(list, 3)).isEqualTo(1L);
    assertThat(Su311Service.nextAfter(List.of(new Su311Views.UnitRow(1, "A", "")), 1)).isNull();
  }

  // ── Save Comment ──────────────────────────────────────────────────────

  @Test
  void blankCommentWithNoCommentHeldDoesNothing() {
    unit(null);
    s.saveComment(OPENING, SSU, new Su311Requests.SaveComment(KC, "correction", null, 4L, null, ""), USER);
    verify(dao, never()).upsertRationale(anyLong(), any(), any(), any());
    verify(archive, never()).archive(anyLong(), any(), any(), any());
  }

  @Test
  void commentIsUpsertedTheSuTouchedAndArchivedWithoutAnEvent() {
    unit(null);
    when(dao.upsertRationale(SSU, "Why", null, USER)).thenReturn(55L);
    Su311Views.Screen sc = s.saveComment(OPENING, SSU,
        new Su311Requests.SaveComment(KC, "variation", null, 4L, null, "Why"), USER);
    verify(dao).touchSsu(SSU, 4L, USER);
    verify(archive).archive(OPENING, "VAR", null, "IDIR\\JSMITH");
    verify(audit, never()).startEvent(any());
    assertThat(sc.savedCommentId()).isEqualTo(55L);
  }

  // ── layers ────────────────────────────────────────────────────────────

  @Test
  void saveLayerChangesItMarksVarianceTouchesAndArchives() {
    unit(null);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "I", 2L)));
    Su311Requests.SaveLayer req = new Su311Requests.SaveLayer(KC, "variation", null, 3L, 30L, 2L, "1200", "2.5",
        "700", "600", "", "", "", "", "", "");
    s.saveLayer(OPENING, SSU, "I", req, USER);
    InOrder o = inOrder(audit, layers, dao, writes, archive);
    o.verify(audit).startEvent(any());
    o.verify(layers).updateLayer(eq(30L), eq(2L), any(), eq(USER));
    o.verify(dao).markVariance(SSU, false, true);
    o.verify(writes).touchOpening(OPENING, 3L, USER);
    o.verify(archive).archive(OPENING, "VAR", null, "IDIR\\JSMITH");
    assertThat(events().get(0).description()).isEqualTo("Opening/related details were modified.");
  }

  @Test
  void saveLayerAddsAMissingLayerAndIsOffInMinorAmendment() {
    unit(null);
    Su311Requests.SaveLayer add = new Su311Requests.SaveLayer(KC, "correction", null, 3L, null, null, "1", "", "", "",
        "", "", "", "", "", "");
    s.saveLayer(OPENING, SSU, "3", add, USER);
    verify(layers).insertLayer(eq(OPENING), eq(SSU), eq("3"), any(), eq(USER));
    verify(dao).markVariance(SSU, true, true);
    Su311Requests.SaveLayer min = new Su311Requests.SaveLayer(KC, "minor", null, 3L, null, null, "1", "", "", "", "",
        "", "", "", "", "");
    assertThatThrownBy(() -> s.saveLayer(OPENING, SSU, "3", min, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly(Su311Service.FORBIDDEN));
  }

  @Test
  void deleteLayerNeedsNoSpeciesAndBlanksTheValues() {
    unit(null);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "4", 2L)));
    when(layers.speciesCounts(30L)).thenReturn(new int[] {1, 0});
    Su311Requests.DeleteLayer req = new Su311Requests.DeleteLayer(KC, "correction", 3L, 30L, 2L);
    assertThatThrownBy(() -> s.deleteLayer(OPENING, SSU, "4", req, USER)).satisfies(e -> assertThat(keys(e))
        .containsExactly("results.web.error.usr.no.pref.species.allowed.for.delete"));
    when(layers.speciesCounts(30L)).thenReturn(new int[] {0, 0});
    s.deleteLayer(OPENING, SSU, "4", req, USER);
    verify(layers).updateLayer(30L, 2L, Su311LayerDao.LayerValues.EMPTY, USER);
  }

  @Test
  void convertWritesAnEventWithNoDescription() {
    unit(null);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "I", 2L)));
    s.convertLayers(OPENING, SSU, new Su311Requests.ConvertLayers(KC, "correction", 3L, 30L, "MULTI"), USER);
    assertThat(events().get(0).description()).isNull();
    verify(layers).convert(OPENING, SSU, USER);
    verify(writes).touchOpening(OPENING, 3L, USER);
  }

  @Test
  void copyLayersHasNoAmendmentNumberAndDoesNotTouchTheOpening() {
    unit(100L);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "4", 2L)));
    s.copyLayers(OPENING, SSU, new Su311Requests.CopyLayers(KC, "siteplan", 30L, List.of("3", "2")), USER);
    verify(layers).copy311(OPENING, SSU, 30L, List.of("3", "2"), USER);
    verify(archive, never()).createAmendmentHistory(anyLong(), anyString());
    verify(archive).archive(OPENING, "SPA", null, "IDIR\\JSMITH");
    verify(writes, never()).touchOpening(anyLong(), anyLong(), any());
    verify(dao, never()).markVariance(anyLong(), anyBoolean(), anyBoolean());
    assertThat(events().get(0).amendmentNumber()).isNull();
  }

  @Test
  void copyLayersValidatorsAndLayerExistsAbort() {
    unit(null);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "4", 2L)));
    assertThatThrownBy(() -> s.copyLayers(OPENING, SSU,
        new Su311Requests.CopyLayers(KC, "correction", 30L, List.of()), USER)).satisfies(
            e -> assertThat(keys(e)).containsExactly("results.web.error.usr.entry.empty.copy.list"));
    when(layers.copy311(OPENING, SSU, 30L, List.of("3"), USER))
        .thenReturn(RuleViolation.error("results.web.usr.database.record.layerRecordExists", "3"));
    assertThatThrownBy(() -> s.copyLayers(OPENING, SSU,
        new Su311Requests.CopyLayers(KC, "correction", 30L, List.of("3")), USER)).satisfies(
            e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.layerRecordExists"));
  }

  // ── species ───────────────────────────────────────────────────────────

  @Test
  void saveSpeciesChecksDuplicatesMarksVarianceWithoutRevisionAndArchives() {
    unit(null);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "4", 2L)));
    Su311Requests.SaveSpecies req = new Su311Requests.SaveSpecies(KC, "variation", null, 3L, 30L, "FD", "", "1.5",
        null);
    s.saveSpecies(OPENING, SSU, "4", true, req, USER);
    InOrder o = inOrder(audit, layers, dao, writes, archive);
    o.verify(audit).startEvent(any());
    o.verify(layers).validateSpecies(30L, "FD", "Y", null);
    o.verify(layers).insertSpecies(30L, "FD", new BigDecimal("1.5"), "Y", USER);
    o.verify(dao).markVariance(SSU, false, false);
    o.verify(writes).touchOpening(OPENING, 3L, USER);
    o.verify(archive).archive(OPENING, "VAR", null, "IDIR\\JSMITH");
  }

  @Test
  void aDuplicateSpeciesIsRefused() {
    unit(null);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "4", 2L)));
    when(layers.validateSpecies(30L, "FD", "N", null))
        .thenReturn(RuleViolation.error("results.web.usr.database.species.exists", "Preferred"));
    Su311Requests.SaveSpecies req = new Su311Requests.SaveSpecies(KC, "correction", null, 3L, 30L, "FD", "", "1",
        null);
    assertThatThrownBy(() -> s.saveSpecies(OPENING, SSU, "4", false, req, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.species.exists"));
    verify(layers, never()).insertSpecies(anyLong(), any(), any(), any(), any());
  }

  @Test
  void deleteSpeciesByRevision() {
    unit(null);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "4", 2L)));
    s.deleteSpecies(OPENING, SSU, "4", false,
        new Su311Requests.DeleteSpecies(KC, "correction", 3L, 30L, "PL", 1L), USER);
    verify(layers).deleteSpecies(30L, "PL", 1L);
    verify(dao).markVariance(SSU, true, false);
  }

  @Test
  void aLayerOfAnotherSuIsRecordModified() {
    unit(null);
    when(layers.layers(SSU)).thenReturn(List.of(layerRow(30L, "4", 2L)));
    assertThatThrownBy(() -> s.deleteSpecies(OPENING, SSU, "4", true,
        new Su311Requests.DeleteSpecies(KC, "correction", 3L, 99L, "PL", 1L), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified2"));
  }
}
