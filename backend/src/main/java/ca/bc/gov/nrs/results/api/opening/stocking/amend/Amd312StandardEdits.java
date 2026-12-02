package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.EditOpening;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.PriorRegime;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.Regime;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Dao.SpatialDates;
import ca.bc.gov.nrs.results.api.opening.stocking.common.EditSsid;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_STANDARDS.edit_standard_amd} online path
 * ({@code p_submission_ind='N'}, {@code p_edit_ssid_action='U'}), with
 * {@code edit_ssid} and {@code RESULTS_VALIDATE_BGC} (PACKAGE_BODIES
 * V9.00880 lines 1751-2367, 275-480; FUNCTIONS RESULTS_VALIDATE_BGC).
 * Every rule appends and none stops the others, in legacy order.
 * Submission-only rules (247, 198, 306/307, 241) are not ported.
 */
@Component
class Amd312StandardEdits {

  /** RESULTS_CONSTANTS.C_SSID_GRACE_PERIOD_DATE. */
  static final LocalDateTime SSID_GRACE_PERIOD = LocalDate.of(2007, 12, 31).atStartOfDay();
  /** RESULTS_CONSTANTS.C_RESULTS_PROD_RLS_DATE. */
  static final LocalDate RESULTS_PROD_RLS_DATE = LocalDate.of(2003, 12, 1);
  /** RESULTS_CONSTANTS.C_SPATIAL_CONVERSION_DATE. */
  static final LocalDateTime SPATIAL_CONVERSION_DATE = LocalDate.of(2005, 5, 1).atStartOfDay();
  /** The hard-coded regimeSPExempt cut-off. */
  static final LocalDate SP_EXEMPT_REGIME_DATE = LocalDate.of(2002, 12, 17);

  private final Amd312Dao dao;

  Amd312StandardEdits(Amd312Dao dao) {
    this.dao = dao;
  }

  /** The errors and the BEC values as RESULTS_VALIDATE_BGC wrote them back (IN OUT params, later saved). */
  record Result(List<RuleViolation> errors, BecFields bec) {}

  /**
   * @param ssuId        null when adding
   * @param clientNumber the opening's client (legacy passed P_CLIENT_NUMBER, not the user's)
   */
  Result edit(long openingId, Long ssuId, String standardsUnitId, BigDecimal maxSoilPct, BecFields bec,
      Long regimeId, BigDecimal netArea, String clientNumber) {
    List<RuleViolation> errors = new ArrayList<>();
    EditOpening op = dao.editOpening(openingId);

    // b_new_rec: in neither SSU_AMD nor the live SSU; the old regime from AMD first.
    PriorRegime prior = ssuId == null ? new PriorRegime(false, null)
        : dao.regimeOf("stocking_standard_unit_amd", ssuId);
    if (ssuId != null && !prior.found()) prior = dao.regimeOf("stocking_standard_unit", ssuId);
    boolean newRec = !prior.found();
    Long oldRegime = prior.regimeId();

    // 1. SUExists: NVL(p_ssu,0) != the found id (no row: NULL comparison, no error).
    Long sameLabel = dao.amdSuByLabel(openingId, standardsUnitId);
    if (sameLabel != null && sameLabel.longValue() != (ssuId == null ? 0L : ssuId)) {
      errors.add(RuleViolation.error("results.web.usr.database.record.SUExists"));
    }

    // 3. Spatial (online too).
    SpatialDates sp = dao.spatialDates(openingId, op.openCategoryCode());
    if (spatialRequired(sp, op.approveDate())) {
      errors.add(RuleViolation.error("results.web.usr.database.record.spatialReqd", nz(op.openCategoryCode()),
          sp.required().toLocalDate().toString()));
    }

    // 4. SUUpdateRegime (75).
    if (!newRec && regimeId != null && ssuId != null
        && Amd312Milestones.freeGrowingDeclared(dao.milestones(ssuId))
        && !regimeId.equals(oldRegime == null ? -99999L : oldRegime)
        && sp.now().isAfter(SSID_GRACE_PERIOD)) {
      errors.add(RuleViolation.error("results.web.usr.database.record.SUUpdateRegime"));
    }

    // 5. SUNetAreaZero: NVL(net,-1) < 0, so NULL is rejected here (the code accepts 0).
    if (netArea == null || netArea.signum() < 0) {
      errors.add(RuleViolation.error("results.web.usr.database.record.SUNetAreaZero"));
    }
    // 6. net > gross (NULL gross: no error).
    if (netArea != null && op.openingGrossArea() != null && netArea.compareTo(op.openingGrossArea()) > 0) {
      errors.add(RuleViolation.error("results.web.usr.database.record.SUNetAreaOpening"));
    }
    // 7. total NAR > gross, both NVL 0.
    BigDecimal total = dao.totalNetArea(openingId, ssuId, netArea);
    BigDecimal gross = op.openingGrossArea() == null ? BigDecimal.ZERO : op.openingGrossArea();
    if ((total == null ? BigDecimal.ZERO : total).compareTo(gross) > 0) {
      errors.add(RuleViolation.error("results.web.usr.database.gross.area"));
    }

    // 10. BEC validity, only with a zone; the function rewrites the entered values.
    BecFields b = bec;
    if (!b.bgcZoneCode().isEmpty()) {
      BecFields canonical = dao.validateBgc(b);
      if (canonical == null) {
        boolean siteInfo = !b.becSiteSeriesCd().isEmpty() || !b.becSiteSeriesPhaseCd().isEmpty()
            || !b.becSeral().isEmpty();
        errors.add(RuleViolation.error(siteInfo ? "results.web.usr.database.record.badBECSiteSeries"
            : "results.web.usr.database.record.badBEC"));
      } else {
        b = canonical;
      }
    }
    // 11. badBECZone
    if (!b.bgcSubzoneCode().isEmpty() && b.bgcZoneCode().isEmpty()) {
      errors.add(RuleViolation.error("results.web.usr.database.record.badBECZone"));
    }
    // 12. badBECSPExempt
    if (newRec && (b.bgcSubzoneCode().isEmpty() || b.bgcZoneCode().isEmpty())
        && op.openCategoryCode() != null && dao.sitePlanCategory(op.openCategoryCode())) {
      errors.add(RuleViolation.error("results.web.usr.database.record.badBECSPExempt"));
    }
    // 13. maxAllowSDP100 (online too in the AMD variant)
    if (maxSoilPct != null && maxSoilPct.compareTo(BigDecimal.valueOf(100)) > 0) {
      errors.add(RuleViolation.error("results.web.usr.database.record.maxAllowSDP100"));
    }
    // 14. regimeSPExempt
    if (newRec && regimeId == null && "N".equals(op.spExemptInd()) && op.approveDate() != null
        && !op.approveDate().isBefore(SP_EXEMPT_REGIME_DATE)) {
      errors.add(RuleViolation.error("results.web.usr.database.record.regimeSPExempt"));
    }
    // 15. edit_ssid, always called (a no-op without a regime).
    errors.addAll(editSsid(regimeId, ssuId, op.adminDistrictNo(), clientNumber, sp.now().toLocalDate()));
    return new Result(errors, b);
  }

