package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.loaded;
import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.polygon;
import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.singleLayer;
import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.species;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.forestcover.ForestCoverDraft;
import ca.bc.gov.nrs.results.api.opening.forestcover.ForestCoverSaveResult;
import ca.bc.gov.nrs.results.api.opening.forestcover.ForestCoverWriter;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Dao.SuOption;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Polygon;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Species;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Stratum;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Views.SaveRequest;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Views.SaveResult;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Views.Screen;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;

/** Results321OpenForestCovEditAction handleGet / handleNew / handleSave on the opening write template. */
class Fc328ServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final long OPENING = 42L;
  private static final TombstoneKeyCheck KC =
      new TombstoneKeyCheck(OPENING, TombstoneKeys.ofOpeningId(OPENING), TombstoneKeys.ofOpeningId(OPENING));

  private Fc328Dao dao;
  private TombstoneService tombstones;
  private OpeningWriteSupport writes;
  private ForestCoverWriter writer;
  private Fc328Service s;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    dao = mock(Fc328Dao.class);
    tombstones = mock(TombstoneService.class);
    writes = mock(OpeningWriteSupport.class);
    writer = mock(ForestCoverWriter.class);
    ObjectProvider<ForestCoverWriter> provider = mock(ObjectProvider.class);
    when(provider.getObject()).thenReturn(writer);
    MessageSource messages = mock(MessageSource.class);
    when(messages.getMessage(anyString(), any(), anyString(), any())).thenAnswer(i -> i.getArgument(0));
    s = new Fc328Service(dao, tombstones, writes, provider, messages);

    status("APP");
    when(dao.openCategoryCode(OPENING)).thenReturn("FTML");
    when(dao.suOptions(OPENING)).thenReturn(List.of(new SuOption("501", "A"), new SuOption("502", "B")));
    when(writer.save(any(), anyString())).thenReturn(new ForestCoverSaveResult(List.of(900L), false));
  }

  private void status(String st) {
    Tombstone t = new Tombstone(TombstoneKeys.ofOpeningId(OPENING), st, "", "", "", "", "", "", "", "FTML", 3L,
        true, true);
    when(tombstones.requireViewable(eq(OPENING), any())).thenReturn(t);
    when(writes.begin(eq(OPENING), any(), any())).thenReturn(new OpeningWriteContext(OPENING, st, 3L, USER));
  }

  private static List<LayerRow> storedLayers(List<Species> species) {
    return Fc328Layers.fromDatabase(List.of(new Fc328Layers.Loaded("I", loaded("I", "61", species, List.of()))));
  }

  private static Polygon stored(String id, String no, String siSpecies) {
    return new Polygon(id, false, "2024-01-02", true, "501", "A", no, "12.5", "11", "2020", "", "", "", "18", "",
        "NP", "", siSpecies, "", "", false, List.of(), storedLayers(List.of(species("1", "FDI", "100"))));
  }

  private ForestCoverDraft savedDraft() {
    ArgumentCaptor<ForestCoverDraft> c = ArgumentCaptor.forClass(ForestCoverDraft.class);
    verify(writer).save(c.capture(), eq("IDIR\\JSMITH"));
    return c.getValue();
  }

  // ── load ──

  @Test
  void editIsPositionedOnTheAskedPolygon() {
    when(dao.forestCover(OPENING)).thenReturn(List.of(stored("10", "1", ""), stored("11", "2", "")));
    Screen sc = s.load(OPENING, 11L, USER);
    assertThat(sc.newForestCover()).isFalse();
    assertThat(sc.polygonIndex()).isEqualTo(1);
    assertThat(sc.polygons()).hasSize(2);
    assertThat(sc.locked()).isFalse();
    assertThat(sc.suOptions()).hasSize(2);
    verify(tombstones).requireViewable(OPENING, USER);
    assertThat(s.load(OPENING, 99L, USER).polygonIndex()).isZero();
  }

  @Test
  void editOfAnEmptyForestCoverShowsOneBlankPolygon() {
    when(dao.forestCover(OPENING)).thenReturn(List.of());
    Screen sc = s.load(OPENING, null, USER);
    assertThat(sc.polygons()).hasSize(1);
    assertThat(sc.polygons().get(0).forestCoverId()).isEmpty();
  }

  @Test
  void editIsLockedForRetiredAndAmalgamatedOpenings() {
    when(dao.forestCover(OPENING)).thenReturn(List.of(stored("10", "1", "")));
    status("RET");
    assertThat(s.load(OPENING, null, USER).locked()).isTrue();
    status("AMD");
    assertThat(s.load(OPENING, null, USER).locked()).isFalse();
  }

  @Test
  void newForestCoverStartsWithOneBlankPolygon() {
    when(dao.disturbanceExists(OPENING)).thenReturn(true);
    Screen sc = s.loadNew(OPENING, USER);
    assertThat(sc.newForestCover()).isTrue();
    assertThat(sc.polygons()).hasSize(1);
    Polygon p = sc.polygons().get(0);
    assertThat(p.added()).isTrue();
    assertThat(p.layers()).hasSize(5).allMatch(Fc328Layers::rowEmpty);
    assertThat(sc.locked()).isFalse();
    verify(dao, never()).forestCover(OPENING);
  }

  @Test
  void newForestCoverLocks() {
    assertThat(Fc328Locks.locked(true, "AMD", "FTML", true)).isTrue();
    assertThat(Fc328Locks.locked(true, "DFT", "FTML", true)).isTrue();
    assertThat(Fc328Locks.locked(true, "SUB", "FTML", true)).isTrue();
    assertThat(Fc328Locks.locked(true, "AMG", "FTML", true)).isTrue();
    assertThat(Fc328Locks.locked(true, "APP", "FTML", false)).isTrue();
    assertThat(Fc328Locks.locked(true, "APP", "NREQ", false)).isFalse();
    assertThat(Fc328Locks.locked(true, "RET", "FTML", true)).isFalse();
    assertThat(Fc328Locks.locked(false, "AMD", "FTML", false)).isFalse();
    assertThat(Fc328Locks.locked(false, "AMG", "FTML", true)).isTrue();
    assertThat(Fc328Locks.exhibitAApplies("FTWL")).isTrue();
    assertThat(Fc328Locks.exhibitAApplies("FTML")).isFalse();
    assertThat(Fc328Locks.exhibitAApplies("")).isFalse();
  }

  // ── save ──

  @Test
  void saveFollowsTheTemplateAndStaysOnTheScreen() {
    Polygon db = stored("10", "1", "FDI");
    when(dao.forestCover(OPENING)).thenReturn(List.of(db));
    SaveResult r = s.save(OPENING, new SaveRequest(KC, false, List.of(db), 0), USER);

    InOrder o = inOrder(writes, writer);
    o.verify(writes).begin(OPENING, KC, USER);
    o.verify(writer).save(any(), eq("IDIR\\JSMITH"));
    assertThat(r.messages()).extracting(UiMessage::text).containsExactly(Fc328Service.SAVE_SUCCESS);
    assertThat(r.screen().newForestCover()).isFalse();
    ForestCoverDraft d = savedDraft();
    assertThat(d.openingId()).isEqualTo(OPENING);
    ForestCoverDraft.Polygon p = d.polygons().get(0);
    assertThat(p.originalForestCoverId()).isEqualTo(10L);
    assertThat(p.standardsUnitId()).isEqualTo("A");
    assertThat(p.siteIndex()).isEqualByComparingTo("18");
    assertThat(p.treeSpeciesCode()).isEqualTo("FDI"); // layers unchanged: SI species kept
    assertThat(p.layers()).extracting(ForestCoverDraft.Layer::layerCode).containsExactly("I");
    assertThat(p.layers().get(0).species()).extracting(ForestCoverDraft.Species::treeSpeciesCode)
        .containsExactly("FDI");
  }

  @Test
  void existingPolygonNumberAndAreasAreReadOnly() {
    Polygon db = stored("10", "1", "");
    when(dao.forestCover(OPENING)).thenReturn(List.of(db));
    Polygon posted = new Polygon("10", false, "", false, "502", "Z", "HACK", "999", "998", "2020", "", "", "", "",
        "", "NP", "", "", "", "", false, List.of(), db.layers());
    s.save(OPENING, new SaveRequest(KC, false, List.of(posted), 0), USER);
    ForestCoverDraft.Polygon p = savedDraft().polygons().get(0);
    assertThat(p.polygonNo()).isEqualTo("1");
    assertThat(p.polygonArea()).isEqualByComparingTo("12.5");
    assertThat(p.polygonNetArea()).isEqualByComparingTo("11");
    assertThat(p.standardsUnitId()).isEqualTo("B"); // from the SU list, not the client
  }

  @Test
  void siSpeciesIsResetWhenTheLayersChanged() {
    Polygon db = stored("10", "1", "FDI");
    when(dao.forestCover(OPENING)).thenReturn(List.of(db));
    Polygon posted = db.withLayers(storedLayers(List.of(species("1", "PL", "100"))));
    s.save(OPENING, new SaveRequest(KC, false, List.of(posted), 0), USER);
    assertThat(savedDraft().polygons().get(0).treeSpeciesCode()).isNull();
  }

  @Test
  void staleForestCoverIsRecordModified() {
    when(dao.forestCover(OPENING)).thenReturn(List.of(stored("20", "1", "")));
    Polygon old = stored("10", "1", "");
    assertThatThrownBy(() -> s.save(OPENING, new SaveRequest(KC, false, List.of(old), 0), USER))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.modified2"));
    verify(writer, never()).save(any(), anyString());
  }

  @Test
  void anExistingForestCoverCannotGainPolygons() {
    Polygon db = stored("10", "1", "");
    when(dao.forestCover(OPENING)).thenReturn(List.of(db));
    Polygon extra = polygon("", "2", "2020", singleLayer(List.of(species("1", "FDI", "100"))));
    assertThatThrownBy(() -> s.save(OPENING, new SaveRequest(KC, false, List.of(db, extra), 0), USER))
        .isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void lockedStatusIsRefusedBeforeAnyCheck() {
    status("AMG");
    assertThatThrownBy(() -> s.save(OPENING, new SaveRequest(KC, false, List.of(stored("10", "1", "")), 0), USER))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo(Fc328Service.FORBIDDEN));
    verify(dao, never()).forestCover(OPENING);
  }

  @Test
  void newForestCoverForFtCategoryNeedsADisturbance() {
    when(dao.disturbanceExists(OPENING)).thenReturn(false);
    Polygon p = polygon("", "1", "2020", singleLayer(List.of(species("1", "FDI", "100"))));
    assertThatThrownBy(() -> s.save(OPENING, new SaveRequest(KC, true, List.of(p), 0), USER))
        .isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void formChecksStopTheSave() {
    when(dao.disturbanceExists(OPENING)).thenReturn(true);
    Polygon p = polygon("", "1", "", singleLayer(List.of()));
    assertThatThrownBy(() -> s.save(OPENING, new SaveRequest(KC, true, List.of(p), 0), USER))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).hasSize(2));
    verify(writer, never()).save(any(), anyString());
  }

  @Test
  void newForestCoverSavesEveryPolygonWithoutIdsAndKeepsTheirSiSpecies() {
    when(dao.disturbanceExists(OPENING)).thenReturn(true);
    when(dao.forestCover(OPENING)).thenReturn(List.of(stored("900", "1", "")));
    Polygon a = new Polygon("55", true, "", false, "", "", "1", "5", "", "2020", "", "", "", "20", "", "", "",
        "FDI", "", "", true, List.of(), singleLayer(List.of(new Species("10", "PL", "40", "", ""),
            new Species("2", "FDI", "60", "", ""))));
    Polygon b = polygon("", "2", "2021", singleLayer(List.of(species("1", "FDI", "100"))));
    SaveResult r = s.save(OPENING, new SaveRequest(KC, true, List.of(a, b), 1), USER);
    ForestCoverDraft d = savedDraft();
    assertThat(d.polygons()).hasSize(2);
    assertThat(d.polygons()).allMatch(p -> p.originalForestCoverId() == null);
    assertThat(d.polygons().get(0).treeSpeciesCode()).isEqualTo("FDI");
    assertThat(d.polygons().get(0).polygonArea()).isEqualByComparingTo(new BigDecimal("5"));
    // Exhibit A only for a WL category with one polygon
    assertThat(d.polygons().get(0).includeExhibitA()).isFalse();
    // species order as numbers: 2 before 10
    assertThat(d.polygons().get(0).layers().get(0).species()).extracting(ForestCoverDraft.Species::treeSpeciesCode)
        .containsExactly("FDI", "PL");
    assertThat(r.screen().newForestCover()).isFalse();
    assertThat(r.screen().polygonIndex()).isZero(); // one polygon re-read; index clamped
  }

  @Test
  void exhibitAWarningWhenTheWriterRenderedIt() {
    when(dao.openCategoryCode(OPENING)).thenReturn("FTWL");
    when(dao.disturbanceExists(OPENING)).thenReturn(true);
    when(writer.save(any(), anyString())).thenReturn(new ForestCoverSaveResult(List.of(900L), true));
    Polygon p = new Polygon("", true, "", false, "", "", "1", "5", "", "2020", "", "", "", "", "", "", "", "", "",
        "", true, List.of(), singleLayer(List.of(species("1", "FDI", "100"))));
    SaveResult r = s.save(OPENING, new SaveRequest(KC, true, List.of(p), 0), USER);
    assertThat(savedDraft().polygons().get(0).includeExhibitA()).isTrue();
    assertThat(r.messages()).extracting(UiMessage::text)
        .containsExactly(Fc328Service.SAVE_SUCCESS);
  }

  @Test
  void deletedAndSilvicultureTotalStemsAreNotWritten() {
    when(dao.disturbanceExists(OPENING)).thenReturn(true);
    List<LayerRow> rows = new ArrayList<>(singleLayer(List.of(species("1", "FDI", "100"))));
    List<Stratum> strata = new ArrayList<>(rows.get(0).strata());
    strata.set(1, new Stratum("S", true, false, "", "", "", "800", "", "", "", List.of(species("1", "PL", "")),
        List.of()));
    strata.set(2, new Stratum("V", false, true, "", "50", "", "", "", "", "", List.of(), List.of()));
    rows.set(0, new LayerRow(false, strata));
    s.save(OPENING, new SaveRequest(KC, true, List.of(polygon("", "1", "2020", rows)), 0), USER);
    List<ForestCoverDraft.Layer> layers = savedDraft().polygons().get(0).layers();
    assertThat(layers).extracting(ForestCoverDraft.Layer::layerCode).containsExactly("I", "S");
    assertThat(layers.get(1).totalStemsPerHa()).isNull();
  }

  @Test
  void emptySaveIsABadRequest() {
    when(dao.disturbanceExists(OPENING)).thenReturn(true);
    assertThatThrownBy(() -> s.save(OPENING, new SaveRequest(KC, true, List.of(), 0), USER))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
