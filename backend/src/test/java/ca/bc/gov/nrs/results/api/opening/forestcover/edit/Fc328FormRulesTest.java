package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.polygon;
import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.singleLayer;
import static ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Fixtures.species;
import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Damage;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Nma;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Polygon;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Species;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Stratum;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Results321OpenForestCovEditForm.validate (:1040-1320) and DataTypeValidator. */
class Fc328FormRulesTest {

  private static List<String> keys(List<RuleViolation> v) {
    return v.stream().map(RuleViolation::key).toList();
  }

  private static Polygon with(Polygon p, String referenceYear, String reEntryYear, String siteIndex) {
    return new Polygon(p.forestCoverId(), p.added(), "", false, "", "", p.polygonNo(), p.polygonArea(), "",
        referenceYear, "", "", "", siteIndex, "", "", "", "", "", reEntryYear, false, p.nonMappedAreas(), p.layers());
  }

  @Test
  void dataTypeValidatorNumeric() {
    assertThat(Fc328FormRules.numeric("", 4, 1, false)).isTrue();
    assertThat(Fc328FormRules.numeric("", 4, 1, true)).isFalse();
    assertThat(Fc328FormRules.numeric("001.0", 4, 1, true)).isTrue();
    assertThat(Fc328FormRules.numeric("12345", 4, 1, true)).isFalse();
    assertThat(Fc328FormRules.numeric("01234.10", 4, 1, true)).isTrue();
    assertThat(Fc328FormRules.numeric("1.1", 4, 0, true)).isFalse();
    assertThat(Fc328FormRules.numeric("0", 3, 0, true)).isTrue();
    assertThat(Fc328FormRules.numeric(".5", 6, 1, true)).isTrue();
    // fixed: legacy only counted the digits around the dot
    assertThat(Fc328FormRules.numeric("1a.5", 6, 1, true)).isFalse();
    assertThat(Fc328FormRules.numeric("-5.0", 6, 1, true)).isFalse();
    assertThat(Fc328FormRules.numeric(".", 6, 1, true)).isFalse();
  }

  @Test
  void dataTypeValidatorAlphaNumericAndRange() {
    assertThat(Fc328FormRules.alphaNumeric("FDI", 3, true)).isTrue();
    assertThat(Fc328FormRules.alphaNumeric("FD-I", 4, true)).isFalse();
    assertThat(Fc328FormRules.alphaNumeric("ABCDE", 4, false)).isFalse();
    assertThat(Fc328FormRules.alphaNumeric(" ", 4, true)).isFalse();
    assertThat(Fc328FormRules.range("100", 1, 100)).isTrue();
    assertThat(Fc328FormRules.range("101", 1, 100)).isFalse();
    // fixed: legacy trimmed "0" to "" and failed every range
    assertThat(Fc328FormRules.range("0", 0, 100)).isTrue();
    assertThat(Fc328FormRules.trimZeros("0012.500")).isEqualTo("12.5");
    assertThat(Fc328FormRules.trimZeros("5.0")).isEqualTo("5.0");
  }

  @Test
  void validPolygonPasses() {
    Polygon p = polygon("", "1", "2020", singleLayer(List.of(species("1", "FDI", "100"))));
    assertThat(Fc328FormRules.validate(List.of(p))).isEmpty();
  }

  @Test
  void referenceYearIsRequiredAndReEntryMustNotPrecedeIt() {
    Polygon base = polygon("", "7", "2020", singleLayer(List.of(species("1", "FDI", "100"))));
    List<RuleViolation> v = Fc328FormRules.validate(List.of(with(base, "", "", "")));
    assertThat(keys(v)).containsExactly(Fc328FormRules.NUMERIC_POLYGON);
    assertThat(v.get(0).args()).containsExactly("Reference Year", "4", "7");
    assertThat(v.get(0).field()).isEqualTo("polygons[0].referenceYear");

    v = Fc328FormRules.validate(List.of(with(base, "2020", "2019", "")));
    assertThat(keys(v)).containsExactly(Fc328FormRules.REENTRY);
    assertThat(v.get(0).args()).containsExactly("7");
    assertThat(Fc328FormRules.validate(List.of(with(base, "2020", "2020", "")))).isEmpty();

    // the label says 1 although the check is 4 digits (legacy text kept)
    v = Fc328FormRules.validate(List.of(with(base, "2020", "20201", "")));
    assertThat(v.get(0).args()).containsExactly("ReEntry year", "1", "7");
  }

  @Test
  void siteIndexIsTwoCharactersAndNowDigits() {
    Polygon base = polygon("", "7", "2020", singleLayer(List.of(species("1", "FDI", "100"))));
    assertThat(Fc328FormRules.validate(List.of(with(base, "2020", "", "25")))).isEmpty();
    assertThat(keys(Fc328FormRules.validate(List.of(with(base, "2020", "", "12.5")))))
        .containsExactly(Fc328FormRules.ALNUM_POLYGON);
    assertThat(keys(Fc328FormRules.validate(List.of(with(base, "2020", "", "AB")))))
        .containsExactly(Fc328FormRules.ALNUM_POLYGON);
  }

