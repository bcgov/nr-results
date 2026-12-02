package ca.bc.gov.nrs.results.api.opening.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Results301OpeningInquiryForm: forceFormats("save") and the Save validators in registration order. */
class OpeningInquiryFormTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
  private static final OpeningInquiryForm.Loaded LOADED =
      new OpeningInquiryForm.Loaded("", "FTML", "", "", "", "", "", "", "");

  static OpeningInquiryForm.Values values(String gross, String spExempt, String category) {
    return new OpeningInquiryForm.Values("92A", "7", "1.2", "12", "", spExempt, "APP", category, "", "", "", "",
        "", "", "", "", "", "", "", gross, "N");
  }

  private static List<String> keys(OpeningInquiryForm.Values v, String cutBlock) {
    try {
      OpeningInquiryForm.validate(v, LOADED, cutBlock, c -> List.of(), TODAY).throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations().stream().map(RuleViolation::key).toList();
    }
  }

  @Test
  void forceFormatsDefaultsMaxAccessFormatsTheOpeningAndMovesSpecies2() {
    OpeningInquiryForm.Values v = new OpeningInquiryForm.Values("92a", "7", "", "12", "", "", "", "", "", "", "",
        "", "FDI", "", "", "", "", "", "", "10", "N");
    OpeningInquiryForm.Values f = OpeningInquiryForm.forceFormats(v);
    assertThat(f.maxAllowPermntAccessPct()).isEqualTo("7");
    assertThat(f.openingNumber1()).isEqualTo(" 92A");
    assertThat(f.openingNumber2()).isEqualTo("007");
    assertThat(f.openingNumber3()).isEqualTo("0.0");
    assertThat(f.openingNumber4()).isEqualTo("  12");
    assertThat(f.prevTreeSpp1Code()).isEqualTo("FDI");
    assertThat(f.prevTreeSpp2Code()).isEmpty();
  }

  @Test
  void blankGrossAreaAndCategoryAreReportedInLegacyOrder() {
    assertThat(keys(values("", "", ""), "")).containsExactly("sil.error.usr.required", "sil.error.usr.required");
  }

  @Test
  void eachGrossAreaValidatorReportsSeparately() {
    assertThat(keys(values("abc", "", "FTML"), "")).containsExactly("sil.error.usr.numeric.float.type");
    assertThat(keys(values("-1.12345", "", "FTML"), ""))
        .containsExactly("sil.error.usr.float.negative", "results.web.error.maxDecimalsExceeded");
  }

  @Test
  void spExemptMandatoryWithACutBlockAndBlankWithout() {
    assertThat(keys(values("10", "", "FTML"), "B1")).containsExactly("sil.error.usr.required");
    assertThat(keys(values("10", "Y", "FTML"), "")).containsExactly("results.web.usr.database.record.noSpExempt");
    assertThat(keys(values("10", "Y", "FTML"), "B1")).isEmpty();
  }

  @Test
  void anExpiredCategoryIsRefusedUnlessItWasLoaded() {
    List<CodeEntry> cats = List.of(new CodeEntry("OLD", "Old", "1900-01-01", "2000-01-01"),
        new CodeEntry("FTML", "Major", "1900-01-01", "2000-01-01"));
    assertThatThrownBy(() -> OpeningInquiryForm.validate(values("10", "", "OLD"), LOADED, "",
            c -> c.equals("results.lookup.categoryCodes") ? cats : List.of(), TODAY).throwIfAny())
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("Opening Category", "OLD"));
    OpeningInquiryForm.validate(values("10", "", "FTML"), LOADED, "",
        c -> c.equals("results.lookup.categoryCodes") ? cats : List.of(), TODAY).throwIfAny();
  }
}
