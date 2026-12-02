package ca.bc.gov.nrs.results.api.search.standards;

import java.util.List;

/**
 * One RESULTS501 row: one per regime x client x FSP (the package's SELECT
 * DISTINCT includes {@code src.client_number} and {@code fsrx.FSP_ID}), so a
 * regime can appear several times.
 *
 * @param fspId           {@code fsrx.FSP_ID} of this row (not displayed by legacy)
 * @param defaultInd      MOF_DEFAULT_STANDARD_IND; "Y" shows " (*)" after the id
 * @param bgc             first site series (by id) of the rows left after the BGC criteria,
 *                        7 parts space-separated, exactly as the package built it
 * @param statusDescription STANDARDS_REGIME_STATUS_CODE.DESCRIPTION
 * @param expiryDate      YYYY-MM-DD
 * @param fspIdList       legacy RESULTS_GET_FSP_ID_LIST: up to 4 FSP ids, comma-separated
 *                        (an FSP appears once per amendment that references the regime)
 * @param fspLinks        legacy RESULTS_GET_FSP_WITH_AMD_LIST: the FSP column's links
 * @param detailsReadOnly legacy Details routing (Results501StdsSrchAction.java:168): true when the
 *                        regime has an FSP or its status description is not "Draft", which opened
 *                        the RESULTS205 read-only view; false opened the RESULTS505 editor
 */
public record StandardsSearchRow(
    Long standardsRegimeId,
    String standardsRegimeName,
    Long fspId,
    String defaultInd,
    String standardsObjective,
    String bgc,
    String clientNumber,
    String statusDescription,
    String expiryDate,
    String fspIdList,
    List<FspLink> fspLinks,
    boolean detailsReadOnly) {

  /** One FSP link: legacy {@code fspLnkAction.do?fsp_id=X&amd_num=N} (N may be blank). */
  public record FspLink(String fspId, String amendmentNumber) {}

  /** Results501StdsSrchAction.java:168. */
  static boolean detailsReadOnly(boolean hasFsp, String statusDescription) {
    return hasFsp || !"Draft".equals(statusDescription);
  }
}
