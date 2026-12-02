package ca.bc.gov.nrs.results.api.projects;

/**
 * One project row of RESULTS520 Projects Search and RESULTS521 Opening Projects (the same eight columns:
 * Project ID, Location, Admin Zone, Start Date, Completion Date, Project Status, Contractor, Total Bid).
 *
 * @param silvicultureProjectId SILVICULTURE_PROJECT_ID (Details / Select key)
 * @param projectId             {@code build_project_id} (e.g. {@code PL2004DCR0001})
 * @param startDate             {@code YYYY-MM-DD}
 * @param completionDate        {@code get_completion_date}, {@code YYYY-MM-DD} or ""
 * @param projectStatusCode     SILV_PROJECT_STATUS_CODE (the code, as legacy showed it)
 * @param clientNumber          {@code NVL(client_acronym, client_number)}
 * @param clientName            {@code sil_get_client_name(client_number)} (the "Contractor" column)
 * @param totalBidPrice         {@code get_total_bid_price}, as Oracle's NUMBER text
 */
public record SilvProjectRow(
    long silvicultureProjectId,
    String projectId,
    String projectLocation,
    String distAdminZone,
    String startDate,
    String completionDate,
    String projectStatusCode,
    String clientNumber,
    String clientName,
    String totalBidPrice) {}
