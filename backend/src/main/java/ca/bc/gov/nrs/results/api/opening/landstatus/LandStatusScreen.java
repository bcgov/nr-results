package ca.bc.gov.nrs.results.api.opening.landstatus;

import java.util.List;

/**
 * RESULTS330 Land Status (legacy {@code RESULTS_330_LAND_STATUS.MAINLINE('GET')}).
 * Texts are exactly as the package returned them.
 *
 * @param postHarvestInd "All post-harvest obligations declared met on the opening?" ("Yes"/"No")
 * @param regenInd       "All regeneration obligations declared met on the opening?"
 * @param freeGrowInd    "All free-growing obligations declared met on the opening?"
 * @param rows           land-status history, newest first (the screen pages them one per page)
 */
public record LandStatusScreen(String postHarvestInd, String regenInd, String freeGrowInd,
    List<Row> rows) {

  /**
   * One {@code OPENING_LAND_STATUS} row: date {@code YYYY-MM-DD}; each area
   * {@code TO_CHAR(x,'fm999990.0')}; totals {@code 'fm9999990.0'}, NULL when a
   * component is NULL; {@code fgNormArea} is not part of the grand total.
   */
  public record Row(
      String openingLandStatusDate,
      String npUnnArea,
      String npNatArea,
      String npForArea,
      String totalNp,
      String nsrNplArea,
      String nsrPlArea,
      String nsrNatArea,
      String totalNsr,
      String srArtArea,
      String srNatArea,
      String totalImm,
      String matArea,
      String ncBrArea,
      String totalOther,
      String fgNormArea,
      String grandTotal) {}
}
