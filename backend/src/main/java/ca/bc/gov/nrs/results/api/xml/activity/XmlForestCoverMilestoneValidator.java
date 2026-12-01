package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcError;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.MilestoneRow;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_FOR_COVER_VALIDATION.VALIDATE_MILESTONE} (PROD {@code pkg/RESULTS_FOR_COVER_VALIDATION.PKS}
 * 1943-2077; docs/legacy/esf-submissions.md §8 E.11): the last step of {@code FOREST_COVER_VALIDATION}, so it only
 * runs when the opening has forest cover polygons (the agent called the package only then). Per milestone row:
 * 74 (SU in neither the submitted standards nor {@code STOCKING_STANDARD_UNIT}), 169 (type not effective), 170 (once
 * per existing milestone of that SU and type that is already declared), 171 (year outside 1901-2049), 238
 * ({@code results_milestones.milestones_can_be_declared}: opening status not APP / FG; a NULL status, i.e. a new
 * opening, returns NULL and does not raise it, unlike the spec's E.11 note); then
 * 239 once when any milestone was submitted and {@code is_site_plan_amendment(opening, action)} (action 'A' on a site
 * plan; the message talks about amalgamation, kept).
 */
@Component
public class XmlForestCoverMilestoneValidator {

  static final Set<String> DECLARABLE_STATUSES = Set.of("APP", "FG");

  private final XmlActivityDao dao;

  public XmlForestCoverMilestoneValidator(XmlActivityDao dao) {
    this.dao = dao;
  }

  /**
   * @param milestones          {@code RESULTS_ACCUMU_MILESTONE_TEMP} in accumulate order
   * @param submittedStandards  {@code RESULTS_ACCUMU_STANDARDS_TEMP} labels (upper case) of the opening
   * @param openingStatusCode   {@code OPENING.opening_status_code} (outer join: NULL for a new opening)
   * @param openingActionCode   {@code RESULTS_ACCUMU_OPENING_TEMP.action_code} (NULL without a definition)
   */
  public List<FcError> validate(List<MilestoneRow> milestones, Map<String, Long> submittedStandards,
      String openingStatusCode, String openingActionCode) {
    List<FcError> errors = new ArrayList<>();
    Long openingId = null;
    for (MilestoneRow m : milestones) {
      openingId = m.openingId();
      String su = m.standardsUnitId();
      String type = m.silvMilestoneTypeCode();
      String msg = " (Standards Unit: " + (su == null ? "Not present" : su) + "  Milestone Type: "
          + (type == null ? "Not present" : type) + ")";
      boolean suExists = su != null && (submittedStandards.containsKey(su) || dao.ssuExists(m.openingId(), su));
      if (!suExists) errors.add(FcError.of(74, " Value: " + msg));
      if (type != null && !dao.codeEffective("silv_milestone_type_code", type)) {
        errors.add(FcError.of(169, " Value: " + msg));
      }
      LocalDate declared = m.declaredDate();
      if (declared != null) {
        for (LocalDate existing : dao.declaredDates(m.openingId(), su, type)) {
          if (existing != null) errors.add(FcError.of(170, " Value: " + declared + msg));
        }
        if (!XmlActivityValidator.validDate(declared)) errors.add(FcError.of(171, " Value: " + declared + msg));
      }
      // NOT (NULL IN ('APP','FG')) is NULL, not TRUE: a new opening (no OPENING row) never gets 238.
      if (openingStatusCode != null && !DECLARABLE_STATUSES.contains(openingStatusCode)) {
        errors.add(FcError.of(238, " Value: " + msg));
      }
    }
    if (openingId != null && "A".equals(openingActionCode) && dao.isSitePlan(openingId)) {
      errors.add(FcError.of(239, null));
    }
    return errors;
  }
}
