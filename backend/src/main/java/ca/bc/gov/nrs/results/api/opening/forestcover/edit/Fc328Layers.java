package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Stratum;
import java.util.ArrayList;
import java.util.List;

/**
 * The layer matrix rules of RESULTS328 ({@code ForestCoverPolygon} / {@code Layer} / {@code ForestCoverLayer};
 * docs/legacy/business-rules-java.md §9 "Java object model": {I,S,V},{1,1S,V},{2,2S,V},{3,3S,V},{4,4S,V}).
 * Emptiness decides what the screen shows, what {@code validate} checks and what {@code ForestCoverStore} writes:
 *
 * <ul>
 *   <li>stratum {@code isEmptyIgnoreNew}: no species, no damage agents, no values and not loaded (layerId)</li>
 *   <li>stratum {@code isEmpty}: not added and {@code isEmptyIgnoreNew}</li>
 *   <li>row {@code isEmptyIgnoreNew}: every stratum {@code isEmpty}; row {@code isEmpty}: not added and that</li>
 * </ul>
 */
final class Fc328Layers {

  static final int ROWS = 5;
  static final int STRATA = 3;
  static final int INVENTORY = 0;
  static final int SILVICULTURE = 1;
  static final int VETERAN = 2;

  /** {@code Layer.layerCodes}: the positional FOREST_COVER_LAYER_CODE of each cell. */
  static final String[][] CODES = {
      {"I", "S", "V"},
      {"1", "1S", "V"},
      {"2", "2S", "V"},
      {"3", "3S", "V"},
      {"4", "4S", "V"}
  };

  private Fc328Layers() {}

  static boolean stratumEmptyIgnoreNew(Stratum s) {
    return s.species().isEmpty() && s.damageAgents().isEmpty() && s.crownClosure().isEmpty()
        && s.basalArea().isEmpty() && s.totalStems().isEmpty() && s.totalWellSpaced().isEmpty()
        && s.wellSpaced().isEmpty() && s.freeGrowingStems().isEmpty() && s.layerId().isEmpty();
  }

  static boolean stratumEmpty(Stratum s) {
    return !s.added() && stratumEmptyIgnoreNew(s);
  }

  /** {@code Layer.isEmptyIgnoreNew}: every stratum empty (a stratum's own {@code isNew} still counts). */
  static boolean rowEmptyIgnoreNew(LayerRow r) {
    return r.strata().stream().allMatch(Fc328Layers::stratumEmpty);
  }

  static boolean rowEmpty(LayerRow r) {
    return !r.added() && rowEmptyIgnoreNew(r);
  }

  /**
   * The request's matrix made well formed: 5 rows of 3 strata, positional codes (the client cannot choose a layer
   * code), and a deleted stratum blank, as legacy {@code Layer.deleteForestCoverLayer} replaced it with
   * {@code new ForestCoverLayer(true)}. The silviculture stratum's total stems is dropped: legacy posted a blank
   * hidden {@code totalStems} for it on every request (results321LayerEdit.jsp, stratumIndex 1), so it was never
   * saved; RESULTS_321_SUB_LAYER reads it as NULL (CR731).
   */
  static List<LayerRow> normalize(List<LayerRow> rows) {
    List<LayerRow> out = new ArrayList<>(ROWS);
    for (int r = 0; r < ROWS; r++) {
      LayerRow row = rows != null && r < rows.size() && rows.get(r) != null ? rows.get(r) : new LayerRow(false, null);
      List<Stratum> strata = new ArrayList<>(STRATA);
      for (int s = 0; s < STRATA; s++) {
        Stratum st = s < row.strata().size() && row.strata().get(s) != null ? row.strata().get(s) : null;
        String code = CODES[r][s];
        if (st == null) {
          st = Stratum.blank(code);
        } else if (st.deleted()) {
          st = Stratum.blank(code).withDeleted(true);
        } else {
          st = st.withCode(code);
          if (s == SILVICULTURE && !st.totalStems().isEmpty()) {
            st = new Stratum(code, st.added(), false, st.layerId(), st.crownClosure(), st.basalArea(), "",
                st.totalWellSpaced(), st.wellSpaced(), st.freeGrowingStems(), st.species(), st.damageAgents());
          }
        }
        strata.add(st);
      }
      out.add(new LayerRow(row.added(), strata));
    }
    return out;
  }

  /** A loaded FOREST_COVER_LAYER row, with its species and damage agents, as a stratum (code as stored). */
  record Loaded(String code, Stratum stratum) {}

