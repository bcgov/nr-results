package ca.bc.gov.nrs.results.api.opening.annualsilv;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * RESULTS341 Annual Silviculture Accomplishments shapes ({@code Results341AnnualSilvAccompBean}; docs/legacy/screens.md
 * "RESULTS341 Annual Silviculture Accomplishments"). Texts are legacy's ("" = NULL).
 */
public final class Annual341Views {

  private Annual341Views() {}

  /**
   * The GET header ({@code RESULTS_341_ANNUAL_SILV_ACCOMP.get}): the criteria plus the licence's 'A' client
   * ({@code NVL(client_acronym, client_number)}, number, location, {@code sil_get_client_name}), region and
   * {@code harvest_sale.sb_fund_ind}.
   */
  public record Header(String orgUnitNo, String forestFileId, String fiscalYear, String clientAcronym,
      String clientNumber, String clientLocnCode, String clientName, String forestRegion, String sbFundInd) {}

  /** One {@code SILV_ACTIVITY_SUMMARY} row of the grid ({@code p_results}); descriptions are "CODE - desc". */
  public record Row(long silvActivitySummaryId, String baseCode, String techniqueCode, String methodCode,
      String fundSourceCode, String baseDesc, String techniqueDesc, String methodDesc, String fundSourceDesc,
      String area, long revisionCount) {}

  /** {@code getSaveEnabled / getUpdateEnabled / getDeleteEnabled} ({@code isSaveEnabled}). */
  public record Buttons(boolean save, boolean update, boolean delete) {}

  /** The screen after Go / Save / Delete: header, grid, buttons, and the confirmations legacy showed. */
  public record View(Header header, List<Row> rows, Buttons buttons, List<UiMessage> messages) {}

  /**
   * Save (new row) or Save after Update (existing row: its id is in the path and its {@code revisionCount} here).
   * Header values are the screen's criteria (legacy copied org, licence and fiscal year from {@code dataBean}).
   */
  public record SaveRequest(String orgUnitNo, String forestFileId, String fiscalYear, String baseCode,
      String techniqueCode, String methodCode, String fundSourceCode, String area, Long revisionCount) {}
}
