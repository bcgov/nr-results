package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.GEOM;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.act;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.d;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.dist;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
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
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.geometry.GeoAudit;
import ca.bc.gov.nrs.results.api.geometry.GeoTable;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuTolerance;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316Dao;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Dao;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityDao.AtuInfo;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.PlantRow;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** PROCESS_DISTURBANCE / PROCESS_SILVICULTURE: writes, audit events, flags, abort messages, spatial-only. */
class XmlActivityProcessorTest {

  private final XmlActivityDao dao = mock(XmlActivityDao.class);
  private final AtuStore store = mock(AtuStore.class);
  private final AtuReader reader = mock(AtuReader.class);
  private final Dist316Dao distDao = mock(Dist316Dao.class);
  private final Act317Dao plantDao = mock(Act317Dao.class);
  private final CboaMaintenance cboa = mock(CboaMaintenance.class);
  private final AuditService audit = mock(AuditService.class);
  private final GeoAudit geoAudit = mock(GeoAudit.class);
  private final XmlActivityValidator validator = new XmlActivityValidator(dao, mock(AtuDao.class), distDao, plantDao,
      mock(AtuTolerance.class), cboa);
  private final XmlActivityProcessor processor =
      new XmlActivityProcessor(dao, validator, store, reader, distDao, plantDao, cboa, audit, geoAudit);
  private final UserContext user = new UserContext("BCEID\\SUBMITTER", null, false, null, "", "", "");
  private final XmlOpeningWork w = work("");

  @BeforeEach
  void setUp() {
    when(dao.atu(anyLong())).thenReturn(Optional.empty());
    when(dao.nextSeqNo(OPENING)).thenReturn(3L);
    when(dao.disturbanceMeasurementCodes(anyString())).thenReturn(List.of("HA"));
    when(dao.updateDisturbance(any(), any(), any(), any(), anyString())).thenReturn(1);
    when(reader.find(anyLong())).thenReturn(Optional.empty());
    when(plantDao.openingOfAtu(anyLong())).thenReturn(OPENING);
    when(dao.geometryRevision(anyLong())).thenReturn(null); // Mockito would answer 0L
  }

  private List<String> messages() {
    return texts(w.messages());
  }

