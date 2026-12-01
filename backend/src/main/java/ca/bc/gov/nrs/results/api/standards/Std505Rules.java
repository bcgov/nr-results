package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * The RESULTS505 form validators ({@code StandardsValidationManager}, docs/legacy/business-rules-java.md
 * "Stocking standards proposal: Results505" T1-T52, registration order of STDVM:240-310) and
 * {@code Results505StdsProposalForm.forceFormats} (R505F:930-968). Pure.
 */
final class Std505Rules {

  static final String REQUIRED = "sil.error.usr.required";
  static final String LENGTH = "results.web.error.invalid.length";
  static final String NEGATIVE = "sil.error.usr.numeric.negativeNotAllowed";
  /** New key: legacy {@code descriptionMandatoryCheck} was a browser alert with this text. */
  static final String ATTACHMENT_DESCRIPTION_REQUIRED = "results.standards.attachment.description.required";
  static final int MAX_ATTACHMENTS = 5;
  static final int ADDITIONAL_STANDARDS_MAX = 4000;

  private Std505Rules() {}

  // ── Save (section 1) ─────────────────────────────────────────────────

  /**
   * {@code forceFormats} on Save: obligation "N" clears the three regen offsets, "Y" clears the two no-regen ones.
   * Legacy also re-wrapped Additional Standards on "N" ({@code forceWrap}: whitespace collapsed, words over the
   * form's maximum split), which destroyed its line breaks; not applied (see report).
   */
  static Std505Requests.Header forceFormats(Std505Requests.Header h) {
    String ind = nz(h.regenObligationInd());
    boolean no = "N".equals(ind);
    boolean yes = "Y".equals(ind);
    return new Std505Requests.Header(h.standardsRegimeName(), h.mofDefaultStandardInd(), h.standardsObjective(),
        h.regulationCode(), h.geographicDescription(), h.effectiveDate(), h.expiryDate(), h.regenObligationInd(),
        no ? "" : h.regenDelayOffsetYrs(), no ? "" : h.freeGrowingEarlyOffsetYrs(),
        no ? "" : h.freeGrowingLateOffsetYrs(), yes ? "" : h.noRegenEarlyOffsetYrs(),
        yes ? "" : h.noRegenLateOffsetYrs(), h.additionalStandards(), h.orgUnitNos(), h.clientNumbers(),
        h.revisionCount());
  }

