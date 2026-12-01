package ca.bc.gov.nrs.results.api.standards;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.util.List;
import org.junit.jupiter.api.Test;

/** StandardsValidationManager T1-T52 and forceFormats (business-rules-java.md "Results505"). */
class Std505RulesTest {

  static Std505Requests.Header header(String ind, String regen, String fgEarly, String fgLate, String nrEarly,
      String nrLate, String eff, String exp, List<Long> orgs) {
    return new Std505Requests.Header("Name", "N", "Obj", "", "Geo", eff, exp, ind, regen, fgEarly, fgLate, nrEarly,
        nrLate, "", orgs, List.of(), 1L);
  }

  static Std505Requests.Header valid() {
    return header("Y", "3", "5", "10", "", "", "2026-01-01", "2030-01-01", List.of(10L));
  }

  static List<String> keys(List<RuleViolation> v) {
    return v.stream().map(RuleViolation::key).toList();
  }

  static List<String> fields(List<RuleViolation> v) {
    return v.stream().map(RuleViolation::field).toList();
  }

  @Test
  void aValidHeaderPasses() {
    assertThat(Std505Rules.save(valid())).isEmpty();
  }

  @Test
  void t1OrgUnitIsMandatory() {
    var v = Std505Rules.save(header("Y", "3", "", "10", "", "", "", "", List.of()));
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.required");
    assertThat(v.get(0).args()).containsExactly("Org Unit");
  }

  @Test
  void t2ToT6Dates() {
    var v = Std505Rules.save(header("Y", "3", "", "10", "", "", "2026/01/01", "1899-01-01", List.of(10L)));
    assertThat(keys(v)).containsExactly("sil.error.usr.date.format.general", "sil.error.usr.field.range");
    assertThat(v.get(1).args()).containsExactly("Expiry Date", "1900", "2050");
    var later = Std505Rules.save(header("Y", "3", "", "10", "", "", "2031-01-01", "2030-01-01", List.of(10L)));
    assertThat(keys(later)).containsExactly("sil.error.usr.field.lessthanequal");
    assertThat(later.get(0).args()).startsWith("Effective Date", "Expiry Date");
  }

  @Test
  void t9T10ObligationRequiredFields() {
    var y = Std505Rules.save(header("Y", "", "", "10", "", "", "", "", List.of(10L)));
    assertThat(keys(y)).containsExactly("results.web.results505.Regen.required");
    var n = Std505Rules.save(Std505Rules.forceFormats(header("N", "3", "4", "5", "1", "", "", "", List.of(10L))));
    assertThat(keys(n)).containsExactly("results.web.results505.noRegen.required");
  }

  @Test
  void t7ToT16OffsetsIntegerRangeAndOrder() {
    var v = Std505Rules.save(header("Y", "x", "12", "100", "", "", "", "", List.of(10L)));
    assertThat(fields(v)).containsExactly("regenDelayOffsetYrs", "freeGrowingLateOffsetYrs");
    assertThat(keys(v)).containsExactly("sil.error.usr.numeric.int.type", "sil.error.usr.field.range");
    var order = Std505Rules.save(header("Y", "3", "12", "10", "", "", "", "", List.of(10L)));
    assertThat(keys(order)).containsExactly("sil.error.usr.field.greaterthanOrEqual");
    assertThat(order.get(0).args()).containsExactly("Late (Regen)", "Early (Regen)");
    var noRegen = Std505Rules.save(header("N", "", "", "", "5", "2", "", "", List.of(10L)));
    assertThat(noRegen.get(0).args()).containsExactly("Late (No Regen)", "Early (No Regen)");
  }

  @Test
  void forceFormatsClearsTheOtherObligation() {
    var y = Std505Rules.forceFormats(header("Y", "3", "4", "5", "1", "2", "", "", List.of(10L)));
    assertThat(y.noRegenEarlyOffsetYrs()).isEmpty();
    assertThat(y.noRegenLateOffsetYrs()).isEmpty();
    assertThat(y.regenDelayOffsetYrs()).isEqualTo("3");
    var n = Std505Rules.forceFormats(header("N", "3", "4", "5", "1", "2", "", "", List.of(10L)));
    assertThat(n.regenDelayOffsetYrs()).isEmpty();
    assertThat(n.freeGrowingLateOffsetYrs()).isEmpty();
    assertThat(n.noRegenLateOffsetYrs()).isEqualTo("2");
  }

  @Test
  void t17AdditionalStandardsLength() {
    Std505Requests.Header h = valid();
    h = new Std505Requests.Header(h.standardsRegimeName(), "N", "", "", "", "", "", "Y", "3", "", "10", "", "",
        "x".repeat(4001), List.of(10L), List.of(), 1L);
    var v = Std505Rules.save(h);
    assertThat(keys(v)).containsExactly("results.web.error.invalid.length");
    assertThat(v.get(0).args()).containsExactly("Additional Standards", "4000");
  }

