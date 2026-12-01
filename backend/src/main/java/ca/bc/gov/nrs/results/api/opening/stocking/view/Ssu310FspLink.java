package ca.bc.gov.nrs.results.api.opening.stocking.view;

/**
 * One RESULTS310 "FSP ID:" link: legacy {@code fspLnkAction.do?fsp_id=X&amd_num=N}
 * ({@code FSPLinks.getFsp_Ids_As_Links}), which redirected to the FSP Tracking System.
 *
 * @param fspId           the FSP id
 * @param amendmentNumber {@code RESULTS_FSP_AMD_NUM(fsp_id)} as {@code CallableStatement.getInt}
 *                        read it: the highest APP/INE amendment, "0" when none, and "0" for a user
 *                        without the {@code RESULTS_FSP_AMD_NUM} DB action (the SQLException was
 *                        swallowed and the default "0" kept)
 */
public record Ssu310FspLink(String fspId, String amendmentNumber) {}