  /**
   * The spatial rule with PL/SQL three-valued logic:
   * {@code SYSDATE > req AND NOT (NVL(approve, NULL) < 2003-12-01 AND sp < 2005-05-01)}.
   * A NULL required date never fails; a NULL approval date fails only when
   * spatial was entered on or after the conversion date.
   */
  static boolean spatialRequired(SpatialDates sp, LocalDate approveDate) {
    if (sp.required() == null || !sp.now().isAfter(sp.required())) return false;
    LocalDateTime entry = sp.spatialEntry() == null ? LocalDate.of(1, 1, 1).atStartOfDay() : sp.spatialEntry();
    boolean converted = entry.isBefore(SPATIAL_CONVERSION_DATE);
    Boolean early = approveDate == null ? null : approveDate.isBefore(RESULTS_PROD_RLS_DATE);
    // inner = early AND converted; NOT inner must be TRUE.
    Boolean inner;
    if (Boolean.FALSE.equals(early) || !converted) {
      inner = Boolean.FALSE;
    } else if (early == null) {
      inner = null;
    } else {
      inner = Boolean.TRUE;
    }
    return Boolean.FALSE.equals(inner);
  }

  /**
   * {@code RESULTS_STANDARDS.edit_ssid} (the shared {@link EditSsid}) with action 'U' and
   * {@code p_standards_unit_id} = the stocking standard unit id (28JUN2017):
   * "changed" means the live SU exists with a different or no regime.
   */
  List<RuleViolation> editSsid(Long regimeId, Long ssuId, Long adminDistrictNo, String clientNumber, LocalDate today) {
    List<RuleViolation> errors = new ArrayList<>();
    if (regimeId == null) return errors;
    Regime r = dao.regime(regimeId);
    // c_ssid with the expiry / effective test against SYSDATE's day (the shared check compares it as a flag).
    EditSsid.RegimeFacts facts = r == null ? null : new EditSsid.RegimeFacts(r.statusCode(),
        (r.expiryDate() != null && r.expiryDate().isBefore(today))
            || (r.effectiveDate() != null && r.effectiveDate().isAfter(today)),
        r.numberOfClients());
    EditSsid.check(BigDecimal.valueOf(regimeId), facts, () -> {
      PriorRegime live = ssuId == null ? new PriorRegime(false, null) : dao.regimeOf("stocking_standard_unit", ssuId);
      return new EditSsid.Prior(live.found(), live.regimeId() == null ? null : BigDecimal.valueOf(live.regimeId()));
    }, "U", clientNumber, () -> dao.regimeHasClient(regimeId, clientNumber),
        () -> dao.regimeCoversDistrict(regimeId, adminDistrictNo), errors);
    return errors;
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
