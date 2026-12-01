package ca.bc.gov.nrs.results.api.opening.annualsilv;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Dao.FileFacts;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Dao.StoredRow;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.SaveRequest;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS341 rules (Results341AnnualSilvAccompForm validators / isSaveEnabled, is_user_authorized). */
class Annual341RulesTest {

  static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
  static final Annual341Rules.CodeLists NO_CODES = new Annual341Rules.CodeLists(List.of(), List.of(), List.of(),
      List.of());

  static final UserContext MINISTRY = new UserContext("IDIR\\M", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  static final UserContext HQ = new UserContext("IDIR\\H", "RESULTS_UPDATE", true, 1617L, "H", "", "");
  static final UserContext BCTS = new UserContext("IDIR\\B", "RESULTS_UPDATE", true, 1817L, "T", "00012345", "00");
  static final UserContext LICENSEE = new UserContext("BCEID\\L", "RESULTS_UPDATE", false, null, "", "00012345", "00");

  static final FileFacts FILE = new FileFacts("00012345", "00", "1817", "ACME", "1", "Y");

  static Annual341Rules.Lookups lookups(boolean xref, boolean fund) {
    return new Annual341Rules.Lookups() {
      @Override
      public boolean activityXrefExists(String base, String technique, String method) {
        return xref;
      }

      @Override
      public boolean baseFundValid(String base, String fund2) {
        return fund;
      }
    };
  }

  static SaveRequest req(String base, String tech, String method, String fund, String area) {
    return new SaveRequest("1817", "A12345", "2026", base, tech, method, fund, area, null);
  }

  static List<String> keys(List<RuleViolation> v) {
    return v.stream().map(RuleViolation::key).toList();
  }

  @Test
  void goNeedsDistrictLicenceAndFiscalYear() {
    List<RuleViolation> v = Annual341Rules.criteria("", "", null);
    assertThat(v).extracting(RuleViolation::field).containsExactly("orgUnitNo", "forestFileId", "fiscalYear");
    assertThat(v.get(0).args()).containsExactly("District");
    assertThat(v.get(1).args()).containsExactly("Licence");
    assertThat(v.get(2).args()).containsExactly("Fiscal Year Ending");
    assertThat(Annual341Rules.criteria("1817", "A1", "2026")).isEmpty();
    assertThat(keys(Annual341Rules.criteria("x", "A1", "2026"))).containsExactly("sil.error.usr.invalid.value");
  }

  @Test
  void licenceIsUpperCasedOnGo() {
    assertThat(Annual341Rules.licence("a12x")).isEqualTo("A12X");
  }

  @Test
  void baseChainStopsAtTheFirstFailure() {
    List<RuleViolation> v = Annual341Rules.saveForm(req("", "", "", "FTL", "1"), lookups(false, false), NO_CODES,
        null, TODAY);
    assertThat(keys(v)).containsExactly("sil.error.usr.required");
    v = Annual341Rules.saveForm(req("PL", "", "", "FTL", "1"), lookups(false, false), NO_CODES, null, TODAY);
    assertThat(v).singleElement().satisfies(x -> {
      assertThat(x.key()).isEqualTo("sil.error.usr.invalid.value");
      assertThat(x.args()).containsExactly("Activity Base/Technique/Method Combination");
    });
  }

  @Test
  void baseFundCombinationIsCheckedOnTheEditorValues() {
    List<RuleViolation> v = Annual341Rules.saveForm(req("PL", "", "", "XX", "1"), lookups(true, false), NO_CODES,
        null, TODAY);
    assertThat(v).singleElement().satisfies(x -> {
      assertThat(x.key()).isEqualTo("results.web.error.invalid.value");
      assertThat(x.args()).containsExactly("Activity Base/Funding Source Combination");
    });
  }

  @Test
  void fundAndAreaAreRequired() {
    List<RuleViolation> v = Annual341Rules.saveForm(req("PL", "", "", "", ""), lookups(true, true), NO_CODES, null,
        TODAY);
    assertThat(v).extracting(RuleViolation::field).containsExactly("fundSourceCode", "area");
  }

  @Test
  void techniqueIsMandatoryWhenMethodIsEntered() {
    List<RuleViolation> v = Annual341Rules.saveForm(req("PL", "", "CABLE", "FTL", "1"), lookups(true, true),
        NO_CODES, null, TODAY);
    assertThat(v).singleElement().satisfies(x -> {
      assertThat(x.key()).isEqualTo("sil.error.usr.mandatory");
      assertThat(x.args()).containsExactly("Technique", "Method", "entered");
    });
  }

  @Test
  void areaChainFloatThenRangeThenOneDecimal() {
    assertThat(keys(Annual341Rules.saveForm(req("PL", "", "", "FTL", "abc"), lookups(true, true), NO_CODES, null,
        TODAY))).containsExactly("sil.error.usr.numeric.float.type");
    assertThat(keys(Annual341Rules.saveForm(req("PL", "", "", "FTL", "0.05"), lookups(true, true), NO_CODES, null,
        TODAY))).containsExactly("sil.error.usr.field.range");
    assertThat(keys(Annual341Rules.saveForm(req("PL", "", "", "FTL", "1.25"), lookups(true, true), NO_CODES, null,
        TODAY))).containsExactly("results.web.error.maxDecimalsExceeded");
    assertThat(Annual341Rules.saveForm(req("PL", "", "", "FTL", "12.5"), lookups(true, true), NO_CODES, null,
        TODAY)).isEmpty();
  }

  @Test
  void expiredCodesAreRefusedUnlessTheRowAlreadyHadThem() {
    CodeEntry expired = new CodeEntry("OLD", "Old fund", "1990-01-01", "2000-01-01");
    Annual341Rules.CodeLists codes = new Annual341Rules.CodeLists(List.of(), List.of(), List.of(), List.of(expired));
    assertThat(keys(Annual341Rules.saveForm(req("PL", "", "", "OLD", "1"), lookups(true, true), codes, null, TODAY)))
        .containsExactly("sil.web.error.usr.code-expired");
    StoredRow loaded = new StoredRow(5, 1817, "A12345", 2026, "PL", "", "", "OLD", 1);
    assertThat(Annual341Rules.saveForm(req("PL", "", "", "OLD", "1"), lookups(true, true), codes, loaded, TODAY))
        .isEmpty();
  }

  @Test
  void viewIsMinistryOrTheLicenceClient() {
    assertThat(Annual341Rules.viewAuthorized(null, MINISTRY)).isFalse();
    assertThat(Annual341Rules.viewAuthorized(FILE, MINISTRY)).isTrue();
    assertThat(Annual341Rules.viewAuthorized(FILE, LICENSEE)).isTrue();
    UserContext other = new UserContext("BCEID\\O", null, false, null, "", "00099999", "00");
    assertThat(Annual341Rules.viewAuthorized(FILE, other)).isFalse();
  }

  @Test
  void updateForBctsNeedsTheSaleOrgUnitToBeTheDistrict() {
    assertThat(Annual341Rules.updateAuthorized(FILE, MINISTRY, "9999")).isTrue();
    assertThat(Annual341Rules.updateAuthorized(FILE, BCTS, "1817")).isTrue();
    assertThat(Annual341Rules.updateAuthorized(FILE, BCTS, "1818")).isFalse();
    assertThat(Annual341Rules.updateAuthorized(FILE, LICENSEE, "1")).isTrue();
    assertThat(Annual341Rules.updateAuthorized(null, MINISTRY, "1817")).isFalse();
  }

  @Test
  void saveButtonRule() {
    assertThat(Annual341Rules.buttonEnabled(MINISTRY, true, "9999", "", "N")).isTrue();
    assertThat(Annual341Rules.buttonEnabled(MINISTRY, false, "1817", "00012345", "")).isTrue();
    assertThat(Annual341Rules.buttonEnabled(MINISTRY, false, "1818", "00012345", "")).isFalse();
    assertThat(Annual341Rules.buttonEnabled(HQ, false, "1818", "00012345", "")).isTrue();
    assertThat(Annual341Rules.buttonEnabled(LICENSEE, false, "1818", "00012345", "")).isTrue();
    assertThat(Annual341Rules.buttonEnabled(LICENSEE, false, "1818", "00099999", "")).isFalse();
    assertThat(Annual341Rules.buttonEnabled(BCTS, false, "1818", "00012345", "N")).isFalse();
    assertThat(Annual341Rules.buttonEnabled(BCTS, false, "1818", "00012345", "Y")).isTrue();
  }

  @Test
  void removeFailureIsTheKeyedUnexpectedMessage() {
    RuleViolation v = Annual341Rules.removeFailed(0);
    assertThat(v.key()).isEqualTo("results.web.usr.database.unexpected");
    assertThat(v.args()).containsExactly("RESULTS_341_ANNUAL_SILV_ACCOMP", "REMOVE",
        "User defined exception on DELETE", "ROWCOUNT=0");
  }
}
