package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

/**
 * The {@code Results108FRPAAppForm.initValidators} rules (form :466-517; docs/legacy/business-rules-java.md
 * "Amendments / FRPA silviculture relief application (108)"), per action, in registration order. Every validator of
 * an action runs and reports (legacy FormValidator), except inside the Area chain, where the first error wins.
 */
public final class Frpa108Rules {

  static final String REQUIRED = "sil.error.usr.required";
  static final String DATE_FORMAT = "sil.error.usr.date.format";
  static final String LESS_THAN = "sil.error.usr.field.lessthan";
  static final String LESS_THAN_EQUAL = "sil.error.usr.field.lessthanequal";
  static final String ELIGIBILITY = "result.web.error.eligibility.check.required";
  static final String AMENDMENT_REQUIRED = "result.web.error.amendment.required";
  static final String DECIMAL_PLACES = "results.web.error.user.decimal_places";
  static final String EMPTY_FILE = "results.web.error.emptyFile";
  static final String MAX_ATTACHMENTS = "results.web.error.maxNumAttachments";
  static final String INVALID_CHARS = "results.web.error.invalidcharacters";
  static final String INVALID_LENGTH = "results.web.error.invalid.length";
  /** results.properties: legacy {@code descriptionMandatoryCheck} alert, client-side only in legacy. */
  static final String DESCRIPTION_REQUIRED = "results.relief.attachment.description.required";

  static final String BEFORE = "Before Event Date";
  static final String AFTER = "After Event Date";

  /** {@code MaxAttachmentsValidator}: 5. */
  static final int MAX_ATTACHMENT_COUNT = 5;
  /** RESULTS_FRPA_ATTACHMENT.ATTACHMENT_DESCRIPTION is VARCHAR2(120 BYTE); the JSP field had maxlength 120. */
  static final int MAX_DESCRIPTION_BYTES = 120;
  /** The {@code invalidAttachmentCharacters} context parameter (web.xml:117-120). */
  static final String INVALID_ATTACHMENT_CHARACTERS = "&\"'<>\\#";

  static final String BASE_CODES = "results.lookup.baseCodes";
  static final String TECHNIQUE_CODES = "results.lookup.techniqueCodes";
  static final String METHOD_CODES = "results.lookup.methodCodes";
  static final String FUND_CODES = "results.lookup.silvFundSrceCodes";

  private Frpa108Rules() {}

  /** "Save": disturbance, the two dates (format, required, before &lt; after, years 1900-2050). */
  public static Violations save(Frpa108Views.SaveRequest r) {
    Violations v = new Violations();
    v.add(LegacyValidators.required("disAtuId", r.disAtuId(), "Disturbance Activity"));
    v.add(LegacyValidators.date("preEventForestCoverDate", r.preEventForestCoverDate(), DATE_FORMAT, BEFORE,
        "YYYY-MM-DD", false));
    v.add(LegacyValidators.date("postEventForestCoverDate", r.postEventForestCoverDate(), DATE_FORMAT, AFTER,
        "YYYY-MM-DD", false));
    v.add(LegacyValidators.required("preEventForestCoverDate", r.preEventForestCoverDate(), BEFORE));
    v.add(LegacyValidators.required("postEventForestCoverDate", r.postEventForestCoverDate(), AFTER));
    v.add(beforeLessThanAfter(r.preEventForestCoverDate(), r.postEventForestCoverDate()));
    v.add(LegacyValidators.yearInRange("preEventForestCoverDate", r.preEventForestCoverDate(), BEFORE));
    v.add(LegacyValidators.yearInRange("postEventForestCoverDate", r.postEventForestCoverDate(), AFTER));
    return v;
  }

  /**
   * "Submit": the Save rules, then {@code checkedReasonRequired}, {@code authorizationCheckRequired} and
   * {@code amdStatusAmendmentRequired} (opening AMD or SUB and no amendment opening id).
   */
  public static Violations submit(Frpa108Views.SaveRequest r, String openingStatusCode, Long amendmentOpeningId) {
    Violations v = save(r);
    if (!y(r.causeDamageInd()) && !y(r.dueDiligenceInd()) && !y(r.obligationMetInd())
        && !y(r.officiallyInducedErrorInd())) {
      v.add(RuleViolation.error(ELIGIBILITY));
    }
    if (!y(r.authorizationCheckedInd())) {
      v.add(RuleViolation.fieldError("authorizationCheckedInd", REQUIRED, "Authorized CheckBox"));
    }
    String s = openingStatusCode == null ? "" : openingStatusCode;
    if (("AMD".equalsIgnoreCase(s) || "SUB".equalsIgnoreCase(s)) && amendmentOpeningId == null) {
      v.add(RuleViolation.error(AMENDMENT_REQUIRED));
    }
    return v;
  }

  /**
   * {@code forestCoverDatesCompare}: {@code DateLessThanGreaterThanValidator(pre, post, "<")}; a blank "before" or
   * any unparsable date passes; otherwise "Before Event Date must be less than After Event Date.".
   */
  static RuleViolation beforeLessThanAfter(String pre, String post) {
    if (pre == null || pre.isEmpty() || post == null) return null;
    LocalDate d1 = LegacyValidators.parse(pre);
    LocalDate d2 = LegacyValidators.parse(post);
    if (d1 == null || d2 == null) return null;
    return d1.isBefore(d2) ? null : RuleViolation.fieldError("preEventForestCoverDate", LESS_THAN, BEFORE, AFTER);
  }

