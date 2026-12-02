package ca.bc.gov.nrs.results.api.opening.activity;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaMaintenance;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_ATU.validate} and {@code validate_remove} (nr-mof-db {@code PACKAGE_BODIES/V9.00850__RESULTS_ATU.sql}
 * 1676-1953; docs/legacy/plsql-catalog.md "RESULTS_ATU.validate"). Every rule runs, in legacy order, and the
 * errors accumulate; the caller throws them together ({@code new BusinessRuleException(list)}) and must not call
 * {@link AtuStore#add} / {@link AtuStore#change} when the list is not empty (legacy: {@code IF NOT error_raised}).
 *
 * <p>{@link #validate} also runs {@code reconcile_planned_vs_actual} on the draft and loads {@code r_previous}, as
 * legacy's validate did; the draft is then ready for {@link AtuStore}.
 *
 * <p>Kept from legacy:
 * <ul>
 *   <li>The area tolerance gets an always-NULL opening category (register R2), so it is off for the 17 bases of
 *       {@link AtuTolerance#EXEMPT_NO_CATEGORY}.</li>
 *   <li>The pruning range error has no trailing {@code ;}: the next error is glued into its third argument
 *       ({@link AtuLegacyErrors}).</li>
 *   <li>{@code validate_planned_vs_actual} only fires when a completion date is still present, so it blocks
 *       actual-to-planned only through {@code RESULTS_IND} (Y to N with a date).</li>
 *   <li>{@code validate_planting} ({@code SpeciesReqForCplActivities}) is not called (disabled in 2007).</li>
 * </ul>
 */
@Component
public class AtuValidator {

  public static final String REQUIRED = "sil.error.usr.required";
  public static final String BASE_TECH_MTHD = "results.web.usr.database.record.BaseTechMthd";
  public static final String BASE_OBJ = "results.web.usr.database.record.BaseObj";
  public static final String BASE_FUND = "results.web.usr.database.record.BaseFund";
  public static final String AREA_TOLERANCE = "results.web.usr.database.actvty.area.tolerance";
  public static final String FIELD_RANGE = "sil.error.usr.field.range";
  public static final String PROJECT_CANCELLED = "results.web.usr.database.record.ActvtyProjStatus";
  public static final String NOT_FOUND = "results.web.usr.database.no.records.found";
  public static final String CHILDREN_EXIST = "results.web.usr.database.record.childrenExist";
  public static final String INVALID_DELETE = "results.web.usr.database.record.invalidDelete";

  private final AtuDao dao;
  private final AtuTolerance tolerance;
  private final AtuProjects projects;
  private final CboaMaintenance cboa;

  public AtuValidator(AtuDao dao, AtuTolerance tolerance, AtuProjects projects, CboaMaintenance cboa) {
    this.dao = dao;
    this.tolerance = tolerance;
    this.projects = projects;
    this.cboa = cboa;
  }

  /** {@code RESULTS_ATU.validate}: the violations in legacy order (empty = valid). */
  public List<RuleViolation> validate(AtuDraft d) {
    d.reconcilePlannedVsActual();
    loadPrevious(d);
    StringBuilder err = new StringBuilder();
    validateMandatories(d, err);
    validateBaseTechMthd(d, err);
    validateObjective(d, (String) d.pa(AtuPa.OBJECTIVE_CODE_1), err);
    validateObjective(d, (String) d.pa(AtuPa.OBJECTIVE_CODE_2), err);
    validateObjective(d, (String) d.pa(AtuPa.OBJECTIVE_CODE_3), err);
    validateFundingSource(d, err);
    validateAreaTolerance(d, err);
    validatePruning(d, err);
    validateProject(d, err);
    validatePlannedVsActual(d, err);
    return AtuLegacyErrors.parse(err.toString());
  }

  /**
   * {@code validate_remove} = {@code validate_ri}: plant stock, s.108 relief applications, and the DN rule
   * ({@code activity_dn_allow_del}). Uses the draft's current id, base and opening (loaded by {@link AtuDraft#of}).
   */
  public List<RuleViolation> validateRemove(AtuDraft d) {
    StringBuilder err = new StringBuilder();
    Long id = d.activityTreatmentUnitId();
    if (id != null && dao.plantingCount(id) > 0) {
      err.append(CHILDREN_EXIST).append(":Activity,Plant Stock;");
    }
    if (id != null && dao.reliefApplicationCount(id) > 0) {
      err.append(CHILDREN_EXIST).append(":Activity,Application For Relief;");
    }
    if (!dnAllowDelete(d)) err.append(INVALID_DELETE).append(';');
    return AtuLegacyErrors.parse(err.toString());
  }

  // ── validate, one method per legacy procedure ─────────────────────────

  /** {@code get_previous} when {@code r_previous} is still empty (a new activity finds nothing). */
  void loadPrevious(AtuDraft d) {
    if (d.previous() == null && d.activityTreatmentUnitId() != null) {
      Map<String, Object> row = dao.row(d.activityTreatmentUnitId());
      if (row != null) d.previous(AtuRecord.fromRow(row));
    }
  }

  /** {@code validate_mandatories} (1699-1717): org unit, opening, base. */
  void validateMandatories(AtuDraft d, StringBuilder err) {
    if (d.value(AtuColumn.ORG_UNIT_NO) == null) err.append(REQUIRED).append(":Org Unit;");
    if (d.value(AtuColumn.OPENING_ID) == null) err.append(REQUIRED).append(":Opening ID;");
    if (d.silvBaseCode() == null) err.append(REQUIRED).append(":Activity Base;");
  }

  /** {@code validate_base_tech_mthd} (1724-1733): the base / pa technique / pa method must be an xref row. */
  void validateBaseTechMthd(AtuDraft d, StringBuilder err) {
    if (d.silvBaseCode() == null
        || dao.actXrefId(d.silvBaseCode(), (String) d.pa(AtuPa.TECHNIQUE_CODE), (String) d.pa(AtuPa.METHOD_CODE)) == null) {
      // A NULL base matches no row (silv_base_code = NULL).
      err.append(BASE_TECH_MTHD).append(';');
    }
  }

  /** {@code validate_objective} (1740-1749): once per pa objective. */
  void validateObjective(AtuDraft d, String objective, StringBuilder err) {
    if (objective != null && (d.silvBaseCode() == null || dao.baseObjectiveCount(d.silvBaseCode(), objective) == 0)) {
      err.append(BASE_OBJ).append(';');
    }
  }

  /** {@code validate_funding_source} (1756-1764). */
  void validateFundingSource(AtuDraft d, StringBuilder err) {
    String fund = (String) d.pa(AtuPa.FUND_SRCE_CODE);
    if (fund != null && (d.silvBaseCode() == null || !dao.validBaseFund(d.silvBaseCode(), fund))) {
      err.append(BASE_FUND).append(';');
    }
  }

  /**
   * {@code validate_area_tolerance} (1676-1692): only when the unit is HA (NULL counts as HA); the opening gross
   * area is {@code RESULTS_OPENING.GET_OPENING_GROSS_AREA}; the category is {@code g_open_category_code}, which
   * nothing ever sets (R2).
   */
  void validateAreaTolerance(AtuDraft d, StringBuilder err) {
    String uom = (String) d.value(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE);
    if (!"HA".equals(uom == null ? "HA" : uom)) return;
    Long opening = d.openingId();
    BigDecimal gross = opening == null ? null : cboa.openingGrossArea(opening);
    if (!tolerance.isTreatedAreaInTolerance(d.silvBaseCode(), (String) d.pa(AtuPa.TECHNIQUE_CODE),
        (String) d.pa(AtuPa.METHOD_CODE), (BigDecimal) d.pa(AtuPa.TREATMENT_AMOUNT), gross, null)) {
      err.append(AREA_TOLERANCE).append(';');
    }
  }

  /** {@code validate_pruning} (1797-1806, the key at 1802): PR crown percentage outside 0..100; no {@code ;} (legacy). */
  void validatePruning(AtuDraft d, StringBuilder err) {
    if (!d.isPruning()) return;
    BigDecimal pct = (BigDecimal) d.value(AtuColumn.PRUNING_MIN_CROWN_PCT);
    if (pct != null && (pct.signum() < 0 || pct.compareTo(BigDecimal.valueOf(100)) > 0)) {
      err.append(FIELD_RANGE).append(":Minimum % Live Crown,0,100");
    }
  }

  /** {@code validate_project} (1813-1830): the business key must exist and not be cancelled. */
  void validateProject(AtuDraft d, StringBuilder err) {
    if (d.projectId() == null) return;
    Long key = projects.keyOf(d.projectId());
    if (key != null) {
      if ("CAN".equals(projects.statusOf(key))) err.append(PROJECT_CANCELLED).append(';');
    } else {
      err.append(NOT_FOUND).append(":Silviculture Project;");
    }
  }

  /**
   * {@code validate_planned_vs_actual} (1837-1855): with a completion date present, the previous row had a
   * completion date and the current one has none (unreachable), or the previous row was a result and the
   * current {@code RESULTS_IND} is N.
   */
  void validatePlannedVsActual(AtuDraft d, StringBuilder err) {
    if (d.value(AtuColumn.ATU_COMPLETION_DATE) == null) return;
    AtuRecord prev = d.previous();
    if (prev != null && "Y".equals(prev.resultsInd()) && "N".equals(d.resultsInd())) {
      err.append(REQUIRED).append(":Completion Date;");
    }
  }

  /**
   * {@code activity_dn_allow_del} (1503-1520): false only for a DN activity on an opening with forest cover that
   * has at most one activity of any base.
   */
  boolean dnAllowDelete(AtuDraft d) {
    if (!d.isDenudation()) return true;
    Long opening = d.openingId();
    if (!dao.forestCoverExists(opening)) return true;
    return opening != null && dao.atuCount(opening) > 1;
  }
}
