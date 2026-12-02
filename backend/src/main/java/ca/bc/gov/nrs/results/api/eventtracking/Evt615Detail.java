package ca.bc.gov.nrs.results.api.eventtracking;

import java.util.List;

/**
 * RESULTS615 Event Tracking Details ({@code RESULTS_615_EVENT_TRACK_DET.GET}): the header for the
 * type, the event (date, action description, amendment for type O) and its audit trail.
 *
 * @param eventDate {@code YYYY-MM-DD HH:MIAM} for type O, {@code YYYY-MM-DD} for type S (as legacy)
 */
public record Evt615Detail(
    String type,
    Evt610OpeningHeader opening,
    Evt610StandardsHeader standards,
    String eventDate,
    String event,
    String amendmentNumber,
    List<Row> rows) {

  /**
   * One RESULTS_AUDIT_DETAIL row.
   *
   * @param columnLabel the bundle label {@code results.column.<TABLE>.<COLUMN>}, or the raw column
   *                    name when there is none (legacy JSP fallback)
   */
  public record Row(
      String tableName,
      String columnName,
      String columnLabel,
      String businessIdentifier,
      String oldValue,
      String newValue,
      String entryTimestamp,
      String entryUserid) {
  }
}
