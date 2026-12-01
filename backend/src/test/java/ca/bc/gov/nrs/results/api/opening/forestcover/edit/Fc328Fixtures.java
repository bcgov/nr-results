package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Damage;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Nma;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Polygon;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Species;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Stratum;
import java.util.ArrayList;
import java.util.List;

/** Builders for RESULTS328 tests. */
final class Fc328Fixtures {

  private Fc328Fixtures() {}

  static Species species(String order, String code, String pct) {
    return new Species(order, code, pct, "", "");
  }

  static Stratum stratum(String code, List<Species> species) {
    return new Stratum(code, false, false, "", "", "", "", "", "", "", species, List.of());
  }

  static Stratum loaded(String code, String layerId, List<Species> species, List<Damage> damage) {
    return new Stratum(code, false, false, layerId, "", "", "", "", "", "", species, damage);
  }

  /** Row 0 with an inventory layer holding the given species (single-layer polygon). */
  static List<LayerRow> singleLayer(List<Species> species) {
    List<LayerRow> rows = new ArrayList<>(Fc328Layers.normalize(List.of()));
    List<Stratum> strata = new ArrayList<>(rows.get(0).strata());
    strata.set(0, new Stratum("I", true, false, "", "", "", "", "", "", "", species, List.of()));
    rows.set(0, new LayerRow(false, strata));
    return rows;
  }

  static Polygon polygon(String id, String no, String refYear, List<LayerRow> layers) {
    return polygon(id, no, refYear, List.of(), layers);
  }

  static Polygon polygon(String id, String no, String refYear, List<Nma> nmas, List<LayerRow> layers) {
    return new Polygon(id, id.isEmpty(), "", false, "", "", no, "10.5", "9", refYear, "", "", "", "", "", "NP", "",
        "", "", "", false, nmas, layers);
  }
}
