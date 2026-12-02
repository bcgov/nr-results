package ca.bc.gov.nrs.results.api.standards;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeButtons.Caller;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.upload.ScannedUpload;
import ca.bc.gov.nrs.results.api.upload.UploadGuard;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.mock.web.MockMultipartFile;

/** RESULTS505 actions: the server-side button rules, validators, writes, audit and revision checks. */
class Std505ServiceTest {

  StandardsRegimeReader reader = mock(StandardsRegimeReader.class);
  StandardsRegimeDao regimes = mock(StandardsRegimeDao.class);
  Std505Dao dao = mock(Std505Dao.class);
  StandardsRegimeDecisions decisions = mock(StandardsRegimeDecisions.class);
  AuditService audit = mock(AuditService.class);
  CodeListService codes = mock(CodeListService.class);
  ValidateBgc validateBgc = mock(ValidateBgc.class);
  UploadGuard uploads = mock(UploadGuard.class);
  StoredObjects stored = mock(StoredObjects.class);
  Std505Service service;

  static final Caller UPDATER = Std505ButtonsTest.caller(Std505ButtonsTest.D10, ResultsRoles.UPDATE);
  static final Caller OTHER = Std505ButtonsTest.caller(Std505ButtonsTest.D99, ResultsRoles.UPDATE);
  static final Caller VIEWER = Std505ButtonsTest.caller(Std505ButtonsTest.D10, ResultsRoles.VIEW_ONLY);
  static final Caller APPROVER = Std505ButtonsTest.caller(Std505ButtonsTest.D10, ResultsRoles.APPROVAL);

  /** A regime of org unit 10 with the given status and layers. */
  static StandardsRegimeView view(String status, StandardsRegimeView.Layers layers, String selected,
      StandardsRegimeView.Layer layer) {
    StandardsRegimeView base = Std205ServiceTest.view(status, "");
    return new StandardsRegimeView(base.header(), List.of(), base.orgUnits(), List.of(), List.of(), List.of(), layers,
        selected, layer, List.of(), List.of());
  }

  static final StandardsRegimeView.Layers SINGLE = new StandardsRegimeView.Layers(1L, null, null, null, null);
  static final StandardsRegimeView.Layers MULTI = new StandardsRegimeView.Layers(null, 11L, 12L, 13L, 14L);
  static final StandardsRegimeView.Layers NONE = new StandardsRegimeView.Layers(null, null, null, null, null);

  static StandardsRegimeView.Layer layer(Long id, String code, String target) {
    return new StandardsRegimeView.Layer(id, code, target, "", "", "", "", "", "", "", "", "", 1L);
  }

  void given(String status, StandardsRegimeView.Layers layers) {
    StandardsRegimeView v = view(status, layers, layers.defaultLayer(), layer(layers.idFor(layers.defaultLayer()),
        layers.defaultLayer(), "1200"));
    when(reader.read(eq(5L), any(), anyBoolean())).thenReturn(v);
    when(reader.facts(5L)).thenReturn(new StandardsRegimeReader.Facts(v.header(),
        StandardsRegimeButtons.Regime.of(v)));
    when(regimes.layers(5L)).thenReturn(layers);
  }

  @BeforeEach
  void setUp() {
    StaticMessageSource messages = new StaticMessageSource();
    messages.addMessage(Std505Service.SAVE_SUCCESS, java.util.Locale.CANADA, "Save successful.");
    service = new Std505Service(reader, regimes, dao, decisions, audit, new WebadeActions(), codes, validateBgc,
        uploads, stored, messages);
    given("DFT", SINGLE);
    when(dao.updateAuditInfo(eq(5L), eq(3L), anyString())).thenReturn(1);
  }

  static String key(Throwable e) {
    return ((BusinessRuleException) e).getViolations().get(0).key();
  }

  static Std505Requests.Header header(Long rc, List<Long> orgs, List<String> clients) {
    return new Std505Requests.Header("Name", "Y", "Obj", "", "Geo", "2026-01-01", "", "Y", "3", "", "10", "", "",
        "", orgs, clients, rc);
  }

