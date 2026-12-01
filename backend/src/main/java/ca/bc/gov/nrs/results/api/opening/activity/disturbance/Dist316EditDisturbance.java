package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuTolerance;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_ACTIVITY.edit_disturbance} and {@code is_dup_activity}, online mode ({@code p_submission_ind = 'N'},
 * as {@code RESULTS_316_DISTURB_RSLTS.edit} called it: nr-mof-db {@code PACKAGE_BODIES/V9.00847__RESULTS_ACTIVITY.sql}
 * 75-157 and 252-731; docs/legacy/plsql-catalog.md "RESULTS_ACTIVITY.edit_disturbance"). Every rule runs, in legacy
 * order, and the errors accumulate. One method per rule.
 *
 * <p>Online, the ESF temporary tables ({@code RESULTS_ACCUMU_*_TEMP}) are empty and {@code p_submission_org_unit_no}
 * is NULL, so rule 3 ({@code CPNoMark} / {@code MarkDistrict}) can never fire and rules 1 and 15 are ESF-only: they
 * are not run here (the ESF port, phase 9, adds the submission mode).
 */
@Component
public class Dist316EditDisturbance {

  static final String LICENCE_NOT_FOUND = "results.web.usr.database.record.LicenceNotFound";
  static final String DIST_TENURE = "results.web.usr.database.record.DistTenure";
  static final String DUP_ACTIVITY = "results.web.usr.database.record.DupActivity";
  static final String DIST_CODE = "results.web.usr.database.record.DistCode";
  static final String REQUIRED = "sil.error.usr.required";
  static final String DIST_TECHNIQUE = "results.web.usr.database.record.DistTechnique";
  static final String SYSTEM_VARIANT_PHASE = "results.web.usr.database.record.SilvSystemVariantPhase";
  static final String SYSTEM_CODE = "results.web.usr.database.record.SilvSystemCode";
  static final String SYSTEM_REQUIRED = "results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeRequired";
  static final String VARIANT_CODE = "results.web.usr.database.record.SilvSystemVariantCode";
  static final String PHASE_CODE = "results.web.usr.database.record.SilvSystemCutPhaseCode";
  static final String YEAR_RANGE = "sil.error.usr.date.invalid.yearRange";
  static final String LESS_EQUAL = "sil.error.usr.field.lessthanequal";
  static final String COMPLETE_DATE = "results.web.usr.database.record.DistCompleteDate";
  static final String END_DATE_MANDATORY = "results.web.error.distEndDateMandCompleteInd";
  static final String GROSS_AREA = "results.web.usr.database.record.DistGrossArea";
  static final String AREA_TOLERANCE = "results.web.usr.database.dist.area.tolerance";

  /** The edit_disturbance parameters 316 passes (NULLs as null; dates already converted). */
  public record Input(Long activityTreatmentUnitId, String activityLicenseeId, BigDecimal disturbanceGrossArea,
      long openingId, String openCategoryCode, LocalDate atuCompletionDate, String resultsInd, String silvBaseCode,
      String silvTechniqueCode, String forestFileId, String cuttingPermitId, String cutBlockId,
      String disturbanceCode, LocalDate disturbanceStartDate, String silvSystemCode, String silvCutPhaseCode,
      String silvSystemVariantCode, String disturbanceCompletedInd) {}

  private final Dist316Dao dao;
  private final AtuTolerance tolerance;
  private final CboaMaintenance cboa;

  public Dist316EditDisturbance(Dist316Dao dao, AtuTolerance tolerance, CboaMaintenance cboa) {
    this.dao = dao;
    this.tolerance = tolerance;
    this.cboa = cboa;
  }

  /** The violations in legacy order (empty = valid). */
  public List<RuleViolation> validate(Input in, LocalDate today) {
    List<RuleViolation> out = new ArrayList<>();
    licenceExists(in, out);
    tenureOnOpening(in, out);
    notDuplicate(in, out);
    disturbanceCode(in, out);
    technique(in, out);
    silvicultureSystem(in, out);
    startDate(in, out);
    completionYear(in, out);
    startNotAfterCompletion(in, out);
    completionNotFuture(in, today, out);
    completedNeedsDate(in, out);
    grossArea(in, out);
    return out;
  }

