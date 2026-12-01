package ca.bc.gov.nrs.results.api.opening.add;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * The Java side of RESULTS302 Save ({@code Results302AddOpeningForm}):
 * {@code forceFormats("save")} then the "Save" validators in registration order
 * (lines 265-296). The conditional-required pre-harvest validators and the negative
 * Site Index check exist in the form but were never registered (kept off).
 */
public final class AddOpeningForm {

  private AddOpeningForm() {}

  /**
   * {@code forceFormats} (lines 400-426): opening parts formatted; licence, CP and block
   * upper-cased (not trimmed); Species 2 moves to a blank Species 1; a blank Maximum
   * Allowable Permanent Access becomes "7".
   */
  public static AddOpeningRequest forceFormats(AddOpeningRequest r) {
    OpeningNumber.Parts parts = OpeningNumber.format(r.openingNumber1(), r.openingNumber2(), r.openingNumber3(),
        r.openingNumber4());
    String spp1 = nz(r.prevTreeSpp1Code());
    String spp2 = nz(r.prevTreeSpp2Code());
    if (spp1.trim().isEmpty() && !spp2.trim().isEmpty()) {
      spp1 = spp2;
      spp2 = "";
    }
    String max = nz(r.maxAllowPermntAccessPct()).isEmpty() ? "7" : r.maxAllowPermntAccessPct();
    return new AddOpeningRequest(nz(r.adminDistrictNo()), nz(r.openCategoryCode()), parts.p1(), parts.p2(),
        parts.p3(), parts.p4(), nz(r.openingLocnName()), upper(r.forestFileId()), upper(r.cuttingPermitId()),
        upper(r.cutBlockId()), max, nz(r.openingGrossArea()), nz(r.approveDate()), nz(r.prevStandTypeCode()), spp1,
        spp2, nz(r.ageClassCode()), nz(r.prevHeightClassCode()), nz(r.prevStockingClassCode()),
        nz(r.prevSiteIndex()), nz(r.prevSiteIndexSourceCode()), "Y".equals(r.includeExhibitAInd()) ? "Y" : "N");
  }

  /**
   * The "Save" validators in order. The expired-code checks have no loaded value to
   * exempt (a new form), so any expired code is refused.
   */
  public static Violations validate(AddOpeningRequest r, Function<String, List<CodeEntry>> codes, LocalDate today) {
    Violations out = new Violations();
    out.add(OpeningNumber.validate(r.openingNumber1(), r.openingNumber2(), r.openingNumber3(), r.openingNumber4(),
        "Opening", false, true));
    out.add(LegacyValidators.required("adminDistrictNo", r.adminDistrictNo(), "Org Unit"));
    out.add(LegacyValidators.required("openCategoryCode", r.openCategoryCode(), "Opening Category"));
    // addValidatorChain: the range check only runs when the float check passed.
    RuleViolation grossFloat = LegacyValidators.floatField("openingGrossArea", r.openingGrossArea(), "Gross Area", true);
    out.add(grossFloat != null ? grossFloat
        : LegacyValidators.floatRange("openingGrossArea", r.openingGrossArea(), "Gross Area", 0.0, 9999999.9999, false));
    out.add(LegacyValidators.approvalDate("approveDate", r.approveDate(), "Approval Date", true, today));
    out.add(LegacyValidators.floatField("maxAllowPermntAccessPct", r.maxAllowPermntAccessPct(),
        "Maximum Allowable Permanent Access", false));
    out.add(LegacyValidators.floatRange("maxAllowPermntAccessPct", r.maxAllowPermntAccessPct(),
        "Maximum Allowable Permanent Access", 0.0, 99.9, false));
    out.add(LegacyValidators.integer("prevSiteIndex", r.prevSiteIndex(), "Site Index", false, true));
    out.add(LegacyValidators.codeExpiry("prevStandTypeCode", r.prevStandTypeCode(), "Prev Stand Type", "",
        codes.apply("results.lookup.stockingStatusCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevTreeSpp1Code", r.prevTreeSpp1Code(), "SP1", "",
        codes.apply("results.lookup.treeSpeciesCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevTreeSpp2Code", r.prevTreeSpp2Code(), "SP2", "",
        codes.apply("results.lookup.treeSpeciesCodes"), today));
    out.add(LegacyValidators.codeExpiry("ageClassCode", r.ageClassCode(), "Age Class", "",
        codes.apply("results.lookup.ageClassCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevHeightClassCode", r.prevHeightClassCode(), "Height Class", "",
        codes.apply("results.lookup.heightClassCodes"), today));
    out.add(LegacyValidators.codeExpiry("prevStockingClassCode", r.prevStockingClassCode(), "Stocking Class", "",
        codes.apply("results.lookup.stockingClassCodes"), today));
    return out;
  }

  private static String upper(String s) {
    return s == null ? "" : s.toUpperCase(Locale.ROOT);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
