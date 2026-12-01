package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.forestcover.ForestCoverSaveResult;
import ca.bc.gov.nrs.results.api.opening.forestcover.ForestCoverWriter;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Polygon;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Views.SaveRequest;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Views.SaveResult;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Views.Screen;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS328 Forest Cover Edit (legacy {@code Results321OpenForestCovEditAction} / {@code ...EditForm};
 * docs/legacy/screens.md "F328 Forest Cover Edit", business-rules-java.md "Forest cover (320 / 321 / 321-edit /
 * 329)" and "Forest cover save pipeline"). Load is {@code handleGet} (Edit from 321) or {@code handleNew} (New Forest
 * Cover from 320); the structural edits are client-side; Save follows docs/opening-writes.md, runs the form checks
 * and hands the whole forest cover to the {@link ForestCoverWriter} (the {@code ForestCoverStore.put} pipeline).
 *
 * <p>Register R7-style fix: legacy had no stale check, so a save over a forest cover another user had saved since
 * (which renumbers every polygon) silently replaced it. An existing forest cover's polygons must now still be the
 * stored ones, else "record modified".
 */
@Service
public class Fc328Service {

  static final String FORBIDDEN = "results.error.forbidden";
  static final String SAVE_SUCCESS = "results.web.warning.save.success";

  private final Fc328Dao dao;
  private final TombstoneService tombstones;
  private final OpeningWriteSupport writes;
  private final ObjectProvider<ForestCoverWriter> writer;
  private final MessageSource messages;

  public Fc328Service(Fc328Dao dao, TombstoneService tombstones, OpeningWriteSupport writes,
      ObjectProvider<ForestCoverWriter> writer, MessageSource messages) {
    this.dao = dao;
    this.tombstones = tombstones;
    this.writes = writes;
    this.writer = writer;
    this.messages = messages;
  }

  /** Edit from RESULTS321: every polygon of the current forest cover, positioned on {@code forestCoverId}. */
  public Screen load(long openingId, Long forestCoverId, UserContext user) {
    Tombstone t = tombstones.requireViewable(openingId, user);
    return screen(openingId, false, t.openingStatusCode(), forestCoverId == null ? "" : forestCoverId.toString(),
        0);
  }

  /**
   * New Forest Cover from RESULTS320 ({@code handleNew}): a new forest cover whose first polygon is blank
   * ({@code getCurrentPolygon} adds one to an empty forest cover), with the opening's SUs.
   */
  public Screen loadNew(long openingId, UserContext user) {
    Tombstone t = tombstones.requireViewable(openingId, user);
    String category = dao.openCategoryCode(openingId);
    boolean locked = Fc328Locks.locked(true, t.openingStatusCode(), category, dao.disturbanceExists(openingId));
    return new Screen(openingId, true, nz(t.openingStatusCode()), category, Fc328Locks.exhibitAApplies(category),
        locked, dao.suOptions(openingId), List.of(blankPolygon()), 0);
  }

  /**
   * Save Forest Cover. Template (docs/opening-writes.md §3): key check and write fence, the status locks, the form
   * checks (all messages, legacy order), then the writer (the PL/SQL validation and apply) in this transaction, and
   * the re-read screen. Legacy stayed on RESULTS328 after a save, on the same polygon.
   */
  @Transactional
  public SaveResult save(long openingId, SaveRequest req, UserContext user) {
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    String category = dao.openCategoryCode(openingId);
    boolean newFc = req.newForestCover();
    boolean disturbance = newFc && dao.disturbanceExists(openingId);
    if (Fc328Locks.locked(newFc, op.openingStatusCode(), category, disturbance)) {
      throw new BusinessRuleException(RuleViolation.error(FORBIDDEN));
    }
    if (req.polygons().isEmpty()) {
      // Legacy always had a polygon (getCurrentPolygon added one); an empty save would delete the forest cover.
      throw new IllegalArgumentException("polygons must not be empty");
    }

    List<Polygon> stored = newFc ? List.of() : dao.forestCover(openingId);
    if (!newFc) requireSamePolygons(stored, req.polygons());
    Map<String, Polygon> storedById = new HashMap<>();
    stored.forEach(p -> storedById.put(p.forestCoverId(), p));

    Map<String, String> suLabels = new HashMap<>();
    dao.suOptions(openingId).forEach(o -> suLabels.put(o.stockingStandardUnitId(), o.standardsUnitId()));
    boolean exhibitAAllowed = Fc328Locks.exhibitAApplies(category) && req.polygons().size() == 1;

    List<Polygon> polygons = new ArrayList<>();
    for (Polygon p : req.polygons()) {
      polygons.add(prepare(p, newFc, storedById.get(p.forestCoverId()), suLabels, exhibitAAllowed));
    }

    List<RuleViolation> violations = Fc328FormRules.validate(polygons);
    if (!violations.isEmpty()) throw new BusinessRuleException(violations);

    List<Polygon> toSave = new ArrayList<>();
    for (Polygon p : polygons) {
      toSave.add(resetTreeSpecies(p, storedById.get(p.forestCoverId())));
    }
    ForestCoverSaveResult result = writer.getObject().save(Fc328Drafts.draft(openingId, toSave), user.userId());

    List<UiMessage> msgs = new ArrayList<>();
    msgs.add(UiMessage.info(text(SAVE_SUCCESS)));
    // Legacy added "Map is being rendered, it may take 5 to 10 minutes..." (exhibit.waiting) when Exhibit A
    // spatial was copied; the maps are live now (RESULTS336, phase 10), so the geometry shows at once.
    // handleGet: the saved forest cover (no longer "new"); the polygon index is kept (setForestCoverId finds no
    // polygon with the pre-save id, every id being new).
    Screen fresh = screen(openingId, false, op.openingStatusCode(), "", req.polygonIndex());
    return new SaveResult(fresh, msgs);
  }

