package ca.bc.gov.nrs.results.api.opening.annualsilv;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Dao.FileFacts;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.SaveRequest;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * RESULTS341 rules, one method each: {@code Results341AnnualSilvAccompForm} validators and {@code isSaveEnabled}
 * (nr-results {@code web/form/Results341AnnualSilvAccompForm.java}), and {@code is_user_authorized} of
 * {@code RESULTS_341_ANNUAL_SILV_ACCOMP} (docs/legacy/screens.md "RESULTS341 ... Validation", docs/legacy/plsql-catalog.md
 * "RESULTS_341_ANNUAL_SILV_ACCOMP is_user_authorized").
 */
public final class Annual341Rules {

  private Annual341Rules() {}

  public static final String ACTION = "RESULTS341ANNUALSILVACCOMPACTION";
  public static final String SAVE = ACTION + "/Save";
  public static final String UPDATE = ACTION + "/Update";
  public static final String DELETE = ACTION + "/Delete";

  public static final String LICENCE_NOT_FOUND = "results.web.usr.database.record.LicenceNotFound";
  public static final String CANNOT_SAVE_LICENCE = "results.web.usr.database.record.cannotSaveLicence";
  public static final String SUMM_DUP = "results.web.usr.database.record.summDup";
  public static final String SUMM_DUP_ATU = "results.web.usr.database.record.summDupATU";
  public static final String MODIFIED_NO_PARAMS = "sil.web.usr.database.record.modified.no.params";
  public static final String UNEXPECTED = "results.web.usr.database.unexpected";
  public static final String NO_RECORD = "results.web.error.usr.noRecord";
  public static final String SAVE_SUCCESS = "results.web.warning.save.success";

  /** The code lists the Save expiry checks read (legacy {@code initFromRequest}). */
  public record CodeLists(List<CodeEntry> base, List<CodeEntry> technique, List<CodeEntry> method,
      List<CodeEntry> fund) {}

  /** Database checks the Save chain calls ({@code CheckActivityXrefIdBean}, {@code CheckResultsBaseFundBean}). */
  public interface Lookups {
    boolean activityXrefExists(String base, String technique, String method);

    boolean baseFundValid(String base, String fund);
  }

  // ── Go / Save header ──────────────────────────────────────────────────

  /** Go and Save: "District is mandatory.", "Licence is mandatory.", "Fiscal Year Ending is mandatory.". */
  public static List<RuleViolation> criteria(String orgUnitNo, String forestFileId, String fiscalYear) {
    List<RuleViolation> out = new ArrayList<>();
    add(out, LegacyValidators.required("orgUnitNo", orgUnitNo, "District"));
    add(out, LegacyValidators.required("forestFileId", forestFileId, "Licence"));
    add(out, LegacyValidators.required("fiscalYear", fiscalYear, "Fiscal Year Ending"));
    // New: the PL/SQL did TO_NUMBER on both (an Oracle error); both come from dropdowns.
    if (out.isEmpty()) {
      if (parseLong(orgUnitNo) == null) out.add(RuleViolation.fieldError("orgUnitNo", "sil.error.usr.invalid.value",
          "District"));
      if (parseLong(fiscalYear) == null) out.add(RuleViolation.fieldError("fiscalYear",
          "sil.error.usr.invalid.value", "Fiscal Year Ending"));
    }
    return out;
  }

  /** Legacy {@code forceFormats} on Go: the licence upper-cased. */
  public static String licence(String forestFileId) {
    return forestFileId == null ? "" : forestFileId.toUpperCase();
  }

  // ── Save form validators (legacy order) ───────────────────────────────

