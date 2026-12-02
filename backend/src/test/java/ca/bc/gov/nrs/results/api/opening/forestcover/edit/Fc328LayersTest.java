package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.loaded;
import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.species;
import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Stratum;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Layers.Loaded;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ForestCoverPolygon / Layer / ForestCoverLayer matrix rules and handleGet. */
class Fc328LayersTest {

  private static Loaded l(String code, String id) {
    return new Loaded(code, loaded(code, id, List.of(species("1", "FDI", "100")), List.of()));
  }

  @Test
  void positionsFollowSetLayer() {
    assertThat(Fc328Layers.position("I")).containsExactly(0, 0);
    assertThat(Fc328Layers.position("S")).containsExactly(0, 1);
    assertThat(Fc328Layers.position("V")).containsExactly(0, 2);
    assertThat(Fc328Layers.position("3")).containsExactly(3, 0);
    assertThat(Fc328Layers.position("2S")).containsExactly(2, 1);
    assertThat(Fc328Layers.position("4V")).containsExactly(4, 2);
    assertThat(Fc328Layers.position("X")).isNull();
    assertThat(Fc328Layers.position("9")).isNull();
  }

  @Test
  void singleLayerPolygonMarksOtherRowsDeleted() {
    List<LayerRow> rows = Fc328Layers.fromDatabase(List.of(l("I", "10"), l("S", "11")));
    assertThat(rows).hasSize(5);
    assertThat(rows.get(0).strata()).extracting(Stratum::layerCode).containsExactly("I", "S", "V");
    assertThat(rows.get(0).strata().get(0).layerId()).isEqualTo("10");
    assertThat(rows.get(0).strata().get(0).deleted()).isFalse();
    for (int r = 1; r < 5; r++) {
      assertThat(rows.get(r).strata().get(0).deleted()).isTrue();
      assertThat(rows.get(r).strata().get(0).layerCode()).isEqualTo(Fc328Layers.CODES[r][0]);
    }
  }

  @Test
  void noLayersLeavesEverythingEmptyAndUndeleted() {
    List<LayerRow> rows = Fc328Layers.fromDatabase(List.of());
    assertThat(rows).allMatch(Fc328Layers::rowEmpty);
    assertThat(rows).allMatch(r -> r.strata().stream().noneMatch(Stratum::deleted));
  }

  @Test
  void multiLayerVeteranGoesToRowFourAndMissingInventoryIsDeleted() {
    List<LayerRow> rows = Fc328Layers.fromDatabase(List.of(l("1", "1"), l("2S", "2"), l("V", "3")));
    assertThat(rows.get(4).strata().get(2).layerId()).isEqualTo("3");
    assertThat(rows.get(4).strata().get(0).deleted()).isTrue();
    assertThat(rows.get(0).strata().get(2).layerId()).isEmpty();
    assertThat(rows.get(2).strata().get(0).deleted()).isTrue(); // 2S stored without 2
    assertThat(rows.get(2).strata().get(1).layerId()).isEqualTo("2");
    assertThat(rows.get(1).strata().get(0).deleted()).isFalse();
    assertThat(rows.get(3).strata().get(0).deleted()).isTrue(); // empty row
  }

  @Test
  void normalizeSetsCodesBlanksDeletedAndDropsSilvicultureTotalStems() {
    List<LayerRow> in = new ArrayList<>();
    in.add(new LayerRow(false, List.of(
        new Stratum("X", true, false, "", "1", "", "500", "", "", "", List.of(), List.of()),
        new Stratum("?", true, false, "", "", "", "700", "", "", "", List.of(), List.of()),
        new Stratum("V", false, true, "9", "5", "", "", "", "", "", List.of(), List.of()))));
    List<LayerRow> rows = Fc328Layers.normalize(in);
    assertThat(rows).hasSize(5);
    Stratum inv = rows.get(0).strata().get(0);
    assertThat(inv.layerCode()).isEqualTo("I");
    assertThat(inv.totalStems()).isEqualTo("500");
    assertThat(rows.get(0).strata().get(1).layerCode()).isEqualTo("S");
    assertThat(rows.get(0).strata().get(1).totalStems()).isEmpty();
    Stratum vet = rows.get(0).strata().get(2);
    assertThat(vet.deleted()).isTrue();
    assertThat(Fc328Layers.stratumEmptyIgnoreNew(vet)).isTrue();
    assertThat(rows.get(3).strata()).extracting(Stratum::layerCode).containsExactly("3", "3S", "V");
  }

  @Test
  void emptinessRespectsAddedFlags() {
    Stratum blankNew = new Stratum("I", true, false, "", "", "", "", "", "", "", List.of(), List.of());
    assertThat(Fc328Layers.stratumEmptyIgnoreNew(blankNew)).isTrue();
    assertThat(Fc328Layers.stratumEmpty(blankNew)).isFalse();
    LayerRow row = new LayerRow(false, List.of(blankNew, Stratum.blank("S"), Stratum.blank("V")));
    assertThat(Fc328Layers.rowEmptyIgnoreNew(row)).isFalse();
    LayerRow addedRow = new LayerRow(true, List.of(Stratum.blank("1"), Stratum.blank("1S"), Stratum.blank("V")));
    assertThat(Fc328Layers.rowEmptyIgnoreNew(addedRow)).isTrue();
    assertThat(Fc328Layers.rowEmpty(addedRow)).isFalse();
  }

  @Test
  void onlyNonEmptyStrataAreWrittenInMatrixOrder() {
    List<LayerRow> rows = Fc328Layers.fromDatabase(List.of(l("2", "2"), l("1", "1"), l("1S", "3")));
    assertThat(Fc328Layers.toWrite(rows)).extracting(Stratum::layerCode).containsExactly("1", "1S", "2");
  }

  @Test
  void speciesStateChangesWithSpecies() {
    List<LayerRow> a = Fc328Layers.fromDatabase(List.of(l("I", "1")));
    List<LayerRow> b = Fc328Layers.fromDatabase(List.of(new Loaded("I",
        loaded("I", "1", List.of(species("1", "PL", "100")), List.of()))));
    assertThat(Fc328Layers.speciesState(a)).isEqualTo(Fc328Layers.speciesState(Fc328Layers.normalize(a)));
    assertThat(Fc328Layers.speciesState(a)).isNotEqualTo(Fc328Layers.speciesState(b));
  }
}
