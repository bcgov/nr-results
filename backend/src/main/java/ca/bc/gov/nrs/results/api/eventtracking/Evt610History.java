package ca.bc.gov.nrs.results.api.eventtracking;

import java.util.List;

/**
 * RESULTS610 Event Tracking History: the header for the type ({@code O} opening or {@code S}
 * standards regime; the other is null) and the events, newest first. No rows: the screen shows "No
 * records found.".
 */
public record Evt610History(
    String type, Evt610OpeningHeader opening, Evt610StandardsHeader standards, List<Evt610Row> rows) {
}