  /** Rule 2 (V9.00847 370-386): a licence that is not in PROV_FOREST_USE. */
  void licenceExists(Input in, List<RuleViolation> out) {
    if (in.forestFileId() != null && !dao.licenceExists(in.forestFileId())) {
      out.add(RuleViolation.fieldError("drForestFileId", LICENCE_NOT_FOUND));
    }
  }

  /**
   * Rule 4 (418-447): with any of licence / cutting permit / cut block, a CBOA row of the opening with
   * {@code forest_file_id = file AND cut_block_id = block AND cutting_permit_id = NVL(cp, ' ')}; a missing licence or
   * block never matches (so a licence alone always fails).
   */
  void tenureOnOpening(Input in, List<RuleViolation> out) {
    if (in.forestFileId() == null && in.cuttingPermitId() == null && in.cutBlockId() == null) return;
    if (dao.tenureCount(in.openingId(), in.forestFileId(), in.cuttingPermitId(), in.cutBlockId()) == 0) {
      out.add(RuleViolation.fieldError("drCutBlockId", DIST_TENURE));
    }
  }

  /**
   * Rule 5 (449-469) = {@code is_dup_activity(atu, opening, licensee, base, tech, NULL, area, completion, ind, 'N')}:
   * same base / technique / no method / area / completion date (+ results indicator) on the opening; adding with
   * one such row, or changing with more than one, is a duplicate. The licensee id is not used.
   */
  void notDuplicate(Input in, List<RuleViolation> out) {
    long count = dao.duplicateCount(in.openingId(), in.silvBaseCode(), in.silvTechniqueCode(),
        in.disturbanceGrossArea(), in.atuCompletionDate(), in.resultsInd());
    if (isDuplicate(in.activityTreatmentUnitId(), count)) out.add(RuleViolation.error(DUP_ACTIVITY));
  }

  static boolean isDuplicate(Long atuId, long count) {
    return (count > 0 && atuId == null) || (count > 1 && atuId != null);
  }

  /** Rules 6 / 6b (471-494): an effective DISTURBANCE_CODE, else "Disturbance Code is mandatory.". */
  void disturbanceCode(Input in, List<RuleViolation> out) {
    if (in.disturbanceCode() != null) {
      if (!dao.codeEffective("disturbance_code", "disturbance_code", in.disturbanceCode())) {
        out.add(RuleViolation.fieldError("disturbanceCode", DIST_CODE));
      }
    } else {
      out.add(RuleViolation.fieldError("disturbanceCode", REQUIRED, "Disturbance Code"));
    }
  }

  /** Rule 7 (496-510): the technique must be an xref row of the base. */
  void technique(Input in, List<RuleViolation> out) {
    if (in.silvTechniqueCode() != null && !dao.techniqueInXref(in.silvBaseCode(), in.silvTechniqueCode())) {
      out.add(RuleViolation.error(DIST_TECHNIQUE));
    }
  }

  /**
   * Rule 8 (512-590). {@code p_disturbance_code NOT IN ('S','L')} is unknown for a NULL code, which then takes the
   * ELSE branch. In the ELSE branch a system without a cut phase always fails the xref check (phase compared with
   * plain {@code =}), which makes the phase mandatory with a system (kept).
   */
  void silvicultureSystem(Input in, List<RuleViolation> out) {
    String code = in.disturbanceCode();
    boolean anySystem = in.silvSystemCode() != null || in.silvSystemVariantCode() != null
        || in.silvCutPhaseCode() != null;
    if (code != null && !"S".equals(code) && !"L".equals(code) && anySystem) {
      out.add(RuleViolation.fieldError("silvSystemCode", SYSTEM_VARIANT_PHASE));
      return;
    }
    if (in.silvSystemCode() != null) {
      if (!dao.codeEffective("silv_system_code", "silv_system_code", in.silvSystemCode())) {
        out.add(RuleViolation.fieldError("silvSystemCode", SYSTEM_CODE));
      }
    } else if ("L".equals(code) || "S".equals(code)) {
      out.add(RuleViolation.fieldError("silvSystemCode", SYSTEM_REQUIRED));
    }
    if (in.silvSystemVariantCode() != null
        && !dao.codeEffective("silv_system_variant_code", "silv_system_variant_code", in.silvSystemVariantCode())) {
      out.add(RuleViolation.fieldError("silvSystemVariantCode", VARIANT_CODE));
    }
    if (in.silvCutPhaseCode() != null
        && !dao.codeEffective("silv_cut_phase_code", "silv_cut_phase_code", in.silvCutPhaseCode())) {
      out.add(RuleViolation.fieldError("silvCutPhaseCode", PHASE_CODE));
    }
    if (in.silvSystemCode() != null
        && !dao.silvSystemXrefExists(in.silvSystemCode(), in.silvSystemVariantCode(), in.silvCutPhaseCode())) {
      out.add(RuleViolation.fieldError("silvSystemCode", SYSTEM_VARIANT_PHASE));
    }
  }