  /** The Save validators T1-T17 in registration order; then the input lengths the JSP enforced (S-items). */
  static List<RuleViolation> save(Std505Requests.Header h) {
    Out v = new Out();
    // T1 OrgUnitMandatory
    if (h.orgUnitNos().isEmpty()) v.add(RuleViolation.fieldError("orgUnitNos", REQUIRED, "Org Unit"));
    // T2-T6
    v.add(LegacyValidators.date("effectiveDate", h.effectiveDate(), StandardsRegimeDates.FORMAT_KEY,
        StandardsRegimeDates.EFFECTIVE, "YYYY-MM-DD", false));
    v.add(yearRange("effectiveDate", h.effectiveDate(), StandardsRegimeDates.EFFECTIVE));
    v.add(effectiveLessThanExpiry(h.effectiveDate(), h.expiryDate()));
    v.add(LegacyValidators.date("expiryDate", h.expiryDate(), StandardsRegimeDates.FORMAT_KEY,
        StandardsRegimeDates.EXPIRY, "YYYY-MM-DD", false));
    v.add(yearRange("expiryDate", h.expiryDate(), StandardsRegimeDates.EXPIRY));
    // T7-T16
    v.add(LegacyValidators.integer("regenDelayOffsetYrs", h.regenDelayOffsetYrs(), "Regen", false, true));
    v.add(LegacyValidators.floatRange("regenDelayOffsetYrs", h.regenDelayOffsetYrs(), "Regen", 0, 99, false));
    v.add(regenOffsetFieldsRequired(h));
    v.add(LegacyValidators.integer("noRegenEarlyOffsetYrs", h.noRegenEarlyOffsetYrs(), "Early (No Regen)", false,
        true));
    v.add(LegacyValidators.floatRange("noRegenEarlyOffsetYrs", h.noRegenEarlyOffsetYrs(), "Early (No Regen)", 0, 99,
        false));
    v.add(LegacyValidators.integer("freeGrowingEarlyOffsetYrs", h.freeGrowingEarlyOffsetYrs(), "Early (Regen)",
        false, true));
    v.add(LegacyValidators.floatRange("freeGrowingEarlyOffsetYrs", h.freeGrowingEarlyOffsetYrs(), "Early (Regen)", 0,
        99, false));
    v.add(LegacyValidators.integer("noRegenLateOffsetYrs", h.noRegenLateOffsetYrs(), "Late (No Regen)", false, true));
    v.add(LegacyValidators.floatRange("noRegenLateOffsetYrs", h.noRegenLateOffsetYrs(), "Late (No Regen)", 0, 99,
        false));
    v.add(LegacyValidators.greaterOrEqual("noRegenLateOffsetYrs", h.noRegenEarlyOffsetYrs(), h.noRegenLateOffsetYrs(),
        "Late (No Regen)", "Early (No Regen)"));
    v.add(LegacyValidators.integer("freeGrowingLateOffsetYrs", h.freeGrowingLateOffsetYrs(), "Late (Regen)", false,
        true));
    v.add(LegacyValidators.floatRange("freeGrowingLateOffsetYrs", h.freeGrowingLateOffsetYrs(), "Late (Regen)", 0, 99,
        false));
    v.add(LegacyValidators.greaterOrEqual("freeGrowingLateOffsetYrs", h.freeGrowingEarlyOffsetYrs(),
        h.freeGrowingLateOffsetYrs(), "Late (Regen)", "Early (Regen)"));
    // T17
    v.add(length("additionalStandards", h.additionalStandards(), "Additional Standards", ADDITIONAL_STANDARDS_MAX));
    // The JSP maxlength values (50 / 50 / 50); legacy overflowed into an ORA error (S-item).
    v.add(length("standardsRegimeName", h.standardsRegimeName(), "Name", 50));
    v.add(length("standardsObjective", h.standardsObjective(), "Objective", 50));
    v.add(length("geographicDescription", h.geographicDescription(), "Geographic", 50));
    return v.list;
  }

