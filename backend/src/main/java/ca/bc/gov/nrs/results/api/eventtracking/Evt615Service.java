package ca.bc.gov.nrs.results.api.eventtracking;

import static ca.bc.gov.nrs.results.api.eventtracking.Evt610Service.nz;
import static ca.bc.gov.nrs.results.api.eventtracking.Evt610Service.text;

import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS615 Event Tracking Details (read-only): one audit event's RESULTS_AUDIT_DETAIL rows, as
 * written by the audit triggers and now by {@code AuditService} / {@code GeoAudit} (docs/audit.md;
 * geometry changes appear as column {@code GEOMETRY} with old/new value {@code Spatial}). Spec:
 * docs/legacy/screens.md "E615"; plsql-catalog "RESULTS_615_EVENT_TRACK_DET";
 * {@code results615EventTrackDet.jsp}.
 */
@Service
public class Evt615Service {

  /** RESULTS615 screen entry action. */
  public static final String SCREEN = "RESULTS615EVENTTRACKDETACTION";

  static final String PACKAGE = "RESULTS_615_EVENT_TRACK_DET";

  /** results615EventTrackDet.jsp column label key: {@code results.column.<TABLE>.<COLUMN>}. */
  static final String COLUMN_LABEL_PREFIX = "results.column.";

  private final Evt615Dao dao;
  private final Evt610Service headers;
  private final TombstoneService tombstones;
  private final MessageSource messages;

  public Evt615Service(Evt615Dao dao, Evt610Service headers, TombstoneService tombstones, MessageSource messages) {
    this.dao = dao;
    this.headers = headers;
    this.tombstones = tombstones;
    this.messages = messages;
  }

  /**
   * Type O: the opening view rules, the event (it must be the opening's: legacy read the audit
   * details by event id alone, so any event id showed), the client-tier header, then the trail in
   * entry order.
   */
  @Transactional(readOnly = true)
  public Evt615Detail opening(long openingId, long eventId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    Evt615Dao.EventRow event = dao.openingEvent(openingId, eventId)
        .orElseThrow(() -> new EntityNotFoundException(Evt615Detail.class, "openingId", Long.toString(openingId),
            "eventId", Long.toString(eventId)));
    Evt610OpeningHeader header = headers.openingHeader(openingId, PACKAGE);
    return new Evt615Detail("O", header, null, nz(event.actionDate()), nz(event.description()),
        text(event.amendmentNumber()), rows(dao.openingDetails(eventId)));
  }

  /**
   * Type S: the regime header and, when the event is the regime's, its date (date only), action and
   * trail; otherwise those stay blank and the list empty (legacy swallowed NO_DATA_FOUND).
   */
  @Transactional(readOnly = true)
  public Evt615Detail standards(long regimeId, long eventId) {
    Evt610StandardsHeader header = headers.standardsHeader(regimeId);
    Evt615Dao.EventRow event = dao.regimeEvent(regimeId, eventId).orElse(new Evt615Dao.EventRow(null, null, null));
    return new Evt615Detail("S", null, header, nz(event.actionDate()), nz(event.description()), "",
        rows(dao.regimeDetails(regimeId, eventId)));
  }

  private List<Evt615Detail.Row> rows(List<Evt615Dao.DetailRow> rows) {
    return rows.stream().map(d -> new Evt615Detail.Row(nz(d.tableName()), nz(d.columnName()),
        columnLabel(d.tableName(), d.columnName()), nz(d.businessIdentifier()), nz(d.oldValue()), nz(d.newValue()),
        nz(d.entryTimestamp()), nz(d.entryUserid()))).toList();
  }

  /** The bundle label, else the raw column name (the JSP caught the missing-key JspException). */
  String columnLabel(String table, String column) {
    String label = messages.getMessage(COLUMN_LABEL_PREFIX + nz(table) + "." + nz(column), null, null,
        Locale.CANADA);
    return label == null ? nz(column) : label;
  }
}