  /** Rules 9 / 9b (592-611): start date mandatory, and {@code RESULTS_VALID_DATE} (year 1901..2049). */
  void startDate(Input in, List<RuleViolation> out) {
    if (in.disturbanceStartDate() == null) {
      out.add(RuleViolation.fieldError("disturbanceStartDate", REQUIRED, "Disturbance Start Date"));
    } else if (!validDate(in.disturbanceStartDate())) {
      out.add(RuleViolation.fieldError("disturbanceStartDate", YEAR_RANGE, "Disturbance Start Date"));
    }
  }

  /** Rule 10 (613-623). */
  void completionYear(Input in, List<RuleViolation> out) {
    if (in.atuCompletionDate() != null && !validDate(in.atuCompletionDate())) {
      out.add(RuleViolation.fieldError("atuCompletionDate", YEAR_RANGE, "Disturbance Completion Date"));
    }
  }

  /** Rule 11 (625-635): start after completion (both present). */
  void startNotAfterCompletion(Input in, List<RuleViolation> out) {
    if (in.disturbanceStartDate() != null && in.atuCompletionDate() != null
        && in.disturbanceStartDate().isAfter(in.atuCompletionDate())) {
      out.add(RuleViolation.fieldError("disturbanceStartDate", LESS_EQUAL, "Disturbance Start Date",
          "Disturbance Completion Date"));
    }
  }

  /** Rule 12 (637-646): {@code TRUNC(completion) > TRUNC(SYSDATE)}. */
  void completionNotFuture(Input in, LocalDate today, List<RuleViolation> out) {
    if (in.atuCompletionDate() != null && in.atuCompletionDate().isAfter(today)) {
      out.add(RuleViolation.fieldError("atuCompletionDate", COMPLETE_DATE));
    }
  }

  /** Rule 13 (648-657). */
  void completedNeedsDate(Input in, List<RuleViolation> out) {
    if ("Y".equals(in.disturbanceCompletedInd()) && in.atuCompletionDate() == null) {
      out.add(RuleViolation.fieldError("atuCompletionDate", END_DATE_MANDATORY));
    }
  }

  /**
   * Rules 14 / 14b (659-685): area &lt;= 0, else the tolerance against {@code RESULTS_OPENING.GET_OPENING_GROSS_AREA}
   * with the <b>opening's category</b> (316 passed the real one, unlike RESULTS_ATU: register R2), technique, and the
   * silviculture system as the method. With the category NULL or NREQ a DN is never out of tolerance.
   */
  void grossArea(Input in, List<RuleViolation> out) {
    BigDecimal area = in.disturbanceGrossArea();
    if (area != null && area.signum() <= 0) {
      out.add(RuleViolation.fieldError("treatmentAmount", GROSS_AREA));
      return;
    }
    BigDecimal gross = cboa.openingGrossArea(in.openingId());
    if (!tolerance.isTreatedAreaInTolerance("DN", in.silvTechniqueCode(), in.silvSystemCode(), area, gross,
        in.openCategoryCode())) {
      out.add(RuleViolation.fieldError("treatmentAmount", AREA_TOLERANCE));
    }
  }

  /** {@code RESULTS_VALID_DATE}: year strictly between 1900 and 2050. */
  static boolean validDate(LocalDate d) {
    return d.getYear() > 1900 && d.getYear() < 2050;
  }
}
