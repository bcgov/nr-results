package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Damage;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.LayerRow;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Nma;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Polygon;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Species;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Stratum;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The form-level checks of RESULTS328 Save ({@code Results321OpenForestCovEditForm.validate}, :1040-1320;
 * docs/legacy/business-rules-java.md "Forest cover (320 / 321 / 321-edit / 329)" table), in legacy order: every
 * polygon's fields, its re-entry year, its non-mapped areas, then each non-empty layer row's strata with their
 * species and damage agents. Every message is collected (Struts {@code ActionErrors}); the save stops when there is
 * any. The field of each violation is the request path, for inline errors.
 *
 * <p>The checks are legacy {@code DataTypeValidator}'s, with three fixes (register: report). A value with a dot was
 * only checked for its digit counts, so "1a.5" or "-5.0" passed and then failed {@code TO_NUMBER} in the database
 * (a system error); here it fails the field's message. Site Index was checked as a 2-character alphanumeric field,
 * so "AB" passed and failed {@code TO_NUMBER}; letters now fail the same message. {@code validateNumericRange}
 * parsed the zero-trimmed text, so "0" (trimmed to "") was out of every range and 0 % damage was refused; the range
 * is now checked on the number.
 */
final class Fc328FormRules {

  static final String ALNUM_POLYGON = "results.web.forestcover.error.alphanumeric.polygon";
  static final String NUMERIC_POLYGON = "results.web.forestcover.error.numeric.polygon";
  static final String REENTRY = "results.web.error.usr.field.reentry";
  static final String ALNUM_NMA = "results.web.forestcover.error.alphanumeric.nma";
  static final String DECIMAL_NMA = "results.web.forestcover.error.decimal.nma";
  static final String ALNUM_LAYER_REQUIRED = "results.web.forestcover.error.alphanumeric.layer.required";
  static final String NUMERIC_LAYER = "results.web.forestcover.error.numeric.layer";
  static final String RANGE = "results.web.forestcover.error.number.range";
  static final String DECIMAL_LAYER = "results.web.forestcover.error.decimal.layer";

  private static final boolean REQUIRED = true;
  private static final boolean OPTIONAL = false;

  private Fc328FormRules() {}

  /** Every polygon ({@code validate(ActionMapping, request)}), the matrices already normalized. */
  static List<RuleViolation> validate(List<Polygon> polygons) {
    List<RuleViolation> out = new ArrayList<>();
    for (int p = 0; p < polygons.size(); p++) {
      polygon(polygons.get(p), "polygons[" + p + "].", out);
    }
    return out;
  }

  private static void polygon(Polygon poly, String path, List<RuleViolation> out) {
    String no = poly.polygonNo();
    if (!alphaNumeric(poly.standardsUnitId(), 4, OPTIONAL)) {
      out.add(err(path + "stockingStandardUnitId", ALNUM_POLYGON, "Standards Unit Id", "4", no));
    }
    // "Licensee" (alphanumeric 4): ForestCoverPolygon.licenseeId was never set on this screen, so it always passed.
    if (!numeric(poly.polygonArea(), 6, 1, OPTIONAL)) {
      out.add(err(path + "polygonArea", NUMERIC_POLYGON, "Area", "6.1", no));
    }
    if (!numeric(poly.referenceYear(), 4, 0, REQUIRED)) {
      out.add(err(path + "referenceYear", NUMERIC_POLYGON, "Reference Year", "4", no));
    }
    if (!alphaNumeric(poly.reserveTypeCode(), 1, OPTIONAL)) {
      out.add(err(path + "reserveTypeCode", ALNUM_POLYGON, "Reserve Type Code", "1", no));
    }
    if (!alphaNumeric(poly.reserveObjectiveCode(), 3, OPTIONAL)) {
      out.add(err(path + "reserveObjectiveCode", ALNUM_POLYGON, "Reserve Objective Code", "3", no));
    }
    if (!alphaNumeric(poly.siteIndex(), 2, OPTIONAL) || !digitsOnly(poly.siteIndex())) {
      out.add(err(path + "siteIndex", ALNUM_POLYGON, "Site Index", "2", no));
    }
    if (!alphaNumeric(poly.siteIndexSourceCode(), 1, OPTIONAL)) {
      out.add(err(path + "siteIndexSourceCode", ALNUM_POLYGON, "Site Index Source", "1", no));
    }
    if (!alphaNumeric(poly.treeCoverPatternCode(), 1, OPTIONAL)) {
      out.add(err(path + "treeCoverPatternCode", ALNUM_POLYGON, "Tree CoverPattern", "1", no));
    }
    if (!numeric(poly.reEntryYear(), 4, 0, OPTIONAL)) {
      // Legacy passed "1" as the length although the check is 4 digits (kept: same text).
      out.add(err(path + "reEntryYear", NUMERIC_POLYGON, "ReEntry year", "1", no));
    }
    if (!alphaNumeric(poly.stockingStatusCode(), 3, OPTIONAL)) {
      out.add(err(path + "stockingStatusCode", ALNUM_POLYGON, "Stocking Status", "3", no));
    }
    if (!alphaNumeric(poly.stockingTypeCode(), 3, OPTIONAL)) {
      out.add(err(path + "stockingTypeCode", ALNUM_POLYGON, "Stocking Type", "3", no));
    }
    // Reference year > re-entry year, only when both are present and valid (validateNumeric(.., 4, 0, required)).
    if (numeric(poly.referenceYear(), 4, 0, REQUIRED) && numeric(poly.reEntryYear(), 4, 0, REQUIRED)
        && new BigDecimal(poly.referenceYear()).compareTo(new BigDecimal(poly.reEntryYear())) > 0) {
      out.add(err(path + "reEntryYear", REENTRY, no));
    }
    List<Nma> nmas = poly.nonMappedAreas();
    for (int i = 0; i < nmas.size(); i++) {
      nma(nmas.get(i), i, no, path + "nonMappedAreas[" + i + "].", out);
    }
    List<LayerRow> rows = poly.layers();
    for (int r = 0; r < rows.size(); r++) {
      LayerRow row = rows.get(r);
      if (Fc328Layers.rowEmptyIgnoreNew(row)) continue;
      for (int s = 0; s < row.strata().size(); s++) {
        Stratum st = row.strata().get(s);
        if (st.deleted()) continue;
        stratum(st, s == Fc328Layers.INVENTORY, no, path + "layers[" + r + "].strata[" + s + "].", out);
      }
    }
  }

