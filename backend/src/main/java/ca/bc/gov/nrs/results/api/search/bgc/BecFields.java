package ca.bc.gov.nrs.results.api.search.bgc;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.Locale;

/**
 * The seven BEC criteria fields legacy screens shared through
 * {@code BECInterfaceBean} / {@code <resultsTags:becFieldsContainer>}
 * (BGC Zone, BGC Subzone, Variant, Phase, Site Series, Site Phase, Seral),
 * with {@code BecValidatorSet} "Search" rules and the {@code forceFormats}
 * case rules. Values are trimmed as the legacy bean setters did.
 */
public record BecFields(
    String bgcZoneCode,
    String bgcSubzoneCode,
    String bgcVariant,
    String bgcPhase,
    String becSiteSeriesCd,
    String becSiteSeriesPhaseCd,
    String becSeral) {

  public BecFields {
    bgcZoneCode = trim(bgcZoneCode);
    bgcSubzoneCode = trim(bgcSubzoneCode);
    bgcVariant = trim(bgcVariant);
    bgcPhase = trim(bgcPhase);
    becSiteSeriesCd = trim(becSiteSeriesCd);
    becSiteSeriesPhaseCd = trim(becSiteSeriesPhaseCd);
    becSeral = trim(becSeral);
  }

  /** forceFormats on Search: zone upper-cased, subzone lower-cased. */
  public BecFields formatted() {
    return new BecFields(bgcZoneCode.toUpperCase(Locale.ROOT), bgcSubzoneCode.toLowerCase(Locale.ROOT), bgcVariant,
        bgcPhase, becSiteSeriesCd, becSiteSeriesPhaseCd, becSeral);
  }

  public boolean anyEntered() {
    return !(bgcZoneCode.isEmpty() && bgcSubzoneCode.isEmpty() && bgcVariant.isEmpty() && bgcPhase.isEmpty()
        && becSiteSeriesCd.isEmpty() && becSiteSeriesPhaseCd.isEmpty() && becSeral.isEmpty());
  }

  /**
   * BecValidatorSet.initValidators(form, "Search"): one chain of
   * AlphaNumericValidators (first failure only), then bgcFieldFill. There is
   * no combination check on Search.
   */
  public void validateForSearch(Violations v) {
    v.add(alphaNumericChain());
    v.add(fieldFill());
  }

  /** The AlphaNumericValidator chain over the seven fields: the first failure only. */
  public RuleViolation alphaNumericChain() {
    String[][] chain = {
        {"bgcZoneCode", bgcZoneCode, "BGC Zone"},
        {"bgcSubzoneCode", bgcSubzoneCode, "BGC SubZone"},
        {"bgcVariant", bgcVariant, "BGC Variant"},
        {"bgcPhase", bgcPhase, "BGC Phase"},
        {"becSiteSeriesCd", becSiteSeriesCd, "Site Series"},
        {"becSiteSeriesPhaseCd", becSiteSeriesPhaseCd, "Site Series Phase"},
        {"becSeral", becSeral, "Seral"},
    };
    for (String[] f : chain) {
      RuleViolation r = LegacyValidators.alphaNumeric(f[0], f[1], f[2]);
      if (r != null) return r;
    }
    return null;
  }

  /** bgcFieldFill: subzone needs zone; variant or phase needs zone and subzone. */
  public RuleViolation fieldFill() {
    RuleViolation partial = RuleViolation.fieldError("bgcZoneCode", "results.error.usr.bgc.partial.entry", "BGC Fields");
    if (!bgcSubzoneCode.isEmpty() && bgcZoneCode.isEmpty()) return partial;
    if ((!bgcVariant.isEmpty() || !bgcPhase.isEmpty()) && (bgcZoneCode.isEmpty() || bgcSubzoneCode.isEmpty())) {
      return partial;
    }
    return null;
  }

  private static String trim(String s) {
    return s == null ? "" : s.trim();
  }
}
