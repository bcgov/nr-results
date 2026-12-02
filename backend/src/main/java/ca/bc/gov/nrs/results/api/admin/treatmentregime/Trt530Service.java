package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.Violations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS530 Treatment Regime List (legacy {@code Results530TreatmentRegimeAction}, docs/legacy/screens.md AD530):
 * list by org unit, Save (add / change), Delete. Also the regime delete of RESULTS531 (same
 * {@code RESULTS_530_TREATMENT_REGIME.REMOVE} / {@code RESULTS_531_TRMT_REG_ACT.remove} logic).
 */
@Service
public class Trt530Service {

  private final Trt530Dao dao;
  private final ValidateBgc validateBgc;

  public Trt530Service(Trt530Dao dao, ValidateBgc validateBgc) {
    this.dao = dao;
    this.validateBgc = validateBgc;
  }

  /** Go / screen entry with an org unit: {@code RESULTS_530_TREATMENT_REGIME.get}. */
  @Transactional(readOnly = true)
  public Trt530List list(Long orgUnitNo, UserContext user, boolean systemAdmin) {
    Violations v = new Violations().add(Trt530Rules.orgUnitRequired(orgUnitNo));
    v.throwIfAny();
    return new Trt530List(orgUnitNo, dao.list(orgUnitNo), Trt530Access.canMaintain(user, systemAdmin, orgUnitNo));
  }

  /**
   * Save ({@code handleSave} + {@code RESULTS_530_TREATMENT_REGIME.SAVE}). The form rules run first (Struts
   * validate), then the package rules; insert or change; the fresh list of the regime's org unit is returned
   * (legacy {@code clearRegime} + {@code handleGet} + "Save successful.").
   */
  @Transactional
  public Trt530List save(Trt530SaveRequest req, UserContext user, boolean systemAdmin) {
    BecFields bec = req.bec() == null ? new BecFields(null, null, null, null, null, null, null) : req.bec();
    String name = req.treatmentRegimeName() == null ? "" : req.treatmentRegimeName().trim();
    Long org;
    if (req.treatmentRegimeId() == null) {
      org = req.orgUnitNo();
    } else {
      org = dao.orgUnitOf(req.treatmentRegimeId());
      if (org == null) throw new BusinessRuleException(RevisionCheck.modified2()); // deleted meanwhile
    }
    // getEnableSave: ministry user and (System Admin or district jurisdiction).
    if (org != null) Trt530Access.requireMaintain(user, systemAdmin, org);

    Violations form = new Violations();
    Trt530Rules.formRules(form, name, bec, validateBgc::validate);
    form.throwIfAny();
    Violations pkg = new Violations();
    BecFields stored = Trt530Rules.packageRules(pkg, name, org, bec, validateBgc::validate);
    pkg.throwIfAny();

    if (req.treatmentRegimeId() == null) {
      dao.insert(name, org, stored, user);
    } else {
      if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
      dao.update(req.treatmentRegimeId(), req.revisionCount(), name, org, stored, user);
    }
    return new Trt530List(org, dao.list(org), Trt530Access.canMaintain(user, systemAdmin, org));
  }

  /**
   * Delete ({@code RESULTS_530_TREATMENT_REGIME.remove}): children check, then DELETE with the revision check.
   * Returns the regime's org unit (the caller reloads its list).
   */
  @Transactional
  public long delete(long regimeId, Trt530DeleteRequest req, UserContext user, boolean systemAdmin) {
    Long org = dao.orgUnitOf(regimeId);
    if (org == null) throw new BusinessRuleException(RevisionCheck.modified2());
    Trt530Access.requireMaintain(user, systemAdmin, org);
    new Violations().add(Trt530Rules.noChildren(dao.activityCount(regimeId))).throwIfAny();
    if (req == null || req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    dao.delete(regimeId, req.revisionCount());
    return org;
  }
}
