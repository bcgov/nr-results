package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The RESULTS317 form as legacy validated and saved it: the posted values, the session values of fields the
 * browser did not post (disabled or not on the page), then {@code Results317MntActRsltsForm.forceFormats}
 * (R317F 656-765). Every value is non-null ("" for empty), exactly what the legacy validators saw.
 *
 * <p>Field locks applied here (legacy disabled the field, so the session value was used; S9: now enforced on
 * the server):
 * <ul>
 *   <li>Activity Base: disabled once set ({@code Results317FieldManager.getBaseCodesEnabled}), so an existing
 *       activity keeps its stored base.</li>
 *   <li>Planned Date / Amount / Costs: disabled for a saved completed activity ({@code getPlannedFieldsEnabled}).</li>
 *   <li>Project Id: editable only for RESULTS_PROJECT_UPDATE or System Admin ({@code getProjectIdEnabled}).</li>
 * </ul>
 */
public record Act317Form(
    String activityUnitId,
    String resultsInd,
    String newActivityType,
    String licenseeId,
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String silvObjectiveCode1,
    String silvObjectiveCode2,
    String silvObjectiveCode3,
    String silvFundSourceCode,
    String plannedDate,
    String plannedTreatmentAmount,
    String plannedTreatmentCost,
    String completionDate,
    String treatmentAmount,
    String actualTreatmentCost,
    String fiaProjectId,
    String projectId,
    String targetPreparedSpots,
    String totalStemsPerHa,
    String stemsToPrune,
    String pruneHeight,
    String pruningMinCrownPct,
    String minAcceptableDensity,
    String interTreeTargetDistance,
    String interTreeMinDistance,
    String interTreeVariation,
    String maxTreesPerPlot,
    String maxTreesPerHa,
    String surveyNumPlots,
    String surveyMinPlotsPerStratum,
    List<Row> rows) {

  /** One accumulated planting stock row, after the Lot normalisation. */
  public record Row(
      String silvTreeSpeciesCode,
      String numberPlanted,
      String plantedNoBeyondXferLimit,
      String climateBasedSeedXferInd,
      String sparRequestId,
      String seedlotNumber,
      String bidPricePerTree) {}

  /**
   * Builds the form for a Save.
   *
   * @param loaded           the activity as GET returned it, or null for a new activity
   * @param projectIdEnabled {@code getProjectIdEnabled}
   */
  public static Act317Form of(Act317Requests.Save r, Act317Views.Activity loaded, boolean projectIdEnabled) {
    boolean existing = loaded != null && loaded.activityTreatmentUnitId() != null;
    String base = existing && !nz(loaded.silvBaseCode()).isEmpty() ? loaded.silvBaseCode() : nz(r.silvBaseCode());
    boolean plannedLocked = existing && "Y".equals(loaded.resultsInd());
    String plannedDate = plannedLocked ? nz(loaded.plannedDate()) : nz(r.plannedDate());
    String plannedAmount = plannedLocked ? nz(loaded.plannedTreatmentAmount()) : nz(r.plannedTreatmentAmount());
    String plannedCost = plannedLocked ? nz(loaded.plannedTreatmentCost()) : nz(r.plannedTreatmentCost());
    String projectId = projectIdEnabled ? nz(r.projectId()) : existing ? nz(loaded.projectId()) : "";
    if (!projectId.isBlank()) projectId = projectId.toUpperCase(Locale.ROOT);

    List<Row> rows = new ArrayList<>();
    // accumulatePlantingStock: only for PL / DS (R317F 671-675).
    if ("PL".equals(base) || "DS".equals(base)) {
      for (Act317Requests.StockRow s : r.plantingStock() == null ? List.<Act317Requests.StockRow>of()
          : r.plantingStock()) {
        if (s == null || isEmptyRow(s)) continue;
        rows.add(new Row(nz(s.silvTreeSpeciesCode()), nz(s.numberPlanted()), nz(s.plantedNoBeyondXferLimit()),
            nz(s.climateBasedSeedXferInd()), nz(s.sparRequestId()), lot(nz(s.seedlotNumber())),
            nz(s.bidPricePerTree())));
      }
    }
    return new Act317Form(existing ? loaded.activityTreatmentUnitId().toString() : "",
        existing ? nz(loaded.resultsInd()) : "", existing ? "" : nz(r.newActivityType()), nz(r.licenseeId()), base,
        nz(r.silvTechniqueCode()), nz(r.silvMethodCode()), nz(r.silvObjectiveCode1()), nz(r.silvObjectiveCode2()),
        nz(r.silvObjectiveCode3()), nz(r.silvFundSourceCode()), plannedDate, plannedAmount,
        stripCommas(plannedCost), nz(r.completionDate()), nz(r.treatmentAmount()),
        stripCommas(nz(r.actualTreatmentCost())), nz(r.fiaProjectId()), projectId, nz(r.targetPreparedSpots()),
        nz(r.totalStemsPerHa()), nz(r.stemsToPrune()), nz(r.pruneHeight()), nz(r.pruningMinCrownPct()),
        nz(r.minAcceptableDensity()), nz(r.interTreeTargetDistance()), nz(r.interTreeMinDistance()),
        nz(r.interTreeVariation()), nz(r.maxTreesPerPlot()), nz(r.maxTreesPerHa()), nz(r.surveyNumPlots()),
        nz(r.surveyMinPlotsPerStratum()), List.copyOf(rows));
  }

  /**
   * {@code isEmptyPlantingStockRow} (R317F 637-651): species, number planted, beyond limit, Lot, bid price (and
   * request skey, never posted) all blank. Request ID is not looked at (legacy), so a row with only a Request ID
   * is dropped.
   *
   * <p>Register candidate (Fix): legacy also required the CBST radio to be blank, but the grid always posts it
   * checked (Y by default), so the blank row shown under a PL / DS activity was never empty and every save without
   * planting stock failed with "Row 1: Species is mandatory." / "Row 1: Number Planted is mandatory.". CBST alone no
   * longer makes a row.
   */
  static boolean isEmptyRow(Act317Requests.StockRow s) {
    return blank(s.silvTreeSpeciesCode()) && blank(s.numberPlanted()) && blank(s.plantedNoBeyondXferLimit())
        && blank(s.seedlotNumber()) && blank(s.bidPricePerTree());
  }

  /**
   * forceFormats Lot (R317F 738-763): an integer ({@code Integer.valueOf}) is left-padded with 0 to 5; anything
   * else gets its first character upper-cased and is right-padded with 0 to 5 ({@code v12} becomes {@code V1200}).
   */
  static String lot(String v) {
    if (v.isBlank()) return v;
    String t = v.trim();
    if (isInteger(t)) return padLeft(t);
    String up = t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    StringBuilder b = new StringBuilder(up);
    while (b.length() < 5) b.append('0');
    return b.toString();
  }

  private static String padLeft(String t) {
    StringBuilder b = new StringBuilder();
    for (int i = t.length(); i < 5; i++) b.append('0');
    return b.append(t).toString();
  }

  static boolean isInteger(String v) {
    try {
      Integer.valueOf(v);
      return true;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  /** forceFormats: commas removed from the costs before validation (R317F 678-731). */
  static String stripCommas(String v) {
    return v == null ? "" : v.replace(",", "");
  }

  static String nz(String v) {
    return v == null ? "" : v;
  }

  static boolean blank(String v) {
    return v == null || v.isBlank();
  }

  /** The base is PL or DS (activity_is_planting). */
  public boolean planting() {
    return "PL".equals(silvBaseCode) || "DS".equals(silvBaseCode);
  }
}
