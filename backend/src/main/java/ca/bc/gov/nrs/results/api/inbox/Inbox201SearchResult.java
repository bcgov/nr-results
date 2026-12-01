package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * The RESULTS201 result: every row (legacy held the whole result in the session form and paged it 100 rows
 * at a time in the page), the bulk-approve controls and the screen messages.
 *
 * @param rows                   the rows, in the legacy sort order
 * @param bulkApproveVisible     {@code getBulkApproveIsVisible} (Pre-Approved ticked): Select All, Deselect
 *                               All, Approve Selected and the Approve / Cmt columns
 * @param approveSelectedEnabled {@code RESULTS201INBOXSRCHACTION/Approve Selected}
 * @param clientName             the searched client's name ("" when none)
 * @param messages               e.g. "No records found."
 */
public record Inbox201SearchResult(List<Inbox201Row> rows, boolean bulkApproveVisible,
    boolean approveSelectedEnabled, String clientName, List<UiMessage> messages) {}
