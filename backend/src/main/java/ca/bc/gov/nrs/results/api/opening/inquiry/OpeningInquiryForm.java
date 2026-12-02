package ca.bc.gov.nrs.results.api.opening.inquiry;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

/**
 * The Java side of RESULTS301 Save ({@code Results301OpeningInquiryForm}): the
 * {@code forceFormats("save")} step, then the "Save" validators in the order the form
 * registered them (lines 498-534). Form validation ran before the action (Struts
 * {@code validate}), so before the key-changed test and the package call.
 */
public final class OpeningInquiryForm {

  private OpeningInquiryForm() {}

  /** The save fields after {@code forceFormats} and after the server applied the read-only rules. */
  public record Values(
      String openingNumber1, String openingNumber2, String openingNumber3, String openingNumber4,
      String licenseeOpeningId, String spExemptInd, String openingStatusCode, String openCategoryCode,
      String distAdminZone, String tsbNumber, String prevStandTypeCode, String prevTreeSpp1Code,
      String prevTreeSpp2Code, String ageClassCode, String prevHeightClassCode, String prevStockingClassCode,
      String prevSiteIndex, String prevSiteIndexSourceCode, String maxAllowPermntAccessPct, String openingGrossArea,
      String includeExhibitAInd) {}

  /** The values the form was loaded with: the {@code CodeExpiryValidator} exemptions (lines 571-579). */
  public record Loaded(String prevStandTypeCode, String openCategoryCode, String prevTreeSpp1Code,
      String prevTreeSpp2Code, String ageClassCode, String prevHeightClassCode, String prevStockingClassCode,
      String prevSiteIndexSourceCode, String tsbNumber) {}

  /**
   * {@code forceFormats} for "save" (lines 897-925): a blank Maximum Allowable Permanent Access
   * becomes "7" (the "no default since 4.1" comment notwithstanding, the code still sets it),
   * the opening number parts are formatted, and Species 2 moves to a blank Species 1.
   */
  public static Values forceFormats(Values v) {
    String max = v.maxAllowPermntAccessPct() == null || v.maxAllowPermntAccessPct().isEmpty() ? "7"
        : v.maxAllowPermntAccessPct();
    OpeningNumber.Parts parts = OpeningNumber.format(v.openingNumber1(), v.openingNumber2(), v.openingNumber3(),
        v.openingNumber4());
    String spp1 = v.prevTreeSpp1Code();
    String spp2 = v.prevTreeSpp2Code();
    if (isBlank(spp1) && !isBlank(spp2)) {
      spp1 = spp2;
      spp2 = "";
    }
    return new Values(parts.p1(), parts.p2(), parts.p3(), parts.p4(), v.licenseeOpeningId(), v.spExemptInd(),
        v.openingStatusCode(), v.openCategoryCode(), v.distAdminZone(), v.tsbNumber(), v.prevStandTypeCode(), spp1,
        spp2, v.ageClassCode(), v.prevHeightClassCode(), v.prevStockingClassCode(), v.prevSiteIndex(),
        v.prevSiteIndexSourceCode(), max, v.openingGrossArea(), v.includeExhibitAInd());
  }

  /**
   * The "Save" validators, in registration order; every validator reports (one error each).
   *
   * @param cutBlockId the tombstone's cut block ({@code P_CUT_BLOCK_ID}) for the SP Exempt rule
   * @param codes      the legacy code list by lookup code (for the expired-code checks)
   */
  public static Violations validate(Values v, Loaded loaded, String cutBlockId,
      Function<String, List<CodeEntry>> codes, LocalDate today) {
    Violations out = new Violations();
    out.add(OpeningNumber.validate(v.openingNumber1(), v.openingNumber2(), v.openingNumber3(), v.openingNumber4(),
        "Opening", true, false));
    out.add(LegacyValidators.required("openCategoryCode", v.openCategoryCode(), "Opening Category"));
    out.add(LegacyValidators.integer("prevSiteIndex", v.prevSiteIndex(), "Site Index", false, true));
    out.add(LegacyValidators.floatField("maxAllowPermntAccessPct", v.maxAllowPermntAccessPct(),
        "Maximum Allowable Permanent Access", false));
    out.add(LegacyValidators.floatRange("maxAllowPermntAccessPct", v.maxAllowPermntAccessPct(),
        "Maximum Allowable Permanent Access", 0.0, 99.9, false));
    out.add(LegacyValidators.floatField("openingGrossArea", v.openingGrossArea(), "Gross Area", false));
    out.add(LegacyValidators.floatRange("openingGrossArea", v.openingGrossArea(), "Gross Area", 0.0, 9999999.9999,
        false));
    out.add(spExemptMandatory(v.spExemptInd(), cutBlockId));
    out.add(LegacyValidators.required("openingGrossArea", v.openingGrossArea(), "Gross Area"));
    out.add(LegacyValidators.decimalPlaces("openingGrossArea", v.openingGrossArea(), "Gross Area",
        "results.web.error.maxDecimalsExceeded", 4));
    out.add(LegacyValidators.codeExpiry("prevStandTypeCode", v.prevStandTypeCode(), "Prev Stand Type",
        loaded.prevStandTypeCode(), codes.apply("results.lookup.stockingStatusCodes"), today));
    out.add(LegacyValidators.codeExpiry("openCategoryCode", v.openCategoryCode(), "Opening Category",
        loaded.openCategoryCode(), codes.apply("results.lookup.categoryCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevTreeSpp1Code", v.prevTreeSpp1Code(), "SP1", loaded.prevTreeSpp1Code(),
        codes.apply("results.lookup.treeSpeciesCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevTreeSpp2Code", v.prevTreeSpp2Code(), "SP2", loaded.prevTreeSpp2Code(),
        codes.apply("results.lookup.treeSpeciesCodes"), today));
    out.add(LegacyValidators.codeExpiry("ageClassCode", v.ageClassCode(), "Age Class", loaded.ageClassCode(),
        codes.apply("results.lookup.ageClassCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevHeightClassCode", v.prevHeightClassCode(), "Height Class",
        loaded.prevHeightClassCode(), codes.apply("results.lookup.heightClassCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevStockingClassCode", v.prevStockingClassCode(), "Stocking Class",
        loaded.prevStockingClassCode(), codes.apply("results.lookup.stockingClassCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevSiteIndexSourceCode", v.prevSiteIndexSourceCode(), "Site Index Source",
        loaded.prevSiteIndexSourceCode(), codes.apply("results.lookup.siteIndexSrcCodes"), today));
    out.add(LegacyValidators.codeExpiry("tsbNumber", v.tsbNumber(), "TSB", loaded.tsbNumber(),
        codes.apply("results.lookup.tsbNumberCodes"), today));
    return out;
  }

  /**
   * {@code spExemptMandatory} (lines 309-331, PT #24217): with a cut block, SP Exempt is
   * mandatory; without one it must be blank ({@code results.web.usr.database.record.noSpExempt}).
   */
  static RuleViolation spExemptMandatory(String spExemptInd, String cutBlockId) {
    RuleViolation required = LegacyValidators.required("spExemptInd", spExemptInd, "SP Exempt");
    if (!isBlank(cutBlockId)) return required;
    return required == null ? RuleViolation.fieldError("spExemptInd", "results.web.usr.database.record.noSpExempt")
        : null;
  }

  static boolean isBlank(String s) {
    return s == null || s.trim().isEmpty();
  }
}