  // ── screen ──

  @Test
  void newRegimeDefaultsToTheUsersClientAndOrgUnit() {
    when(dao.clientName("00001234")).thenReturn("ACME");
    Caller licensee = Std505ButtonsTest.caller(Std505ButtonsTest.LICENSEE, ResultsRoles.UPDATE);
    Std505Screen s = service.newScreen(licensee);
    assertThat(s.regime()).isNull();
    assertThat(s.defaults().regenObligationInd()).isEqualTo("Y");
    assertThat(s.defaults().clients()).extracting(StandardsRegimeView.Client::clientName).containsExactly("ACME");
    assertThat(s.buttons().save()).isTrue();
    assertThat(s.buttons().submit()).isFalse();
    Std505Screen ministry = service.newScreen(UPDATER);
    assertThat(ministry.defaults().clients()).isEmpty();
    assertThat(ministry.defaults().orgUnitNos()).containsExactly(10L);
  }

  @Test
  void screenComputesTheButtonsServerSide() {
    when(dao.usedBySsu(5L)).thenReturn(2L);
    Std505Screen s = service.screen(5L, null, UPDATER);
    assertThat(s.usedBySsu()).isEqualTo("2");
    assertThat(s.buttons().save()).isTrue();
    assertThat(s.buttons().submit()).isTrue();
    assertThat(s.buttons().delete()).isTrue();
    assertThat(s.buttons().copyLayers()).isTrue();
    assertThat(service.screen(5L, null, OTHER).buttons().save()).isFalse();
  }

  // ── Save ──