  /**
   * The Save validators after the three header ones, in legacy registration order: chain Base required → Activity
   * Base/Technique/Method combination → Activity Base/Funding Source combination; Funding Source required; Area
   * required; Technique when Method; chain Area float → range 0.1..9999999999.9 → 1 decimal; the four expiry checks.
   *
   * <p>Fixed: legacy's base/fund check tested {@code dataBean}'s (header) base and fund, which are always blank, so it
   * never ran; it now runs on the editor's values, as intended (the UI filter already offered only valid pairs).
   * The base expiry check reads {@code results.lookup.baseCodes}: legacy read the 341 base/technique/method xref list,
   * whose codes are "base;tech;method" and never equal a base code, so it never fired.
   *
   * @param loaded the stored row's codes on an update (a code the row already had passes the expiry check), else null
   */
  public static List<RuleViolation> saveForm(SaveRequest r, Lookups lookups, CodeLists codes,
      Annual341Dao.StoredRow loaded, LocalDate today) {
    List<RuleViolation> out = new ArrayList<>();
    RuleViolation base = LegacyValidators.required("baseCode", r.baseCode(), "Base");
    if (base == null) base = activityXref(r, lookups);
    if (base == null) base = baseFund(r, lookups);
    add(out, base);
    add(out, LegacyValidators.required("fundSourceCode", r.fundSourceCode(), "Funding Source"));
    add(out, LegacyValidators.required("area", r.area(), "Area (ha)"));
    add(out, techniqueWhenMethod(r));
    RuleViolation area = LegacyValidators.floatField("area", r.area(), "Area (ha)", false);
    if (area == null) area = LegacyValidators.floatRange("area", r.area(), "Area (ha)", 0.1, 9999999999.9, false);
    if (area == null) area = LegacyValidators.decimalPlaces("area", r.area(), "Area (ha)",
        "results.web.error.maxDecimalsExceeded", 1);
    add(out, area);
    add(out, LegacyValidators.codeExpiry("baseCode", nv(r.baseCode()), "Activity Base Codes",
        loaded == null ? "" : loaded.baseCode(), codes.base(), today));
    add(out, LegacyValidators.codeExpiry("techniqueCode", nv(r.techniqueCode()), "Technique Codes",
        loaded == null ? "" : loaded.techniqueCode(), codes.technique(), today));
    add(out, LegacyValidators.codeExpiry("methodCode", nv(r.methodCode()), "Method Codes",
        loaded == null ? "" : loaded.methodCode(), codes.method(), today));
    add(out, LegacyValidators.codeExpiry("fundSourceCode", nv(r.fundSourceCode()), "Fund Source Codes",
        loaded == null ? "" : loaded.fundSourceCode(), codes.fund(), today));
    return out;
  }

  /** {@code checkActXrefValidator}: {@code RESULTS_GET_ACT_XREF_ID} null → "Invalid Activity Base/Technique/Method Combination.". */
  static RuleViolation activityXref(SaveRequest r, Lookups lookups) {
    return lookups.activityXrefExists(blankToNull(r.baseCode()), blankToNull(r.techniqueCode()),
        blankToNull(r.methodCode())) ? null
        : RuleViolation.fieldError("baseCode", "sil.error.usr.invalid.value",
            "Activity Base/Technique/Method Combination");
  }

  /** {@code checkBaseFundValidator} (on the editor's values, see {@link #saveForm}). */
  static RuleViolation baseFund(SaveRequest r, Lookups lookups) {
    if (isBlank(r.baseCode()) || isBlank(r.fundSourceCode())) return null;
    return lookups.baseFundValid(r.baseCode(), r.fundSourceCode()) ? null
        : RuleViolation.fieldError("fundSourceCode", "results.web.error.invalid.value",
            "Activity Base/Funding Source Combination");
  }

  /** {@code techMethodRequiredValidator}: "Technique must be entered when Method is entered.". */
  static RuleViolation techniqueWhenMethod(SaveRequest r) {
    return hasValue(r.methodCode()) && !hasValue(r.techniqueCode())
        ? RuleViolation.fieldError("techniqueCode", "sil.error.usr.mandatory", "Technique", "Method", "entered")
        : null;
  }