  /**
   * A polygon's matrix from its stored layers: {@code ForestCoverPolygon.setLayer} placement, then
   * {@code Results321OpenForestCovEditAction.handleGet}: when any layer exists, the inventory stratum of every other
   * empty row (1-4) is marked deleted, so the screen offers "Add Layer" for it in multi-layer mode.
   *
   * <p>Two legacy defects are fixed (register: report): a stored veteran ("V") of a multi-layer polygon (no I or S
   * layer, at least one numbered layer) goes to row 4, where Convert to Multi-layer had put it, not to the empty row
   * 0 (whose blank inventory layer then failed "Species Code is a required ... Layer I." on every save); and an
   * inventory stratum that is not stored while another stratum of its row is, is marked deleted rather than
   * validated as an invisible empty layer.
   */
  static List<LayerRow> fromDatabase(List<Loaded> loaded) {
    Stratum[][] cells = new Stratum[ROWS][STRATA];
    boolean hasRow0 = false;
    boolean hasNumbered = false;
    for (Loaded l : loaded) {
      int[] at = position(l.code());
      if (at == null) continue;
      if (at[0] == 0 && at[1] != VETERAN) hasRow0 = true;
      if (at[0] > 0) hasNumbered = true;
    }
    for (Loaded l : loaded) {
      int[] at = position(l.code());
      if (at == null) continue; // not a FOREST_COVER_LAYER_CODE legacy could place (it threw)
      int row = at[0];
      if ("V".equals(l.code().trim()) && !hasRow0 && hasNumbered) row = ROWS - 1;
      cells[row][at[1]] = l.stratum().withCode(CODES[row][at[1]]);
    }
    List<LayerRow> rows = new ArrayList<>(ROWS);
    for (int r = 0; r < ROWS; r++) {
      List<Stratum> strata = new ArrayList<>(STRATA);
      boolean anyStored = false;
      for (int s = 0; s < STRATA; s++) {
        anyStored |= cells[r][s] != null;
      }
      for (int s = 0; s < STRATA; s++) {
        Stratum st = cells[r][s] != null ? cells[r][s] : Stratum.blank(CODES[r][s]);
        if (s == INVENTORY && cells[r][s] == null && anyStored) st = st.withDeleted(true);
        strata.add(st);
      }
      rows.add(new LayerRow(false, strata));
    }
    boolean allEmpty = rows.stream().allMatch(Fc328Layers::rowEmpty);
    if (!allEmpty) {
      for (int r = 1; r < ROWS; r++) {
        LayerRow row = rows.get(r);
        if (rowEmpty(row)) {
          List<Stratum> strata = new ArrayList<>(row.strata());
          strata.set(INVENTORY, strata.get(INVENTORY).withDeleted(true));
          rows.set(r, new LayerRow(false, strata));
        }
      }
    }
    return rows;
  }

  /** {@code ForestCoverPolygon.setLayer}: I/S/V are row 0; "n" inventory, "nS" silviculture, "nV" veteran of row n. */
  static int[] position(String raw) {
    String code = raw == null ? "" : raw.trim();
    switch (code) {
      case "I": return new int[] {0, INVENTORY};
      case "S": return new int[] {0, SILVICULTURE};
      case "V": return new int[] {0, VETERAN};
      default: break;
    }
    if (code.isEmpty() || !Character.isDigit(code.charAt(0))) return null;
    int row = code.charAt(0) - '0';
    if (row >= ROWS) return null;
    String type = code.length() == 1 ? "I" : code.substring(1, 2);
    return switch (type) {
      case "I" -> new int[] {row, INVENTORY};
      case "S" -> new int[] {row, SILVICULTURE};
      case "V" -> new int[] {row, VETERAN};
      default -> null;
    };
  }

  /** Every non-empty stratum to write, in {@code ForestCoverStore.writePolygons} order (row, then I / S / V). */
  static List<Stratum> toWrite(List<LayerRow> rows) {
    List<Stratum> out = new ArrayList<>();
    for (LayerRow row : rows) {
      for (Stratum s : row.strata()) {
        if (!s.deleted() && !stratumEmptyIgnoreNew(s)) out.add(s);
      }
    }
    return out;
  }

  /**
   * {@code Results321OpenForestCovEditForm.getSpeciesCodeState}: the inventory and silviculture strata of the
   * non-empty rows. When it differs from the stored polygon's, Save resets the SI species
   * ({@code resetTreeSpeciesCode}).
   */
  static String speciesState(List<LayerRow> rows) {
    StringBuilder sb = new StringBuilder();
    for (LayerRow row : rows) {
      if (rowEmpty(row)) continue;
      for (int s : new int[] {INVENTORY, SILVICULTURE}) {
        Stratum st = row.strata().get(s);
        if (st.deleted() || stratumEmpty(st)) continue;
        sb.append('{').append(st.layerCode()).append(',').append(st.crownClosure()).append(',')
            .append(st.basalArea()).append(',').append(st.totalStems()).append(',').append(st.totalWellSpaced())
            .append(',').append(st.wellSpaced()).append(',').append(st.freeGrowingStems());
        st.species().forEach(sp -> sb.append("[").append(sp.order()).append(',').append(sp.speciesCode())
            .append(',').append(sp.speciesPercent()).append(',').append(sp.age()).append(',').append(sp.height())
            .append(']'));
        st.damageAgents().forEach(d -> sb.append("<").append(d.damageAgentCode()).append(',')
            .append(d.damagePercent()).append(',').append(d.area()).append('>'));
        sb.append('}');
      }
    }
    return sb.toString();
  }
}
