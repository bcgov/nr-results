package ca.bc.gov.nrs.results.api.inbox;

/**
 * {@code Results201InboxSrchForm.setDefaultValues}: sort by type; a ministry user gets their org unit, a
 * licensee their client, locked ({@code protectClient}).
 */
public record Inbox201Defaults(String orgUnitNo, String clientNumber, String clientName, String sortBy,
    boolean clientLocked) {}
