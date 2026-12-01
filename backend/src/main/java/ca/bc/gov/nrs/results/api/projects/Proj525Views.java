package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/** Response shapes of RESULTS525 Maintain Project. Text values are as legacy showed them; "" for none. */
public final class Proj525Views {

  private Proj525Views() {}

  /**
   * The project form ({@code RESULTS_525_MAINTAIN_PROJECTS.get} project cursor and {@code MaintainProjectsFieldManager}).
   *
   * @param projectParseId          base + fiscal year + org unit code (the read-only part of the Project Id)
   * @param projectCommentsInd      Y / N (the "Project Comments" link text)
   * @param avgLabel                "Avg Unit Cost" or "Avg Unit Bid Price"
   * @param avgValue                the figure under that label
   * @param onSiteCostLabel         "Total Planned On-Site Cost" or "Total Actual On-Site Cost"
   * @param onSiteCostValue         the figure under that label
   */
  public record Project(
      long silvicultureProjectId,
      String projectId,
      String projectParseId,
      String silvBaseCode,
      String fiscalYear,
      String orgUnitNo,
      String orgUnitCode,
      String projectSequence,
      String projectLocation,
      String projectStatusCode,
      String clientNumber,
      String clientName,
      String startDate,
      String viewDate,
      String coordinatorUserid,
      String totalOverheadCost,
      String crewContractHireCode,
      String distAdminZone,
      String unitBidCode,
      String projectCommentsInd,
      String avgUnitCost,
      String avgUnitBidPrice,
      String avgLabel,
      String avgValue,
      String totalPlannedOnsiteCost,
      String totalActualOnsiteCost,
      String onSiteCostLabel,
      String onSiteCostValue,
      String completedArea,
      String completedTrees,
      String completedPlots,
      String remainingArea,
      String remainingTrees,
      String remainingPlots,
      String totalBidPrice,
      String completionDate,
      long revisionCount) {}

  /** One Project Units row (the units cursor). */
  public record Unit(
      String projectUnitId,
      String openingMapsheet,
      long activityTreatmentUnitId,
      long openingId,
      String silvBaseCode,
      String silvTechniqueCode,
      String silvMethodCode,
      String distAdminZone,
      String treatmentAmount,
      String unitBidPrice,
      String completionDate,
      String actualTreatmentCost,
      long atuRevisionCount) {}

  /**
   * The screen: the project (null for a blank "Add New" form), its units, and the user facts the button rules need
   * ({@code MaintainProjectsButtonManager}): {@code userPermission} = System Admin, district jurisdiction over the
   * project's org unit, or a client number; {@code projectView} = holds RESULTS_PROJECT_VIEW (Add New disabled).
   */
  public record Screen(
      Project project,
      List<Unit> units,
      boolean userPermission,
      boolean projectView,
      List<UiMessage> messages) {}
}