  private static void nma(Nma n, int i, String no, String path, List<RuleViolation> out) {
    String ix = String.valueOf(i);
    if (!alphaNumeric(n.nonMappedAreaId(), 3, REQUIRED)) {
      out.add(err(path + "nonMappedAreaId", ALNUM_NMA, "Non Mapped Area Id", "3", no, ix));
    }
    if (!alphaNumeric(n.stockingStatusCode(), 3, REQUIRED)) {
      out.add(err(path + "stockingStatusCode", ALNUM_NMA, "Stocking Status Code", "3", no, ix));
    }
    if (!alphaNumeric(n.stockingTypeCode(), 3, OPTIONAL)) {
      out.add(err(path + "stockingTypeCode", ALNUM_NMA, "Stocking Type Code", "3", no, ix));
    }
    if (!numeric(n.nonMappedArea(), 6, 1, OPTIONAL)) {
      out.add(err(path + "nonMappedArea", DECIMAL_NMA, "Non Mapped Area area", "6.1", no, ix));
    }
  }

  private static void stratum(Stratum st, boolean inventory, String no, String path, List<RuleViolation> out) {
    String code = st.layerCode();
    if (!alphaNumeric(code, 2, REQUIRED)) {
      out.add(err(path + "layerCode", ALNUM_LAYER_REQUIRED, "Layer Code", "2", no, code));
    }
    if (!numeric(st.crownClosure(), 3, 0, OPTIONAL)) {
      out.add(err(path + "crownClosure", NUMERIC_LAYER, "Crown Closure", "3", no, code));
    }
    if (!numeric(st.totalStems(), 6, 0, OPTIONAL)) {
      out.add(err(path + "totalStems", NUMERIC_LAYER, "Total Stems", "6", no, code));
    }
    if (!numeric(st.totalWellSpaced(), 6, 0, OPTIONAL)) {
      out.add(err(path + "totalWellSpaced", NUMERIC_LAYER, "Total Well spaced", "6", no, code));
    }
    if (!numeric(st.wellSpaced(), 6, 0, OPTIONAL)) {
      out.add(err(path + "wellSpaced", NUMERIC_LAYER, "Well-spaced", "6", no, code));
    }
    if (!numeric(st.freeGrowingStems(), 6, 0, OPTIONAL)) {
      out.add(err(path + "freeGrowingStems", NUMERIC_LAYER, "Free Growing Stems", "6", no, code));
    }
    if (!numeric(st.basalArea(), 3, 0, OPTIONAL)) {
      out.add(err(path + "basalArea", NUMERIC_LAYER, "Basal Area", "3", no, code));
    }
    List<Species> species = st.species();
    if (species.isEmpty() && inventory) {
      out.add(err(path + "species", ALNUM_LAYER_REQUIRED, "Species Code", "4", no, code));
    }
    for (int k = 0; k < species.size(); k++) {
      Species sp = species.get(k);
      String sp0 = path + "species[" + k + "].";
      if (!alphaNumeric(sp.speciesCode(), 4, REQUIRED)) {
        out.add(err(sp0 + "speciesCode", ALNUM_LAYER_REQUIRED, "Species Code", "4", no, code));
      }
      if (!numeric(sp.speciesPercent(), 3, 0, OPTIONAL)) {
        out.add(err(sp0 + "speciesPercent", NUMERIC_LAYER, "Species Percent", "3", no, code));
      } else if (!range(sp.speciesPercent(), 1, 100)) {
        out.add(err(sp0 + "speciesPercent", RANGE, "Species Percent", "1 to 100.", no, code));
      }
      if (!numeric(sp.age(), 3, 0, OPTIONAL)) {
        out.add(err(sp0 + "age", NUMERIC_LAYER, "Species Age", "3", no, code));
      }
      if (!numeric(sp.height(), 2, 1, OPTIONAL)) {
        out.add(err(sp0 + "height", DECIMAL_LAYER, "Species Height", "2.1", no, code));
      }
    }
    List<Damage> damages = st.damageAgents();
    for (int k = 0; k < damages.size(); k++) {
      Damage d = damages.get(k);
      String d0 = path + "damageAgents[" + k + "].";
      if (!alphaNumeric(d.damageAgentCode(), 3, REQUIRED)) {
        out.add(err(d0 + "damageAgentCode", ALNUM_LAYER_REQUIRED, "Damage Agent Code", "3", no, code));
      }
      if (!numeric(d.damagePercent(), 3, 0, OPTIONAL)) {
        out.add(err(d0 + "damagePercent", NUMERIC_LAYER, "Damage Percent", "3", no, code));
      } else if (!range(d.damagePercent(), 0, 100)) {
        out.add(err(d0 + "damagePercent", RANGE, "Damage Percent", "0 to 100.", no, code));
      }
      if (!numeric(d.area(), 6, 1, OPTIONAL)) {
        out.add(err(d0 + "area", DECIMAL_LAYER, "Damage Area", "6.1", no, code));
      }
    }
  }