  private Screen screen(long openingId, boolean newFc, String status, String forestCoverId, int index) {
    String category = dao.openCategoryCode(openingId);
    boolean locked = Fc328Locks.locked(newFc, status, category, false);
    List<Polygon> polygons = new ArrayList<>(dao.forestCover(openingId));
    if (polygons.isEmpty()) polygons.add(blankPolygon()); // getCurrentPolygon on an empty forest cover
    int at = index >= 0 && index < polygons.size() ? index : 0;
    for (int i = 0; i < polygons.size(); i++) {
      if (!forestCoverId.isEmpty() && polygons.get(i).forestCoverId().equals(forestCoverId)) at = i;
    }
    return new Screen(openingId, newFc, nz(status), category, Fc328Locks.exhibitAApplies(category), locked,
        dao.suOptions(openingId), polygons, at);
  }

  /**
   * An existing forest cover saves the polygons it was loaded with (Add / Delete Polygon are new-forest-cover only):
   * the same FOREST_COVER_IDs as stored, or, when nothing is stored, the one blank polygon the screen added.
   */
  static void requireSamePolygons(List<Polygon> stored, List<Polygon> posted) {
    List<String> a = stored.stream().map(Polygon::forestCoverId).sorted().toList();
    List<String> b = posted.stream().map(Polygon::forestCoverId).sorted().toList();
    boolean blankOnly = stored.isEmpty() && posted.size() == 1 && posted.get(0).forestCoverId().isEmpty();
    if (!a.equals(b) && !blankOnly) throw new BusinessRuleException(RevisionCheck.modified2());
  }

  /**
   * The server-owned values of a posted polygon: SU label ({@code setStockingStandardUnitId} via
   * {@code getStandardUnitForStockingStandard}, blank when not the opening's), the read-only polygon number / gross /
   * net area of an existing forest cover, the matrix normalized, Include Exhibit A only where the checkbox was
   * enabled (category ending WL, one polygon; reset() made it "N" otherwise), and no id on a new forest cover.
   */
  static Polygon prepare(Polygon p, boolean newFc, Polygon stored, Map<String, String> suLabels,
      boolean exhibitAAllowed) {
    String label = suLabels.getOrDefault(p.stockingStandardUnitId(), "");
    String no = p.polygonNo();
    String area = p.polygonArea();
    String net = p.polygonNetArea();
    if (!newFc && stored != null) {
      no = stored.polygonNo();
      area = stored.polygonArea();
      net = stored.polygonNetArea();
    } else if (newFc) {
      net = "";
    }
    Polygon out = p.withServerValues(label, no, area, net, exhibitAAllowed && p.includeExhibitA())
        .withLayers(Fc328Layers.normalize(p.layers()));
    if (newFc && !out.forestCoverId().isEmpty()) {
      out = new Polygon("", true, out.lastActionDate(), out.hasComment(), out.stockingStandardUnitId(),
          out.standardsUnitId(), out.polygonNo(), out.polygonArea(), out.polygonNetArea(), out.referenceYear(),
          out.reserveTypeCode(), out.reserveObjectiveCode(), out.siteClassCode(), out.siteIndex(),
          out.siteIndexSourceCode(), out.stockingStatusCode(), out.stockingTypeCode(), out.treeSpeciesCode(),
          out.treeCoverPatternCode(), out.reEntryYear(), out.includeExhibitA(), out.nonMappedAreas(), out.layers());
    }
    return out;
  }

  /**
   * {@code resetTreeSpeciesCode}: when the polygon's inventory / silviculture layers differ from what was loaded,
   * the SI species is saved blank. Legacy compared only the polygon on screen, against the polygon on screen at load
   * time (so a new forest cover always lost its SI species); here every stored polygon is compared with its stored
   * layers and a new polygon keeps what was entered (register: report).
   */
  static Polygon resetTreeSpecies(Polygon p, Polygon stored) {
    if (stored == null || p.treeSpeciesCode().isEmpty()) return p;
    String before = Fc328Layers.speciesState(stored.layers());
    String after = Fc328Layers.speciesState(p.layers());
    return Objects.equals(before, after) ? p : p.withTreeSpeciesCode("");
  }

  /** {@code new ForestCoverPolygon()} with {@code setIsNew(true)}: blank, the five layer rows empty. */
  static Polygon blankPolygon() {
    return new Polygon("", true, "", false, "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", false,
        List.of(), Fc328Layers.normalize(List.of()));
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