  // ── authorization ─────────────────────────────────────────────────────

  /** {@code is_user_authorized('VIEW')}: the licence exists and the user is ministry or its 'A' client. */
  public static boolean viewAuthorized(FileFacts f, UserContext user) {
    if (f == null) return false;
    return user.ministry() || Objects.equals(f.clientNumber(), clientOrNull(user));
  }

  /**
   * {@code is_user_authorized('UPDATE')}: ministry without a client may update all; ministry with a client (BCTS) only
   * when {@code harvest_sale.bcts_org_unit} equals the district; otherwise the user must be the 'A' client (location
   * not compared).
   */
  public static boolean updateAuthorized(FileFacts f, UserContext user, String orgUnitNo) {
    if (f == null) return false;
    if (user.ministry()) {
      if (user.hasClient()) return f.bctsOrgUnit() != null && f.bctsOrgUnit().equals(orgUnitNo);
      return true;
    }
    return Objects.equals(f.clientNumber(), clientOrNull(user));
  }

  /**
   * {@code isSaveEnabled(user, licence, action, sb_fund_ind)} after the action check (the caller's): SYSTEM_ADMIN is
   * enabled; disabled for a ministry user with no client whose org unit is not the district and whose org level is
   * not H; a non-ministry user whose client is not the licence's client; a ministry user with a client (BCTS) when
   * {@code sb_fund_ind} is 'N'.
   *
   * @param headerClientNumber {@code dataBean.p_client_number} (the GET header's, "" when none)
   */
  public static boolean buttonEnabled(UserContext user, boolean systemAdmin, String districtOrgUnitNo,
      String headerClientNumber, String sbFundInd) {
    if (systemAdmin) return true;
    String userOrg = user.orgUnitNo() == null ? "" : user.orgUnitNo().toString();
    if (user.ministry() && !user.hasClient() && !userOrg.equals(nv(districtOrgUnitNo))
        && !"H".equalsIgnoreCase(user.orgLevel())) {
      return false;
    }
    if (!user.ministry() && !user.clientNumber().equals(nv(headerClientNumber))) return false;
    return !(user.ministry() && user.hasClient() && "N".equalsIgnoreCase(nv(sbFundInd)));
  }

  /** The keyed REMOVE failure: {@code ...unexpected:RESULTS_341_ANNUAL_SILV_ACCOMP,REMOVE,...,ROWCOUNT=n}. */
  public static RuleViolation removeFailed(int rowCount) {
    return RuleViolation.error(UNEXPECTED, "RESULTS_341_ANNUAL_SILV_ACCOMP", "REMOVE",
        "User defined exception on DELETE", "ROWCOUNT=" + rowCount);
  }

  // ── helpers ───────────────────────────────────────────────────────────

  /** {@code p_user_client_number}: legacy passed "" (NULL in Oracle) when the user has no client. */
  private static String clientOrNull(UserContext user) {
    return user.hasClient() ? user.clientNumber() : null;
  }

  static Long parseLong(String s) {
    try {
      return s == null ? null : Long.valueOf(s.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static String blankToNull(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  private static boolean hasValue(String s) {
    return s != null && !s.trim().isEmpty();
  }

  private static boolean isBlank(String s) {
    return s == null || s.isEmpty();
  }

  private static String nv(String s) {
    return s == null ? "" : s;
  }

  private static void add(List<RuleViolation> out, RuleViolation v) {
    if (v != null) out.add(v);
  }

  /** Adapter for {@link Annual341Dao}. */
  static Lookups lookups(Annual341Dao dao) {
    return new Lookups() {
      @Override
      public boolean activityXrefExists(String base, String technique, String method) {
        return dao.activityXrefExists(base, technique, method);
      }

      @Override
      public boolean baseFundValid(String base, String fund) {
        return dao.baseFundValid(base, fund);
      }
    };
  }
}