  private static RuleViolation err(String field, String key, String... args) {
    return RuleViolation.fieldError(field, key, args);
  }

  // ── DataTypeValidator ──

  /** {@code validateAlphaNumeric}: blank passes unless required; else letters / digits only, at most maxLength. */
  static boolean alphaNumeric(String value, int maxLength, boolean required) {
    if (value == null || value.isBlank()) return !required;
    return value.chars().allMatch(Character::isLetterOrDigit) && value.length() <= maxLength;
  }

  /**
   * {@code validateNumeric(value, left, right, required)}: leading zeros and trailing fractional zeros trimmed;
   * without a dot, digits only and at most {@code left} of them; with a dot, at most {@code left} digits before
   * and {@code right} after. Fixed: both sides must be digits, with at least one digit (legacy only counted).
   */
  static boolean numeric(String value, int left, int right, boolean required) {
    if (value == null || value.isBlank()) return !required;
    String v = trimZeros(value);
    int pos = v.indexOf('.');
    if (pos < 0) return digits(v) && v.length() <= left;
    String l = v.substring(0, pos);
    String r = v.substring(pos + 1);
    return digits(l) && digits(r) && value.chars().anyMatch(Character::isDigit)
        && pos <= left && r.length() <= right;
  }

  /** {@code validateNumericRange}: on the number itself (fixed, see the class comment). Blank passes. */
  static boolean range(String value, double low, double high) {
    if (value == null || value.isBlank()) return true;
    try {
      double d = new BigDecimal(value).doubleValue();
      return d >= low && d <= high;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  /** {@code DataTypeValidator.trimZeros}. */
  static String trimZeros(String value) {
    int pos = value.indexOf('.');
    String l = pos < 0 ? value : value.substring(0, pos);
    String r = pos < 0 ? "" : value.substring(pos);
    while (l.startsWith("0")) l = l.substring(1);
    while (r.endsWith("0") && !r.equals(".0")) r = r.substring(0, r.length() - 1);
    return l + r;
  }

  /** commons-lang 2 {@code isNumeric}: every char a digit ("" passes). */
  private static boolean digits(String s) {
    return s.chars().allMatch(Character::isDigit);
  }

  private static boolean digitsOnly(String s) {
    return s.isBlank() || s.chars().allMatch(Character::isDigit);
  }
}
