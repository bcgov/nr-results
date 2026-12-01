package ca.bc.gov.nrs.results.api.projects;

import java.util.List;

/** Request bodies of RESULTS525 Maintain Project. Text values are as posted; null is "". */
public final class Proj525Requests {

  private Proj525Requests() {}

  /**
   * RESULTS525 Save (legacy {@code ProjectBean} posted by the project form). Org unit and project type count only
   * for a new project (the fields were disabled for a saved one, so the stored values were saved again).
   *
   * @param revisionCount the project revision loaded (null for a new project)
   */
  public record Save(
      String orgUnitNo,
      String silvBaseCode,
      String projectSequence,
      String distAdminZone,
      String projectLocation,
      String clientNumber,
      String projectStatusCode,
      String viewDate,
      String startDate,
      String coordinatorUserid,
      String unitBidCode,
      String crewContractHireCode,
      String totalOverheadCost,
      Long revisionCount) {

    public Save {
      orgUnitNo = nz(orgUnitNo);
      silvBaseCode = nz(silvBaseCode);
      projectSequence = nz(projectSequence);
      distAdminZone = nz(distAdminZone);
      projectLocation = nz(projectLocation);
      clientNumber = nz(clientNumber);
      projectStatusCode = nz(projectStatusCode);
      viewDate = nz(viewDate);
      startDate = nz(startDate);
      coordinatorUserid = nz(coordinatorUserid);
      unitBidCode = nz(unitBidCode);
      crewContractHireCode = nz(crewContractHireCode);
      totalOverheadCost = nz(totalOverheadCost);
    }
  }

  /** RESULTS525 Delete: the project revision loaded. */
  public record Delete(Long revisionCount) {}

  /**
   * RESULTS525 Project Units "Save" of the edit row ({@code Save Update}, {@code save_item}).
   *
   * @param unitBidPrice     the Unit Bid Price text
   * @param atuRevisionCount the activity revision loaded
   */
  public record SaveUnit(String unitBidPrice, Long atuRevisionCount) {

    public SaveUnit {
      unitBidPrice = nz(unitBidPrice);
    }
  }

  /** RESULTS525 Project Units "Remove" ({@code remove_item}): the activity revision loaded. */
  public record RemoveUnit(Long atuRevisionCount) {}

  /**
   * RESULTS525 Add Activity, i.e. RESULTS105 "Activity Search and Select" Select ({@code ASSIGN_ACTIVITIES}).
   *
   * @param activityTreatmentUnitIds the checked activities
   * @param revisionCount            the project revision loaded (register R25: legacy never sent it)
   */
  public record Assign(List<Long> activityTreatmentUnitIds, Long revisionCount) {

    public Assign {
      activityTreatmentUnitIds = activityTreatmentUnitIds == null ? List.of() : List.copyOf(activityTreatmentUnitIds);
    }
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }
}