  @Test
  void saveIsRefusedWithoutGetEnableSave() {
    assertThatThrownBy(() -> service.save(5L, header(3L, List.of(10L), List.of()), OTHER))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.SAVE_REFUSED));
    verify(dao, never()).updateRegime(anyLong(), any(), anyLong(), anyString());
  }

  @Test
  void saveAddInsertsADraftWithOrgUnitsAndClientsAndNoAuditEvent() {
    when(dao.existingOrgUnits(List.of(10L))).thenReturn(List.of(10L));
    when(dao.existingClients(List.of("00001234"))).thenReturn(List.of("00001234"));
    when(dao.insertRegime(any(), eq("IDIR\\A"))).thenReturn(77L);
    when(reader.read(eq(77L), any(), anyBoolean())).thenReturn(view("DFT", NONE, "I", layer(null, "I", "")));

    Std505Requests.Result r = service.save(null, header(null, List.of(10L), List.of("00001234")), UPDATER);

    ArgumentCaptor<Std505Dao.HeaderValues> v = ArgumentCaptor.forClass(Std505Dao.HeaderValues.class);
    verify(dao).insertRegime(v.capture(), eq("IDIR\\A"));
    // Without approve authority the Ministry Default Standard is "N" whatever was sent.
    assertThat(v.getValue().mofDefaultStandardInd()).isEqualTo("N");
    verify(dao).insertOrgUnit(77L, 10L, "IDIR\\A");
    verify(dao).insertClient(77L, "00001234", "IDIR\\A");
    verifyNoInteractions(audit);
    assertThat(r.messages()).containsExactly("Save successful.");
  }

  @Test
  void saveValidatesBeforeWriting() {
    assertThatThrownBy(() -> service.save(5L, header(3L, List.of(), List.of()), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("sil.error.usr.required"));
    verify(dao, never()).updateRegime(anyLong(), any(), anyLong(), anyString());
  }

  @Test
  void saveChangeAuditsANonDraftRegimeAndSyncsOrgUnits() {
    given("SUB", SINGLE);
    when(dao.existingOrgUnits(List.of(20L))).thenReturn(List.of(20L));
    when(dao.orgUnitNos(5L)).thenReturn(List.of(10L));
    when(dao.updateRegime(eq(5L), any(), eq(3L), anyString())).thenReturn(1);

    service.save(5L, header(3L, List.of(20L), List.of()), UPDATER);

    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("SUB");
    assertThat(ev.getValue().description()).isEqualTo("Standard was modified.");
    assertThat(ev.getValue().regimeStatus()).isEqualTo("SUB");
    verify(dao).deleteOrgUnit(5L, 10L);
    verify(dao).insertOrgUnit(5L, 20L, "IDIR\\A");
    // An empty client list leaves the clients (legacy).
    verify(dao, never()).deleteClient(anyLong(), anyString());
  }

  @Test
  void saveOfAnFspLinkedRegimeKeepsTheStoredEffectiveDate() {
    Caller admin = Std505ButtonsTest.caller(Std505ButtonsTest.D10, ResultsRoles.SYSTEM_ADMIN);
    when(dao.linkedToFsp(5L)).thenReturn(true);
    when(dao.existingOrgUnits(any())).thenReturn(List.of(10L));
    when(dao.updateRegime(eq(5L), any(), eq(3L), anyString())).thenReturn(1);
    service.save(5L, header(3L, List.of(10L), List.of()), admin);
    ArgumentCaptor<Std505Dao.HeaderValues> v = ArgumentCaptor.forClass(Std505Dao.HeaderValues.class);
    verify(dao).updateRegime(eq(5L), v.capture(), eq(3L), anyString());
    assertThat(v.getValue().effectiveDate()).isNull();
    assertThat(v.getValue().mofDefaultStandardInd()).isEqualTo("Y");
  }

  @Test
  void aStaleSaveIsRefused() {
    when(dao.existingOrgUnits(any())).thenReturn(List.of(10L));
    when(dao.updateRegime(eq(5L), any(), eq(2L), anyString())).thenReturn(0);
    assertThatThrownBy(() -> service.save(5L, header(2L, List.of(10L), List.of()), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified"));
  }

  // ── Copy / Submit / Delete ──

  @Test
  void copyUsesTheUsersOrgUnitAndClientAndIsRefusedWithoutALayer() {
    when(dao.copy(5L, 10L, null, "IDIR\\A")).thenReturn(88L);
    when(reader.read(eq(88L), any(), anyBoolean())).thenReturn(view("DFT", SINGLE, "I", layer(1L, "I", "")));
    assertThat(service.copy(5L, UPDATER).standardsRegimeId()).isEqualTo(88L);
    given("DFT", NONE);
    assertThatThrownBy(() -> service.copy(5L, UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.COPY_REFUSED));
  }

  @Test
  void copyFromResults205UsesGet205CopyEnabled() {
    assertThatThrownBy(() -> service.copyFromReview(5L, VIEWER))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.COPY_REFUSED));
    when(dao.copy(5L, 10L, null, "IDIR\\A")).thenReturn(88L);
    when(reader.read(eq(88L), any(), anyBoolean())).thenReturn(view("DFT", SINGLE, "I", layer(1L, "I", "")));
    assertThat(service.copyFromReview(5L, APPROVER).standardsRegimeId()).isEqualTo(88L);
  }

  @Test
  void submitDelegatesWithTheScreensRevision() {
    service.submit(5L, new Std505Requests.Revision(3L), UPDATER);
    verify(decisions).submit(5L, 3L, UPDATER);
    assertThatThrownBy(() -> service.submit(5L, new Std505Requests.Revision(null), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified"));
  }

  @Test
  void deleteRemovesTheRegimeAndEveryAttachmentObjectAfterCommit() {
    when(regimes.attachments(5L)).thenReturn(List.of(
        new StandardsRegimeDao.AttachmentRow(1L, "a.pdf", "d", "PDF", "AAA", 0L),
        new StandardsRegimeDao.AttachmentRow(2L, "b.pdf", "d", "PDF", "BBB", 0L)));
    when(dao.removeRegime(5L, 3L)).thenReturn(1);
    Std505Requests.Result r = service.delete(5L, new Std505Requests.Revision(3L), UPDATER);
    verify(stored).deleteAfterCommit("AAA");
    verify(stored).deleteAfterCommit("BBB");
    assertThat(r.screen().regime()).isNull();
  }

  @Test
  void deleteIsRefusedWhenNotDraftOrReferenced() {
    when(dao.preApprovalOrFspRows(5L)).thenReturn(1L);
    assertThatThrownBy(() -> service.delete(5L, new Std505Requests.Revision(3L), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.DELETE_REFERENCED));
    given("SUB", SINGLE);
    assertThatThrownBy(() -> service.delete(5L, new Std505Requests.Revision(3L), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.DELETE_REFUSED));
    verify(dao, never()).removeRegime(anyLong(), anyLong());
  }

  // ── BGC ──

  static Std505Requests.Bgc bgc(Long rc) {
    return new Std505Requests.Bgc("cwh", "VM", "1", "", "", "", "", rc, 3L);
  }

  @Test
  void addBgcFormatsRefusesADuplicateAndBumpsTheRegime() {
    when(validateBgc.validate(any())).thenAnswer(i -> i.getArgument(0));
    service.saveBgc(5L, null, bgc(null), UPDATER);
    verify(dao).insertBgc(eq(5L), eq(new ca.bc.gov.nrs.results.api.search.bgc.BecFields("CWH", "vm", "1", "", "", "",
        "")), anyString());
    verify(dao).updateAuditInfo(5L, 3L, "IDIR\\A");
    when(dao.bgcExists(eq(5L), any())).thenReturn(true);
    assertThatThrownBy(() -> service.saveBgc(5L, null, bgc(null), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.error.usr.bgc.combination"));
  }

  @Test
  void aStaleRegimeRevisionRollsBackAChildEdit() {
    when(validateBgc.validate(any())).thenAnswer(i -> i.getArgument(0));
    Std505Requests.Bgc stale = new Std505Requests.Bgc("CWH", "vm", "", "", "", "", "", null, 2L);
    assertThatThrownBy(() -> service.saveBgc(5L, null, stale, UPDATER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_505_STDS_PROPOSAL", "UPDATE_AUDIT_INFO", "STANDARDS_REGIME"));
  }

  // ── Layers and species ──

  static Std505Requests.Layer layerReq(Long rc) {
    return new Std505Requests.Layer("1200", "2.0", "", "", "", "", "", "", "", "", rc, 3L);
  }

  @Test
  void saveLayerOnlyOnATabTheScreenOffers() {
    assertThatThrownBy(() -> service.saveLayer(5L, "4", layerReq(1L), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.LAYER_NOT_AVAILABLE));
    when(dao.updateLayer(eq(1L), eq(5L), eq("I"), any(), eq(1L), anyString())).thenReturn(1);
    service.saveLayer(5L, "I", layerReq(1L), UPDATER);
    verify(dao).updateLayer(eq(1L), eq(5L), eq("I"), any(), eq(1L), anyString());
    // A stale "add" of an existing layer is refused instead of creating a second one.
    assertThatThrownBy(() -> service.saveLayer(5L, "I", layerReq(null), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified"));
  }

  @Test
  void deleteLayerNeedsAnEmptyLayer() {
    when(dao.speciesCount(1L, "Y")).thenReturn(1);
    assertThatThrownBy(() -> service.deleteLayer(5L, "I", new Std505Requests.ChildRevision(1L, 3L), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.error.usr.no.pref.species.allowed.for.delete"));
  }

  @Test
  void convertSingleToMultiAndRefuseAMix() {
    when(dao.layerRefs(5L)).thenReturn(List.of(new Std505Dao.LayerRef(1L, "I")));
    service.convertLayers(5L, new Std505Requests.Revision(3L), UPDATER);
    verify(dao).recodeLayer(1L, "4", "IDIR\\A");
    verify(dao).insertEmptyLayer(5L, "1", "IDIR\\A");
    verify(dao).insertEmptyLayer(5L, "3", "IDIR\\A");
    verifyNoInteractions(audit);
    when(dao.layerRefs(5L)).thenReturn(List.of(new Std505Dao.LayerRef(1L, "I"), new Std505Dao.LayerRef(2L, "3")));
    assertThatThrownBy(() -> service.convertLayers(5L, new Std505Requests.Revision(3L), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.indeterminateLayer"));
  }

  @Test
  void convertMultiToSingleKeepsTheHighestLayer() {
    when(dao.layerRefs(5L)).thenReturn(List.of(new Std505Dao.LayerRef(11L, "1"), new Std505Dao.LayerRef(14L, "4"),
        new Std505Dao.LayerRef(12L, "2")));
    service.convertLayers(5L, new Std505Requests.Revision(3L), UPDATER);
    verify(dao).recodeLayer(14L, "I", "IDIR\\A");
    verify(dao).deleteLayerAndSpecies(11L);
    verify(dao).deleteLayerAndSpecies(12L);
  }

  @Test
  void copyLayersAbortsOnALayerWithData() {
    StandardsRegimeView v = view("APP", MULTI, "4", layer(14L, "4", "1200"));
    when(reader.read(eq(5L), eq("4"), anyBoolean())).thenReturn(v);
    when(dao.copyLayerTo(5L, 14L, "3", "IDIR\\A")).thenReturn(true);
    when(dao.copyLayerTo(5L, 14L, "2", "IDIR\\A")).thenReturn(false);
    Caller admin = Std505ButtonsTest.caller(Std505ButtonsTest.D10, ResultsRoles.SYSTEM_ADMIN);
    assertThatThrownBy(() -> service.copyLayers(5L, "4", new Std505Requests.CopyLayers(List.of("3", "2")), admin))
        .satisfies(e -> {
          RuleViolation r = ((BusinessRuleException) e).getViolations().get(0);
          assertThat(r.key()).isEqualTo("results.web.usr.database.record.layerRecordExists");
          assertThat(r.args()).containsExactly("2");
        });
    // APP regime: audited "Standard was modified." with action APP.
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(ev.capture());
    assertThat(ev.getValue().actionCode()).isEqualTo("APP");
    // The shown layer itself is not a target.
    assertThatThrownBy(() -> service.copyLayers(5L, "4", new Std505Requests.CopyLayers(List.of("4")), admin))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.LAYER_NOT_AVAILABLE));
  }

  @Test
  void addSpeciesAlreadyInTheOtherListNamesThatList() {
    when(dao.speciesRow(1L, "FD")).thenReturn(Map.of("PREFERRED_IND", "N"));
    Std505Requests.Species req = new Std505Requests.Species("FD", "", "1.5", null, 3L);
    assertThatThrownBy(() -> service.saveSpecies(5L, "I", true, req, UPDATER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("Acceptable"));
  }

  @Test
  void addSpeciesAppendsToTheListAndDeleteClosesTheGap() {
    when(dao.nextSpeciesOrder(1L, "Y")).thenReturn(3);
    when(dao.speciesRow(1L, "FD")).thenReturn(null);
    service.saveSpecies(5L, "I", true, new Std505Requests.Species("FD", "", "1.5", null, 3L), UPDATER);
    verify(dao).insertSpecies(eq(1L), eq("FD"), any(), eq(3), eq("Y"), eq("IDIR\\A"));

    when(dao.speciesRow(1L, "PL")).thenReturn(Map.of("SPECIES_ORDER", 2, "PREFERRED_IND", "Y"));
    when(dao.deleteSpecies(1L, "PL", "Y", 1L)).thenReturn(1);
    service.deleteSpecies(5L, "I", true, "PL", new Std505Requests.ChildRevision(1L, 3L), UPDATER);
    verify(dao).closeSpeciesGap(1L, "Y", 2, "IDIR\\A");
  }

  @Test
  void speciesNeedALayer() {
    given("DFT", NONE);
    assertThatThrownBy(() -> service.saveSpecies(5L, "I", true,
        new Std505Requests.Species("FD", "", "1", null, 3L), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.LAYER_REFUSED));
  }

  // ── Attachments ──

  @Test
  void newAttachmentStoresTheObjectThenTheRowWithoutBumpingTheRegime() {
    MockMultipartFile file = new MockMultipartFile("file", "plan.pdf", "application/pdf", new byte[] {1});
    when(uploads.check(any(), any())).thenReturn(new ScannedUpload("plan.pdf", "application/pdf", new byte[] {1}));
    when(dao.mimeTypeCode("pdf")).thenReturn("PDF");
    service.saveAttachment(5L, null, new Std505Requests.Attachment("Plan", null, 3L), file, UPDATER);
    verify(stored).putForNewRow(anyString(), any(), eq("application/pdf"), eq("plan.pdf"));
    verify(dao).insertAttachment(eq(5L), eq("plan.pdf"), eq("Plan"), eq("PDF"), anyString(), eq("IDIR\\A"));
    verify(dao, never()).updateAuditInfo(anyLong(), anyLong(), anyString());
  }

  @Test
  void aSixthAttachmentIsRefused() {
    List<StandardsRegimeDao.AttachmentRow> five = java.util.stream.LongStream.rangeClosed(1, 5)
        .mapToObj(i -> new StandardsRegimeDao.AttachmentRow(i, "a", "d", "PDF", "G" + i, 0L)).toList();
    when(regimes.attachments(5L)).thenReturn(five);
    MockMultipartFile file = new MockMultipartFile("file", "plan.pdf", "application/pdf", new byte[] {1});
    assertThatThrownBy(() -> service.saveAttachment(5L, null, new Std505Requests.Attachment("d", null, 3L), file,
        UPDATER)).satisfies(e -> assertThat(key(e)).isEqualTo("results.web.error.maxNumAttachments"));
    verifyNoInteractions(stored);
  }

  @Test
  void deleteAttachmentDeletesTheObjectAfterCommit() {
    when(regimes.attachments(5L)).thenReturn(List.of(new StandardsRegimeDao.AttachmentRow(7L, "a", "d", "PDF",
        "GUID7", 0L)));
    when(dao.deleteAttachment(7L, 5L, 0L)).thenReturn(1);
    service.deleteAttachment(5L, 7L, new Std505Requests.ChildRevision(0L, 3L), UPDATER);
    verify(stored).deleteAfterCommit("GUID7");
  }

  // ── RESULTS205 Save from RESULTS501 ──

  @Test
  void saveDatesNeedsGet205SaveEnabledAndValidates() {
    given("APP", SINGLE);
    assertThatThrownBy(() -> service.saveDates(5L, new Std505Requests.Dates("2026-01-01", "", 3L), UPDATER))
        .satisfies(e -> assertThat(key(e)).isEqualTo(Std505Service.SAVE_REFUSED));
    // The stored regime has no offsets: the "Regen" required rule of the full Save set fires.
    assertThatThrownBy(() -> service.saveDates(5L, new Std505Requests.Dates("2026-01-01", "2020-01-01", 3L),
        APPROVER)).isInstanceOf(BusinessRuleException.class);
    verify(dao, never()).updateDates(anyLong(), any(), any(), anyLong(), anyString());
  }

  @Test
  void saveDatesWritesOnlyTheDatesWithAuditOnANonDraftRegime() {
    StandardsRegimeView base = view("APP", SINGLE, "I", layer(1L, "I", ""));
    StandardsRegimeView.Header h = base.header();
    StandardsRegimeView.Header full = new StandardsRegimeView.Header(5L, "", "N", "", "", "", "", "APP", "", "", "",
        "Y", "3", "", "10", "", "", "", "", "IDIR\\S", "", "N", "", 3L);
    StandardsRegimeView v = new StandardsRegimeView(full, List.of(), base.orgUnits(), List.of(), List.of(),
        List.of(), SINGLE, "I", base.layer(), List.of(), List.of());
    when(reader.read(eq(5L), any(), anyBoolean())).thenReturn(v);
    when(dao.updateDates(5L, "2026-01-01", null, 3L, "IDIR\\A")).thenReturn(1);
    service.saveDates(5L, new Std505Requests.Dates("2026-01-01", "", 3L), APPROVER);
    verify(dao).updateDates(5L, "2026-01-01", null, 3L, "IDIR\\A");
    verify(audit).startEvent(any());
    assertThat(h.standardsRegimeId()).isEqualTo(5L);
    verify(dao, never()).updateRegime(anyLong(), any(), anyLong(), isNull());
  }
}