  /**
   * "Save Activity", in registration order: base, fund, cost required; cost integer; area required; the Area chain
   * ({@code treatmentAmountRange}, decimals, float, FloatRange: first error wins); area &lt;= NAR; the four
   * expired-code checks; cost range 1..99999999.
   *
   * @param narArea the tombstone's NAR (legacy {@code p_nar_area})
   * @param codes   a code list by lookup code (for the expiry checks)
   */
  public static Violations saveActivity(Frpa108Views.RegimeRequest r, String narArea,
      Function<String, List<CodeEntry>> codes, LocalDate today) {
    Violations v = new Violations();
    v.add(LegacyValidators.required("silvBaseCode", r.silvBaseCode(), "Activity Base"));
    v.add(LegacyValidators.required("silvFundSourceCode", r.silvFundSourceCode(), "Funding Source"));
    v.add(LegacyValidators.required("fundingCost", r.fundingCost(), "Cost"));
    v.add(LegacyValidators.integer("fundingCost", r.fundingCost(), "Cost", false, true));
    v.add(LegacyValidators.required("treatmentAmount", r.treatmentAmount(), "Area"));
    v.add(areaChain(r.treatmentAmount()));
    v.add(areaWithinNar(r.treatmentAmount(), narArea));
    v.add(LegacyValidators.codeExpiry("silvBaseCode", r.silvBaseCode(), "Activity Base Codes", "",
        codes.apply(BASE_CODES), today));
    v.add(LegacyValidators.codeExpiry("silvTechniqueCode", r.silvTechniqueCode(), "Technique Codes", "",
        codes.apply(TECHNIQUE_CODES), today));
    v.add(LegacyValidators.codeExpiry("silvMethodCode", r.silvMethodCode(), "Method Codes", "",
        codes.apply(METHOD_CODES), today));
    v.add(LegacyValidators.codeExpiry("silvFundSourceCode", r.silvFundSourceCode(), "Fund Source Codes", "",
        codes.apply(FUND_CODES), today));
    v.add(LegacyValidators.integerLimits("fundingCost", r.fundingCost(), "Cost", 1, 99999999));
    return v;
  }

  /** The Area chain (form :228-230, :133-156, :494-500): the first failing validator's message. */
  static RuleViolation areaChain(String area) {
    RuleViolation e = treatmentAmountRange(area);
    if (e == null) e = LegacyValidators.decimalPlaces("treatmentAmount", area, "Area", DECIMAL_PLACES, 1);
    if (e == null) e = LegacyValidators.floatField("treatmentAmount", area, "Area", false);
    if (e == null) e = LegacyValidators.floatRange("treatmentAmount", area, "Area", 0, 999999999.9, false);
    return e;
  }

  /** {@code treatmentAmountRange}: a parsable area over 999999999.9. */
  static RuleViolation treatmentAmountRange(String area) {
    if (area == null || area.isEmpty()) return null;
    try {
      if (Double.parseDouble(area) > 999999999.9) {
        return RuleViolation.fieldError("treatmentAmount", LESS_THAN_EQUAL, "Area", "999999999.9");
      }
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /** {@code activityAreaLessThenNarValidator}: both non-blank, compared as Float. */
  static RuleViolation areaWithinNar(String area, String nar) {
    if (area == null || area.isBlank() || nar == null || nar.isBlank()) return null;
    try {
      if (Float.parseFloat(area) > Float.parseFloat(nar)) {
        return RuleViolation.fieldError("treatmentAmount", LESS_THAN_EQUAL, "Activity Regime Area", "Total NAR");
      }
    } catch (NumberFormatException e) {
      return null;
    }
    return null;
  }

  /** "Not Approve" / "Reject": {@code rejectCommentRequired}. */
  public static Violations reject(String rejectComment) {
    return new Violations().add(LegacyValidators.required("rejectComment", rejectComment, "Reject Comment"));
  }

  /**
   * "Save Attachment": {@code fileSizeValidator} (a new attachment with an empty file), {@code maxAttachmentsValidator}
   * (5 already and a new one), {@code attachmentDescriptionValidator} (each offending character, in order). Server
   * additions (S-items): the description is required (legacy {@code descriptionMandatoryCheck} alert, browser only)
   * and at most 120 bytes (legacy failed on the column).
   */
  public static Violations attachment(String description, boolean isNew, long fileSize, int existingCount) {
    Violations v = new Violations();
    String d = description == null ? "" : description;
    if (d.trim().isEmpty()) {
      v.add(RuleViolation.fieldError("description", DESCRIPTION_REQUIRED));
    } else if (d.getBytes(StandardCharsets.UTF_8).length > MAX_DESCRIPTION_BYTES) {
      v.add(RuleViolation.fieldError("description", INVALID_LENGTH, "Description",
          String.valueOf(MAX_DESCRIPTION_BYTES)));
    }
    if (isNew && fileSize == 0) v.add(RuleViolation.fieldError("file", EMPTY_FILE));
    if (isNew && existingCount >= MAX_ATTACHMENT_COUNT) {
      v.add(RuleViolation.error(MAX_ATTACHMENTS, String.valueOf(MAX_ATTACHMENT_COUNT)));
    }
    StringBuilder bad = new StringBuilder();
    for (int i = 0; i < d.length(); i++) {
      if (INVALID_ATTACHMENT_CHARACTERS.indexOf(d.charAt(i)) != -1) bad.append(d.charAt(i));
    }
    if (bad.length() > 0) v.add(RuleViolation.fieldError("description", INVALID_CHARS, bad.toString()));
    return v;
  }

  static boolean y(String s) {
    return "Y".equals(s);
  }

  /** A checkbox value as the table stores it (NOT NULL): 'Y' or 'N'. */
  static String yn(String s) {
    return y(s) ? "Y" : "N";
  }
}
