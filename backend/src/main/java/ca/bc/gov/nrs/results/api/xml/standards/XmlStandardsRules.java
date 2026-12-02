package ca.bc.gov.nrs.results.api.xml.standards;

import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.ExistingSuRow;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The submission-type helpers of {@code RESULTS_XML_SUBMISSION}, {@code RESULTS_OPENING} and
 * {@code RESULTS_OPENING_VALIDATION} the standards area uses (docs/legacy/esf-submissions.md §5 "Helper
 * functions", §7 D.1, §9 C.5 "Submission classification"). Each reads the database at the moment it is called,
 * as the legacy functions did: process_standards re-evaluates {@link #intentionIsUpdateOnly} inside its SU loop,
 * after earlier SUs were inserted, and so can switch an SU to update-only mode (kept).
 */
@Component
public class XmlStandardsRules {

  static final String INSERT = "I";
  static final String AMALG = "O";
  static final String UPDATE = "U";
  static final String CORRECTION = "C";
  static final String VARIATION = "V";
  static final String AMEND = "A";
  static final String MINOR = "M";

  private final XmlStandardsDao dao;

  public XmlStandardsRules(XmlStandardsDao dao) {
    this.dao = dao;
  }

  /** {@code results_opening.is_site_plan}: an existing SU, and an existing SU with a regime. */
  public boolean isSitePlan(Long openingId) {
    return openingId != null && dao.isSitePlan(openingId);
  }

  /** {@code is_prescription_amendment}: action 'A' (case-sensitive) on an opening that is not a site plan. */
  public boolean isPrescriptionAmendment(Long openingId, String action) {
    return AMEND.equals(action) && !isSitePlan(openingId);
  }

  /** {@code is_site_plan_amendment}: action 'A' on a site plan. */
  public boolean isSitePlanAmendment(Long openingId, String action) {
    return AMEND.equals(action) && isSitePlan(openingId);
  }

  /**
   * {@code intention_is_update_only} (the action is unused): no temp SU carries soil disturbance, regime, regen
   * offsets, obligation or rationale; no layer was accumulated; every temp SSU id already exists for the opening.
   */
  public boolean intentionIsUpdateOnly(Long openingId, XmlStandardsState s) {
    for (SuRow su : s.sus) {
      if (su.maxSoil() != null || su.regimeId() != null || su.regenDelay() != null
          || su.regenObligationInd() != null || su.earlyOffset() != null || su.lateOffset() != null
          || su.rationale() != null) {
        return false;
      }
    }
    if (!s.layers.isEmpty()) return false;
    if (s.sus.isEmpty()) return true;
    if (openingId == null) return false;
    Set<Long> existing = new HashSet<>();
    for (ExistingSuRow r : dao.existingSus(openingId)) existing.add(r.ssuId());
    for (SuRow su : s.sus) {
      if (!existing.contains(su.ssuId())) return false;
    }
    return true;
  }

  /**
   * {@code true_action_code}: 'U' becomes 'V' on a site plan, else 'M' when update-only, else 'C'; any other code
   * is unchanged.
   */
  public String trueActionCode(Long openingId, String action, XmlStandardsState s) {
    if (!UPDATE.equals(action)) return action;
    if (isSitePlan(openingId)) return VARIATION;
    return intentionIsUpdateOnly(openingId, s) ? MINOR : CORRECTION;
  }

  /**
   * {@code standard_spatial_only}: SUs were submitted, as many as the opening has, and every one is an existing
   * SU (same id and label) submitted with geometry and none of soil disturbance, zone, subzone, site series,
   * variant, phase, regime, net area, regen offsets, obligation or rationale.
   */
  public boolean standardSpatialOnly(Long openingId, XmlStandardsState s) {
    List<SuRow> submitted = s.sus(openingId);
    if (submitted.isEmpty() || openingId == null) return false;
    List<ExistingSuRow> existing = dao.existingSus(openingId);
    long spatialOnly = 0;
    for (SuRow a : s.sus) {
      boolean attributesNull = a.maxSoil() == null && a.bgcZone() == null && a.bgcSubzone() == null
          && a.becSiteSeries() == null && a.bgcVariant() == null && a.bgcPhase() == null && a.regimeId() == null
          && a.netArea() == null && a.regenDelay() == null && a.regenObligationInd() == null
          && a.earlyOffset() == null && a.lateOffset() == null && a.rationale() == null && a.spatial();
      if (!attributesNull) continue;
      for (ExistingSuRow e : existing) {
        if (e.ssuId() == a.ssuId() && a.standardsUnitId() != null && a.standardsUnitId().equals(e.standardsUnitId())) {
          spatialOnly++;
        }
      }
    }
    return spatialOnly == existing.size() && submitted.size() == existing.size();
  }

  /** {@code p_edit_ssid_action}: 'U' unless the action is I or O; a NULL action is 'I' (NOT IN is unknown). */
  static String editSsidAction(String action) {
    return action != null && !INSERT.equals(action) && !AMALG.equals(action) ? "U" : "I";
  }

  /** {@code action IN ('I','O')}. */
  static boolean adding(String action) {
    return INSERT.equals(action) || AMALG.equals(action);
  }

  /** SQL {@code a != b} with NULL unknown (false). */
  static boolean ne(String a, String b) {
    return a != null && b != null && !a.equals(b);
  }
}
