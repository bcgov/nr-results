package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Formats.nz;

import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS321 Forest Cover Detail ({@code Results321OpenForestCovAction}: handleGet, setListItemIndex,
 * the VCR pager, handleGetLayers / setLayerFlags; form {@code Results321OpenForestCovForm}). Spec:
 * docs/legacy/screens.md "F321", plsql-catalog RESULTS_321_OPEN_FOREST_COV / RESULTS_321_SUB_*.
 */
@Service
public class Fc321Service {

  /** The screen entry action. */
  public static final String SCREEN = "RESULTS321OPENFORESTCOVACTION";

  /**
   * {@code Results321OpenForestCovForm.initLayers}: the 11 layer sections in screen order,
   * {@code {description, code}}.
   */
  static final List<String[]> LAYERS = List.of(
      new String[] {"Inventory Layer", "I"},
      new String[] {"Mature", "1"},
      new String[] {"Silviculture Layer 1 - uneven aged", "1S"},
      new String[] {"Pole", "2"},
      new String[] {"Silviculture Layer 2 - uneven aged", "2S"},
      new String[] {"Sapling", "3"},
      new String[] {"Silviculture Layer 3 - uneven aged", "3S"},
      new String[] {"Regen", "4"},
      new String[] {"Silviculture Layer 4 - uneven aged", "4S"},
      new String[] {"Silviculture Layer - even aged", "S"},
      new String[] {"Veteran", "V"});

  private final Fc321Dao dao;
  private final TombstoneService tombstones;
  private final WebadeActions webade;

  public Fc321Service(Fc321Dao dao, TombstoneService tombstones, WebadeActions webade) {
    this.dao = dao;
    this.tombstones = tombstones;
    this.webade = webade;
  }

  /**
   * The polygon list and one polygon's detail.
   *
   * @param landStatusDate the archived forest cover's day (330 / 329 Details), blank = current
   * @param forestCoverId  position the pager on this polygon (320 row Details, legacy
   *                       {@code setListItemIndex}); wins over {@code index}
   * @param index          the pager offset (first / prev / next / last), default 0
   * @param expectedCount  the list size the pager was on (legacy {@code listSize}), to detect a
   *                       changed result set; null on entry
   */
  @Transactional(readOnly = true)
  public Fc321Detail get(long openingId, String landStatusDate, Long forestCoverId, Integer index,
      Integer expectedCount, UserContext user) {
    Tombstone t = tombstones.requireViewable(openingId, user);
    LocalDate day = Fc321Formats.landStatusDay(landStatusDate);
    // GET: current branch when no date or RESULTS_GET_FOREST_COVER_IND = 'C', else the archive (also when NULL).
    boolean historical = day != null && !"C".equals(dao.forestCoverInd(openingId, day));
    LocalDate readDay = historical ? day : null;
    List<Fc321Detail.Polygon> polygons = dao.polygons(openingId, readDay);
    boolean editEnabled = editEnabled(t.openingStatusCode(), day != null,
        webade.can(Fc320Service.FC_SAVE_ACTION) && t.editEnabled());
    String dateText = day == null ? "" : day.toString();

    if (polygons.isEmpty()) {
      // "No records found." (results.web.error.usr.noRecord): the non-tombstone data is cleared.
      return new Fc321Detail(dateText, historical, List.of(), -1, false, editEnabled, List.of(), emptyLayers());
    }

    int requested = index == null ? 0 : index;
    boolean changed = resultSetChanged(requested, expectedCount, polygons.size());
    int at = position(polygons, forestCoverId, requested);
    long fcId = polygons.get(at).forestCoverId();
    List<Fc321Detail.LayerValues> values = dao.layers(openingId, fcId, readDay);
    List<Fc321Detail.Species> species = dao.species(openingId, fcId, readDay);
    List<Fc321Detail.DamageAgent> damage = dao.damageAgents(openingId, fcId, readDay);
    return new Fc321Detail(dateText, historical, polygons, at, changed, editEnabled,
        dao.nonMappedAreas(openingId, fcId, readDay), layers(values, species, damage));
  }

  /**
   * handleGet: "The result set has changed since your last transaction." when the pager offset is
   * past the list, or a pager action ran with a list size different from the one shown.
   */
  static boolean resultSetChanged(int index, Integer expectedCount, int size) {
    if (index > size) return true;
    return expectedCount != null && expectedCount != size;
  }

  /**
   * The polygon shown: the one whose id matches (setListItemIndex), else the pager offset. An
   * offset past the end shows the first polygon (legacy failed there with an exception).
   */
  static int position(List<Fc321Detail.Polygon> polygons, Long forestCoverId, int index) {
    if (forestCoverId != null) {
      // setListItemIndex keeps the LAST match (it does not break out of the loop).
      int found = -1;
      for (int i = 0; i < polygons.size(); i++) {
        if (polygons.get(i).forestCoverId() == forestCoverId) found = i;
      }
      if (found >= 0) return found;
    }
    return index < 0 || index >= polygons.size() ? 0 : index;
  }

  /**
   * {@code getSaveFCEnabled} (321): the opening is loaded, its status is not AMG or RET, this is the
   * current forest cover (no land status date), and {@code getSaveEnabled} for
   * RESULTS321OPENFORESTCOVEDITACTION/Save (WebADE action + opening security).
   */
  static boolean editEnabled(String status, boolean landStatusDateGiven, boolean saveEnabled) {
    String s = nz(status).trim().toUpperCase(Locale.ROOT);
    return !Fc321Formats.NO_FC_EDIT_STATUSES.contains(s) && !landStatusDateGiven && saveEnabled;
  }

  /**
   * The 11 layer sections: {@code setLayerFlags} shows a section when any species, layer or damage
   * row has its code (case-insensitive); {@code results321Layer.jsp} prints the rows whose code
   * equals it.
   */
  static List<Fc321Detail.Layer> layers(List<Fc321Detail.LayerValues> values, List<Fc321Detail.Species> species,
      List<Fc321Detail.DamageAgent> damage) {
    List<Fc321Detail.Layer> out = new ArrayList<>();
    for (String[] l : LAYERS) {
      String code = l[1];
      boolean show = any(values, Fc321Detail.LayerValues::forestLayer, code)
          || any(species, Fc321Detail.Species::forestLayer, code)
          || any(damage, Fc321Detail.DamageAgent::forestLayer, code);
      out.add(new Fc321Detail.Layer(code, l[0], show,
          values.stream().filter(v -> code.equals(v.forestLayer())).toList(),
          species.stream().filter(s -> code.equals(s.forestLayer())).toList(),
          damage.stream().filter(d -> code.equals(d.forestLayer())).toList()));
    }
    return out;
  }

  private static <T> boolean any(List<T> rows, Function<T, String> layer, String code) {
    return rows.stream().anyMatch(r -> code.equalsIgnoreCase(layer.apply(r)));
  }

  private static List<Fc321Detail.Layer> emptyLayers() {
    return layers(List.of(), List.of(), List.of());
  }
}