  @Test
  void nonMappedAreaChecksInOrderWithZeroBasedIndex() {
    List<Nma> nmas = List.of(new Nma("A1", "1.5", "NP", ""), new Nma("", "1.55", "", ""));
    Polygon p = polygon("", "3", "2020", nmas, singleLayer(List.of(species("1", "FDI", "100"))));
    List<RuleViolation> v = Fc328FormRules.validate(List.of(p));
    assertThat(keys(v)).containsExactly(Fc328FormRules.ALNUM_NMA, Fc328FormRules.ALNUM_NMA,
        Fc328FormRules.DECIMAL_NMA);
    assertThat(v.get(0).args()).containsExactly("Non Mapped Area Id", "3", "3", "1");
    assertThat(v.get(1).args()).containsExactly("Stocking Status Code", "3", "3", "1");
    assertThat(v.get(2).args()).containsExactly("Non Mapped Area area", "6.1", "3", "1");
    assertThat(v.get(2).field()).isEqualTo("polygons[0].nonMappedAreas[1].nonMappedArea");
  }

  @Test
  void inventoryLayerNeedsASpeciesButOtherStrataDoNot() {
    Polygon p = polygon("", "4", "2020", singleLayer(List.of()));
    List<RuleViolation> v = Fc328FormRules.validate(List.of(p));
    assertThat(keys(v)).containsExactly(Fc328FormRules.ALNUM_LAYER_REQUIRED);
    assertThat(v.get(0).args()).containsExactly("Species Code", "4", "4", "I");
    assertThat(v.get(0).field()).isEqualTo("polygons[0].layers[0].strata[0].species");
  }

  @Test
  void noLayersNoLayerChecks() {
    Polygon p = polygon("", "4", "2020", Fc328Layers.normalize(List.of()));
    assertThat(Fc328FormRules.validate(List.of(p))).isEmpty();
  }

  @Test
  void deletedStrataAreSkipped() {
    List<LayerRow> rows = new ArrayList<>(singleLayer(List.of(species("1", "FDI", "100"))));
    List<Stratum> strata = new ArrayList<>(rows.get(0).strata());
    strata.set(0, Stratum.blank("I").withDeleted(true));
    strata.set(1, new Stratum("S", true, false, "", "", "", "", "", "", "", List.of(), List.of()));
    rows.set(0, new LayerRow(false, strata));
    assertThat(Fc328FormRules.validate(List.of(polygon("", "4", "2020", rows)))).isEmpty();
  }

  @Test
  void layerSpeciesAndDamageChecksInLegacyOrder() {
    Species bad = new Species("1", "", "0", "1234", "12.34");
    Damage dmg = new Damage("", "101", "1234567");
    List<LayerRow> rows = new ArrayList<>(Fc328Layers.normalize(List.of()));
    List<Stratum> strata = new ArrayList<>(rows.get(0).strata());
    strata.set(0, new Stratum("I", true, false, "", "1000", "1000", "1234567", "x", "", "", List.of(bad),
        List.of(dmg)));
    rows.set(0, new LayerRow(false, strata));
    List<RuleViolation> v = Fc328FormRules.validate(List.of(polygon("", "9", "2020", rows)));
    assertThat(v).extracting(r -> r.args().get(0)).containsExactly(
        "Crown Closure", "Total Stems", "Total Well spaced", "Basal Area",
        "Species Code", "Species Percent", "Species Age", "Species Height",
        "Damage Agent Code", "Damage Percent", "Damage Area");
    assertThat(v.get(5).key()).isEqualTo(Fc328FormRules.RANGE);
    assertThat(v.get(5).args()).containsExactly("Species Percent", "1 to 100.", "9", "I");
    assertThat(v.get(9).args()).containsExactly("Damage Percent", "0 to 100.", "9", "I");
    assertThat(v.get(7).key()).isEqualTo(Fc328FormRules.DECIMAL_LAYER);
  }

  @Test
  void zeroDamagePercentIsInRange() {
    List<LayerRow> rows = new ArrayList<>(singleLayer(List.of(species("1", "FDI", "100"))));
    List<Stratum> strata = new ArrayList<>(rows.get(0).strata());
    Stratum inv = strata.get(0);
    strata.set(0, new Stratum("I", true, false, "", "", "", "", "", "", "", inv.species(),
        List.of(new Damage("IBM", "0", ""))));
    rows.set(0, new LayerRow(false, strata));
    assertThat(Fc328FormRules.validate(List.of(polygon("", "9", "2020", rows)))).isEmpty();
  }

  @Test
  void everyPolygonIsChecked() {
    Polygon ok = polygon("", "1", "2020", singleLayer(List.of(species("1", "FDI", "100"))));
    Polygon bad = polygon("", "2", "", singleLayer(List.of(species("1", "FDI", "100"))));
    List<RuleViolation> v = Fc328FormRules.validate(List.of(ok, bad));
    assertThat(v).hasSize(1);
    assertThat(v.get(0).field()).isEqualTo("polygons[1].referenceYear");
  }
}