  @Test
  void t19DuplicateClient() {
    assertThat(Std505Rules.clientDuplicate(List.of("1", "2"))).isNull();
    assertThat(Std505Rules.clientDuplicate(List.of("1", "1")).key()).isEqualTo("sil.error.usr.field.alreadyExists");
  }

  static Std505Requests.Layer layer(String target, String minHoriz, String minPref, String min, String basal,
      String minPost, String maxPost, String maxCon, String height, String unit) {
    return new Std505Requests.Layer(target, minHoriz, minPref, min, basal, minPost, maxPost, maxCon, height, unit,
        null, 1L);
  }

  @Test
  void t20ToT31LayerTypes() {
    var v = Std505Rules.saveLayer(layer("a", "100", "", "", "", "5", "4", "", "12", ""));
    assertThat(keys(v)).containsExactly("sil.error.usr.numeric.int.type", "sil.error.usr.field.range",
        "sil.error.usr.field.greaterthanOrEqual", "results.web.error.fieldcombo");
    assertThat(Std505Rules.saveLayer(layer("", "", "", "", "", "", "", "", "1000", "CM")))
        .extracting(RuleViolation::key).containsExactly("sil.error.usr.field.range");
    assertThat(Std505Rules.saveLayer(layer("1200", "2.5", "800", "600", "", "", "", "", "", ""))).isEmpty();
  }

  @Test
  void t32ToT38NegativeChecksUseTheLegacyLabels() {
    var v = Std505Rules.saveLayer(layer("-1", "", "-2", "-3", "-4", "-5", "-6", "-7", "", ""));
    assertThat(v).filteredOn(r -> r.key().equals("sil.error.usr.numeric.negativeNotAllowed"))
        .extracting(r -> r.args().get(0)).containsExactly("Target Well Spaced Trees", "Min Pref Well Spaced Trees",
            "Min Well Spaced Trees", "Min Residual Basal Area (m2ha)", "Min Post Spacing Density (st/ha)",
            "Max Post Spacing Density (st/ha)", "Max Coniferous (st/ha)");
  }

  @Test
  void t39T40CopyLayers() {
    assertThat(keys(Std505Rules.copyLayers(List.of(), false)))
        .containsExactly("results.web.error.usr.entry.empty.copy.list");
    assertThat(keys(Std505Rules.copyLayers(List.of("3", "4"), true)))
        .containsExactly("results.web.usr.database.species.layer4MinHeightReq");
    assertThat(Std505Rules.copyLayers(List.of("3"), true)).isEmpty();
  }

  @Test
  void t41T42DeleteLayerWithSpecies() {
    assertThat(keys(Std505Rules.deleteLayer(1, 2))).containsExactly(
        "results.web.error.usr.no.pref.species.allowed.for.delete",
        "results.web.error.usr.no.acc.species.allowed.for.delete");
    assertThat(Std505Rules.deleteLayer(0, 0)).isEmpty();
  }

  @Test
  void t43ToT48Species() {
    var p = Std505Rules.saveSpecies(true, "4", "", "");
    assertThat(p).extracting(r -> r.args().get(0)).containsExactly("Preferred Species", "Preferred Min Height");
    assertThat(Std505Rules.saveSpecies(false, "3", "FD", "")).isEmpty();
    var range = Std505Rules.saveSpecies(false, "3", "FD", "100");
    assertThat(range.get(0).args()).containsExactly("Acceptable Min Height(m)", "0.0", "99.9");
    assertThat(Std505Rules.saveSpecies(true, "I", "FD", "x").get(0).key())
        .isEqualTo("sil.error.usr.numeric.float.type");
  }

  @Test
  void t49T50Attachments() {
    assertThat(keys(Std505Rules.saveAttachment(true, 0, 5, "d")))
        .containsExactly("results.web.error.emptyFile", "results.web.error.maxNumAttachments");
    assertThat(Std505Rules.saveAttachment(false, 0, 5, "d")).isEmpty();
    assertThat(keys(Std505Rules.saveAttachment(true, 10, 1, "")))
        .containsExactly(Std505Rules.ATTACHMENT_DESCRIPTION_REQUIRED);
    assertThat(keys(Std505Rules.saveAttachment(true, 10, 1, "x".repeat(121))))
        .containsExactly("results.web.error.invalid.length");
  }

  @Test
  void t52BecSet() {
    BecFields blank = new BecFields("", "", "", "", "", "", "");
    assertThat(keys(Std505Rules.saveBgc(blank, b -> true))).containsExactly("sil.error.usr.required");
    BecFields cwh = new BecFields("CWH", "vm", "1", "", "01", "", "");
    assertThat(Std505Rules.saveBgc(cwh, b -> true)).isEmpty();
    assertThat(keys(Std505Rules.saveBgc(cwh, b -> false))).containsExactly("results.web.error.invalid.value");
    BecFields partial = new BecFields("", "vm", "", "", "", "", "");
    assertThat(keys(Std505Rules.saveBgc(partial, b -> true)))
        .containsExactly("sil.error.usr.required", "results.error.usr.bgc.partial.entry");
  }
}