  @Test
  void disturbanceInsert() {
    SilvicRow r = dist(101L).build();
    when(distDao.cboaId(OPENING, "A12345", " ", "1")).thenReturn(55L);
    processor.processDisturbances(w, List.of(r), user);
    assertThat(messages()).isEmpty();
    ArgumentCaptor<AuditEventRequest> e = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit).startEvent(e.capture());
    assertThat(e.getValue().actionCode()).isEqualTo("ES");
    assertThat(e.getValue().description()).isEqualTo("Creating Disturbance Activity: Activity Id = 101");
    assertThat(e.getValue().xmlSubmissionId()).isEqualTo(XmlActivityFixtures.SUBMISSION);
    verify(dao).insertDisturbance(r, 3L, d("10.0"), "Y", null, LocalDate.of(2025, 6, 1), "HA", 55L,
        "BCEID\\SUBMITTER");
    verify(audit).record(eq("ACTIVITY_TREATMENT_UNIT"), eq("I"), isNull(), any());
    verify(cboa).reconcile(OPENING, null, user);
    assertThat(w.processedSilvOrDisturbance).isTrue();
  }

  @Test
  void disturbanceMeasurementCodeMustBeUnique() {
    when(dao.disturbanceMeasurementCodes("CLEAR")).thenReturn(List.of());
    processor.processDisturbances(w, List.of(dist(101L).build(), dist(102L).build()), user);
    assertThat(messages()).containsExactly("L|No Records Found on table SILV_ACTIVITY_XREF in"
        + " RESULTS_PROCESS_XML.PROCESS_DISTURBANCE package/procedure");
    verify(dao, never()).insertDisturbance(any(), anyLong(), any(), any(), any(), any(), any(), any(), any());
    verify(cboa, never()).reconcile(anyLong(), any(), any());
    when(dao.disturbanceMeasurementCodes("CLEAR")).thenReturn(List.of("HA", "M2"));
    XmlOpeningWork w2 = work("");
    processor.processDisturbances(w2, List.of(dist(101L).build()), user);
    assertThat(texts(w2.messages())).containsExactly("L|Multiple records were found in table SILV_ACTIVITY_XREF when"
        + " expecting an exact fetch by RESULTS_PROCESS_XML.PROCESS_DISTURBANCE package/procedure.");
  }

  @Test
  void disturbanceUpdateStaleRow() {
    when(dao.lockRow(101L)).thenReturn(Map.of("REVISION_COUNT", 4L));
    when(dao.updateDisturbance(any(), any(), any(), eq(4L), anyString())).thenReturn(0);
    processor.processDisturbances(w, List.of(dist(101L).set(x -> x.action = "U").build()), user);
    assertThat(messages()).containsExactly(
        "L|The record in table ACTIVITY_TREATMENT_UNIT has been previously modified by another user.");
  }

  @Test
  void spatialOnlyDisturbanceOnlyWritesItsGeometry() {
    when(dao.atu(101L)).thenReturn(Optional.of(new AtuInfo("DN", "Y")));
    SilvicRow r = dist(101L).set(x -> {
      x.action = "U";
      x.file = null;
      x.cp = null;
      x.block = null;
      x.dcode = null;
      x.phase = null;
      x.start = null;
      x.geometry = GEOM;
    }).build();
    processor.processDisturbances(w, List.of(r), user);
    verify(dao, never()).updateDisturbance(any(), any(), any(), any(), any());
    verify(dao).insertGeometry(101L, GEOM, r.meta(), "BCEID\\SUBMITTER");
    verify(geoAudit).inserted(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, 101L);
    verify(cboa, never()).reconcile(anyLong(), any(), any());
    assertThat(w.processedSilvOrDisturbance).isFalse();
  }

  @Test
  void activityInsertGoesThroughTheAtuCoreWithAuditingOff() {
    SilvicRow r = act(100L).set(x -> {
      x.obj1 = null;
      x.obj2 = "FD";
      x.obj3 = "FB";
      x.cost = d("900");
    }).build();
    processor.processSilviculture(w, List.of(r), List.of(), user);
    assertThat(messages()).isEmpty();
    InOrder o = inOrder(audit, store);
    ArgumentCaptor<AuditEventRequest> e = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(e.capture());
    o.verify(audit).stop();
    ArgumentCaptor<AtuDraft> draft = ArgumentCaptor.forClass(AtuDraft.class);
    o.verify(store).add(draft.capture(), eq(user), eq(100L));
    assertThat(e.getValue().description()).isEqualTo("Inserting Activity: Activity Id = 100, Activity Base = 'SP'");
    AtuDraft dft = draft.getValue();
    assertThat(dft.revisionCount()).isEqualTo(1L);
    assertThat(dft.value(AtuColumn.OPENING_ID)).isEqualTo(OPENING);
    assertThat(dft.pa(AtuPa.OBJECTIVE_CODE_1)).isEqualTo("FD");
    assertThat(dft.pa(AtuPa.OBJECTIVE_CODE_2)).isEqualTo("FB");
    assertThat(dft.isPaSet(AtuPa.OBJECTIVE_CODE_3)).isFalse();
    assertThat(dft.pa(AtuPa.TREATMENT_COST)).isEqualTo(d("900"));
    assertThat(dft.value(AtuColumn.RESULTS_SUBMISSION_ID)).isEqualTo(XmlActivityFixtures.SUBMISSION);
    assertThat(w.processedSilvOrDisturbance).isTrue();
  }

  @Test
  void atuCoreErrorIsTheLegacyErrorString() {
    doThrow(new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.modified2")))
        .when(store).add(any(), any(), any());
    processor.processSilviculture(w, List.of(act(100L).build(), act(101L).build()), List.of(), user);
    assertThat(messages()).containsExactly("L|results.web.usr.database.record.modified2;");
    verify(store).add(any(), any(), eq(100L));
    verify(store, never()).add(any(), any(), eq(101L));
  }

  @Test
  void existingGeometryIsChangedWithItsAudit() {
    when(dao.geometryRevision(100L)).thenReturn(2L);
    when(dao.geometryChanged(100L, GEOM)).thenReturn(true);
    processor.processSilviculture(w, List.of(act(100L).set(x -> x.geometry = GEOM).build()), List.of(), user);
    verify(dao).updateGeometry(eq(100L), eq(GEOM), any(), eq("BCEID\\SUBMITTER"), eq(2L));
    verify(geoAudit).updated(eq(GeoTable.ACTIVITY_TREATMENT_GEOMETRY), eq(100L), any(), any(), eq(true));
  }

  @Test
  void plantingUpdateReplacesTheStockAndSplitsVegLots() {
    SilvicRow r = act(100L).set(x -> {
      x.action = "U";
      x.base = "PL";
    }).build();
    when(plantDao.deleteStock(100L, "Y")).thenReturn(List.of(Map.of("X", 1)));
    PlantRow seed = new PlantRow(100L, "60123", "FDI", d("10"), d("2"), "Y", "BCEID\\SUBMITTER");
    PlantRow veg = new PlantRow(100L, "V0001", "PLI", d("5"), null, "N", "BCEID\\SUBMITTER");
    processor.processSilviculture(w, List.of(r), List.of(seed, veg), user);
    assertThat(messages()).isEmpty();
    verify(audit).record(eq("PLANTING_RSLT"), eq("D"), any(), isNull());
    verify(store).refreshActualPlanted(100L, null, user);
    ArgumentCaptor<Act317Dao.NewStock> stock = ArgumentCaptor.forClass(Act317Dao.NewStock.class);
    verify(plantDao, org.mockito.Mockito.times(2)).insertStock(stock.capture(), eq("BCEID\\SUBMITTER"));
    assertThat(stock.getAllValues().get(0).seedlot()).isEqualTo("60123");
    assertThat(stock.getAllValues().get(1).vegLot()).isEqualTo("V0001");
    assertThat(stock.getAllValues().get(1).seedlot()).isNull();
    assertThat(stock.getAllValues().get(1).cbst()).isEqualTo("N");
    verify(store, org.mockito.Mockito.times(2)).refreshActualPlanted(100L, "Y", user);
  }

  @Test
  void plantingBeyondLimitAndToleranceAbort() {
    SilvicRow r = act(100L).set(x -> x.base = "PL").build();
    processor.processSilviculture(w, List.of(r),
        List.of(new PlantRow(100L, "60123", "FDI", d("10"), d("11"), "Y", "U")), user);
    assertThat(messages()).containsExactly(
        "L|The Beyond Transfer Limit can not be greater than the Numbers of Trees Planted.");

    XmlOpeningWork w2 = work("");
    when(dao.atu(100L)).thenReturn(Optional.of(new AtuInfo("PL", "Y")));
    when(plantDao.nar(OPENING)).thenReturn(d("1"));
    processor.processSilviculture(w2, List.of(r), List.of(new PlantRow(100L, "60123", "FDI", d("3001"), null, "Y",
        "U")), user);
    assertThat(texts(w2.messages())).containsExactly("L|Total trees reported exceeds density tolerance limit.");
  }

  @Test
  void plantingOfAnActivityThatIsNowSpatialOnlyIsSkipped() {
    // Kept legacy: re-tested after the insert, a new activity with geometry and no objectives / funding is spatial-only.
    SilvicRow r = act(100L).set(x -> {
      x.base = "PL";
      x.obj1 = null;
      x.fund = null;
      x.geometry = GEOM;
    }).build();
    when(dao.atu(100L)).thenReturn(Optional.empty(), Optional.of(new AtuInfo("PL", "N")));
    processor.processSilviculture(w, List.of(r), List.of(new PlantRow(100L, "60123", "FDI", d("10"), null, "Y",
        "U")), user);
    verify(store).add(any(), any(), eq(100L));
    verify(plantDao, never()).insertStock(any(), any());
  }

  @Test
  void objectivesAreCompacted() {
    assertThat(XmlActivityProcessor.compactObjectives(null, "B", "C")).containsExactly("B", "C", null);
    assertThat(XmlActivityProcessor.compactObjectives("A", null, "C")).containsExactly("A", "C", null);
    assertThat(XmlActivityProcessor.compactObjectives(null, null, "C")).containsExactly("C", null, null);
    assertThat(XmlActivityProcessor.compactObjectives(null, "B", null)).containsExactly("B", null, null);
    assertThat(XmlActivityProcessor.compactObjectives("A", "B", "C")).containsExactly("A", "B", "C");
  }
}