  /** {@code ResultsDateYearValidator}: a value of 10+ characters must have a year from 1900 to 2050. */
  static RuleViolation yearRange(String field, String value, String label) {
    if (value == null || value.length() < 10) return null;
    try {
      int y = Integer.parseInt(value.substring(0, 4));
      if (y < 1900 || y > 2050) return RuleViolation.fieldError(field, "sil.error.usr.field.range", label, "1900",
          "2050");
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /** T4 {@code EffectiveLessThanExpiryDate}: both dates present and parsed, and effective after expiry. */
  static RuleViolation effectiveLessThanExpiry(String effective, String expiry) {
    return LegacyValidators.dateLessOrEqual("effectiveDate", effective, expiry, "sil.error.usr.field.lessthanequal",
        StandardsRegimeDates.EFFECTIVE, StandardsRegimeDates.EXPIRY);
  }

  /** T9 / T10 {@code RegenOffsetFieldsRequired} (STDVM:466-501). */
  static RuleViolation regenOffsetFieldsRequired(Std505Requests.Header h) {
    String ind = nz(h.regenObligationInd());
    if ("N".equals(ind) && blank(h.noRegenLateOffsetYrs())) {
      return RuleViolation.fieldError("noRegenLateOffsetYrs", "results.web.results505.noRegen.required");
    }
    if ("Y".equals(ind) && (blank(h.regenDelayOffsetYrs()) || blank(h.freeGrowingLateOffsetYrs()))) {
      return RuleViolation.fieldError("regenDelayOffsetYrs", "results.web.results505.Regen.required");
    }
    return null;
  }

  // ── Select Client ────────────────────────────────────────────────────

  /** T19 {@code ClientDuplicate}: "Client already exists." when a client is in the list twice. */
  static RuleViolation clientDuplicate(Collection<String> clients) {
    return clients.stream().distinct().count() == clients.size() ? null
        : RuleViolation.fieldError("clientNumbers", "sil.error.usr.field.alreadyExists", "Client");
  }

  // ── Save Layer ───────────────────────────────────────────────────────

  /** T20-T38 in registration order. The 0-99999 limits and the Min Horiz decimal check are not registered on 505. */
  static List<RuleViolation> saveLayer(Std505Requests.Layer l) {
    Out v = new Out();
    v.add(LegacyValidators.integer("targetStocking", l.targetStocking(), "Well Spaced Trees (Target)", false, true));
    v.add(LegacyValidators.floatField("minHorizontalDistance", l.minHorizontalDistance(),
        "Well Spaced Trees (Min Horiz)", false));
    v.add(LegacyValidators.floatRange("minHorizontalDistance", l.minHorizontalDistance(),
        "Well Spaced Trees (Min Horiz)", 0.1, 99.9, false));
    v.add(LegacyValidators.integer("minPrefStockingStandard", l.minPrefStockingStandard(),
        "Well Spaced Trees (Min Pref)", false, true));
    v.add(LegacyValidators.integer("minStockingStandard", l.minStockingStandard(), "Well Spaced Trees (Min)", false,
        true));
    v.add(LegacyValidators.integer("residualBasalArea", l.residualBasalArea(), "Residual Basal Area", false, true));
    v.add(LegacyValidators.integer("minPostSpacing", l.minPostSpacing(), "Post Spacing Density (Min)", false, true));
    v.add(LegacyValidators.integer("maxPostSpacing", l.maxPostSpacing(), "Post Spacing Density (Max)", false, true));
    v.add(LegacyValidators.greaterOrEqual("maxPostSpacing", l.minPostSpacing(), l.maxPostSpacing(),
        "Post Density (Max)", "Post Density (Min)"));
    v.add(LegacyValidators.integer("maxConifer", l.maxConifer(), "Max Coniferous", false, true));
    v.add(LegacyValidators.andFields("hghtRelativeToComp", List.of(nz(l.hghtRelativeToComp()),
            nz(l.treeSizeUnitCode())), List.of("Height Relative to Comp", "Height Relative to Comp (Unit)"),
        "results.web.error.fieldcombo"));
    v.add(LegacyValidators.integer("hghtRelativeToComp", l.hghtRelativeToComp(), "Height Relative to Comp", false,
        true));
    if (!blank(l.hghtRelativeToComp()) && !blank(l.treeSizeUnitCode())) {
      v.add(LegacyValidators.integerLimits("hghtRelativeToComp", l.hghtRelativeToComp(), "Height Relative to Comp",
          0, 999));
    }
    v.add(negative("targetStocking", l.targetStocking(), "Target Well Spaced Trees"));
    // MinHorizontalDistNegValidator checks Min Pref (misnamed in legacy).
    v.add(negative("minPrefStockingStandard", l.minPrefStockingStandard(), "Min Pref Well Spaced Trees"));
    v.add(negative("minStockingStandard", l.minStockingStandard(), "Min Well Spaced Trees"));
    v.add(negative("residualBasalArea", l.residualBasalArea(), "Min Residual Basal Area (m2ha)"));
    v.add(negative("minPostSpacing", l.minPostSpacing(), "Min Post Spacing Density (st/ha)"));
    v.add(negative("maxPostSpacing", l.maxPostSpacing(), "Max Post Spacing Density (st/ha)"));
    v.add(negative("maxConifer", l.maxConifer(), "Max Coniferous (st/ha)"));
    return v.list;
  }

  /** T32-T38: {@code Integer.parseInt(v) < 0}; an unparsable value passes (NumberFormatException ignored). */
  static RuleViolation negative(String field, String value, String label) {
    try {
      return Integer.parseInt(value) < 0 ? RuleViolation.fieldError(field, NEGATIVE, label) : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /**
   * T39 {@code AllowCopyValidator}, T40 {@code CopyLayerMinHeightValidator}: no target checked; a species of the
   * shown layer without Min Height when layer 4 is a target.
   */
  static List<RuleViolation> copyLayers(List<String> targets, boolean speciesWithoutHeight) {
    Out v = new Out();
    if (targets == null || targets.isEmpty()) {
      v.add(RuleViolation.error("results.web.error.usr.entry.empty.copy.list"));
    }
    if (targets != null && targets.contains("4") && speciesWithoutHeight) {
      v.add(RuleViolation.error("results.web.usr.database.species.layer4MinHeightReq"));
    }
    return v.list;
  }

  /** T41 / T42: no species may remain on a layer being deleted. */
  static List<RuleViolation> deleteLayer(int preferred, int acceptable) {
    Out v = new Out();
    if (preferred > 0) v.add(RuleViolation.error("results.web.error.usr.no.pref.species.allowed.for.delete"));
    if (acceptable > 0) v.add(RuleViolation.error("results.web.error.usr.no.acc.species.allowed.for.delete"));
    return v.list;
  }

  // ── Save Preferred / Save Acceptable ─────────────────────────────────

  /**
   * T43-T48: species mandatory, Min Height mandatory on layer 4 / I, then numeric and range. The acceptable range
   * label has no space before "(m)", as legacy.
   */
  static List<RuleViolation> saveSpecies(boolean preferred, String layerCode, String speciesCode, String minHeight) {
    String list = preferred ? "Preferred" : "Acceptable";
    Out v = new Out();
    v.add(LegacyValidators.required("silvTreeSpeciesCodeNew", speciesCode, list + " Species"));
    if (!blank(layerCode) && blank(minHeight) && ("4".equals(layerCode) || "I".equals(layerCode))) {
      v.add(RuleViolation.fieldError("minHeight", REQUIRED, list + " Min Height"));
    }
    v.add(LegacyValidators.floatField("minHeight", minHeight, list + " Min Height (m)", false));
    v.add(LegacyValidators.floatRange("minHeight", minHeight, preferred ? "Preferred Min Height (m)"
        : "Acceptable Min Height(m)", 0.0, 99.9, false));
    return v.list;
  }

  // ── Save Attachment ──────────────────────────────────────────────────

  /**
   * T49 {@code FileSizeValidator} (a new attachment with an empty file), T50 {@code MaxAttachmentsValidator}
   * (5 already, new), then the description the page required ({@code descriptionMandatoryCheck}) and its 120-character
   * input limit (S-items).
   */
  static List<RuleViolation> saveAttachment(boolean isNew, long fileSize, int existing, String description) {
    Out v = new Out();
    if (isNew && fileSize <= 0) v.add(RuleViolation.fieldError("file", "results.web.error.emptyFile"));
    if (isNew && existing >= MAX_ATTACHMENTS) {
      v.add(RuleViolation.error("results.web.error.maxNumAttachments", Integer.toString(MAX_ATTACHMENTS)));
    }
    if (description == null || description.isEmpty()) {
      v.add(RuleViolation.fieldError("attachmentDescription", ATTACHMENT_DESCRIPTION_REQUIRED));
    } else {
      v.add(length("attachmentDescription", description, "Description", 120));
    }
    return v.list;
  }

  // ── Save Bgc ─────────────────────────────────────────────────────────

  /**
   * {@code BecValidatorSet.initValidators(validator, "Save Bgc")} (T52; business-rules-java.md B1-B4): Bgc Zone
   * mandatory, the alphanumeric chain, left-to-right fill, then {@code RESULTS_VALIDATE_BGC} when a zone is given.
   */
  static List<RuleViolation> saveBgc(BecFields b, Predicate<BecFields> validBgc) {
    Out v = new Out();
    v.add(LegacyValidators.required("bgcZoneCode", b.bgcZoneCode(), "Bgc Zone"));
    v.add(b.alphaNumericChain());
    v.add(b.fieldFill());
    if (!b.bgcZoneCode().isEmpty() && !validBgc.test(b)) {
      v.add(RuleViolation.fieldError("bgcZoneCode", "results.web.error.invalid.value", "Bec/Bgc Combination"));
    }
    return v.list;
  }

  // ── shared ───────────────────────────────────────────────────────────

  static RuleViolation length(String field, String value, String label, int max) {
    return value != null && value.length() > max
        ? RuleViolation.fieldError(field, LENGTH, label, Integer.toString(max)) : null;
  }

  static boolean blank(String s) {
    return s == null || s.trim().isEmpty();
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }

  /** Collects violations in order (legacy FormValidator showed every failing validator's message). */
  static final class Out {
    final List<RuleViolation> list = new ArrayList<>();

    void add(RuleViolation r) {
      if (r != null) list.add(r);
    }
  }
}
