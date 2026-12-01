package ca.bc.gov.nrs.results.api.admin.treatmentregime;

/** RESULTS531 request bodies. Strings are the screen values as typed ("" or null = blank). */
public final class Trt531Requests {

  private Trt531Requests() {}

  /**
   * Activity Save (legacy {@code RESULTS_531_TRMT_REG_ACT.SAVE}): no {@code treatmentRegimeActivityId} adds,
   * with one the row loaded by Update is changed.
   */
  public record ActivitySave(
      Long treatmentRegimeActivityId,
      Long revisionCount,
      String activityStartOffsetYears,
      String silvBaseCode,
      String silvTechniqueCode,
      String silvMethodCode,
      String silvObjectiveCode1,
      String silvObjectiveCode2,
      String silvObjectiveCode3) {}

  /** Activity row Delete ({@code REMOVE_ITEM}). */
  public record ActivityRemove(Long revisionCount) {}

  /**
   * Recalculate Plan. Date (legacy action {@code Date}).
   *
   * @param lastRecalculatedDate the Over-ride Activation Date the shown planned dates were calculated with
   */
  public record Recalculate(Long openingId, String overrideActivationDate, String lastRecalculatedDate) {}

  /** Copy Regime Activities (legacy action {@code Copy}). */
  public record Copy(Long treatmentRegimeId, String overrideActivationDate, String lastRecalculatedDate) {}

  /** Copy result: the new planned activity ids (the screen shows the legacy "Copy successful."). */
  public record CopyResult(long openingId, java.util.List<Long> activityTreatmentUnitIds) {}
}
