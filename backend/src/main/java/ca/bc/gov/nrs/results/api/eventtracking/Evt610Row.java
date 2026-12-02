package ca.bc.gov.nrs.results.api.eventtracking;

/**
 * One RESULTS610 list row ({@code RESULTS_610_EVENT_TRACK_HIST.GET} cursor). Text columns are "" for
 * NULL.
 *
 * @param amendmentNumber        Amend. (type O only on screen)
 * @param eventDateTime          {@code YYYY-MM-DD HH:MIAM}
 * @param event                  the action code description; the link goes to RESULTS314 when
 *                               {@code stockingEventHistoryId} is set, else to RESULTS615
 * @param description            the description as listed: its first 50 characters when
 *                               {@code descriptionTruncated} (the screen adds "..." and a Comments link
 *                               to the RESULTS610 Event Description popup), else all of it
 * @param emailSentInd           Yes / No for audit events, "" for stocking event history rows
 * @param auditEventId           RESULTS_AUDIT_EVENT id, null for stocking event history rows
 * @param stockingEventHistoryId STOCKING_EVENT_HISTORY id, null for audit events
 */
public record Evt610Row(
    String amendmentNumber,
    String eventDateTime,
    String userName,
    String event,
    String description,
    boolean descriptionTruncated,
    String xmlFileName,
    String emailSentInd,
    String sentTo,
    Long auditEventId,
    Long stockingEventHistoryId) {
}
