package ca.bc.gov.nrs.results.api.eventtracking;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS610 Event Tracking History and its Event Description popup (read-only). Spec:
 * docs/legacy/screens.md "E610"; plsql-catalog "RESULTS_610_EVENT_TRACK_HIST"; legacy
 * {@code Results610EventTrackHistAction}, {@code Results610EventTrackHistDescrAction},
 * {@code results610EventTrackHist.jsp}.
 */
@Service
public class Evt610Service {

  /** RESULTS610 screen entry action. */
  public static final String SCREEN = "RESULTS610EVENTTRACKHISTACTION";

  /** RESULTS610 Event Description popup action. */
  public static final String DESCRIPTION_SCREEN = "RESULTS610EVENTTRACKHISTDESCRACTION";

  /** {@code results.web.usr.database.record.toomany:<pkg>,GET,<table>} ("Multiple records were found..."). */
  static final String TOO_MANY = "results.web.usr.database.record.toomany";

  /** The table text of the header's TOO_MANY_ROWS error. */
  static final String HEADER_TABLES = "V_CLIENT_PUBLIC or CUT_BLOCK_OPEN_ADMIN or FOREST_FILE_CLIENT";

  static final String PACKAGE = "RESULTS_610_EVENT_TRACK_HIST";

  /** results610EventTrackHist.jsp: descriptions longer than this show their start, "..." and Comments. */
  static final int DESCRIPTION_SHOWN = 50;

  /** The header client tiers, in priority order. */
  static final List<String> CLIENT_TIERS = List.of("R", "O", "A");

  private final Evt610Dao dao;
  private final TombstoneService tombstones;

  public Evt610Service(Evt610Dao dao, TombstoneService tombstones) {
    this.dao = dao;
    this.tombstones = tombstones;
  }

  /** Type O: the opening view rules (TombstoneService), the header, then the events newest first. */
  @Transactional(readOnly = true)
  public Evt610History opening(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    Evt610OpeningHeader header = openingHeader(openingId, PACKAGE);
    List<Evt610Row> rows = dao.openingEvents(openingId).stream().map(Evt610Service::row).toList();
    return new Evt610History("O", header, null, rows);
  }

  /** Type S: the regime header (blank name and objective when it does not exist) and its events. */
  @Transactional(readOnly = true)
  public Evt610History standards(long regimeId) {
    List<Evt610Row> rows = dao.regimeEvents(regimeId).stream().map(Evt610Service::row).toList();
    return new Evt610History("S", null, standardsHeader(regimeId), rows);
  }

  /**
   * The Event Description popup of an opening's row: an audit event ({@code auditEventId}) or a
   * stocking event history row ({@code stockingEventHistoryId}). Legacy read the row by its list
   * index from the session form; here it is read again by id, and only for the opening.
   */
  @Transactional(readOnly = true)
  public Evt610Description openingDescription(long openingId, Long auditEventId, Long stockingEventHistoryId,
      UserContext user) {
    tombstones.requireViewable(openingId, user);
    if (auditEventId != null) {
      return dao.openingEventDescription(openingId, auditEventId).map(Evt610Description::new)
          .orElseThrow(() -> notFound("openingId", openingId, "auditEventId", auditEventId));
    }
    if (stockingEventHistoryId != null) {
      return dao.stockingEventDescription(openingId, stockingEventHistoryId).map(Evt610Description::new)
          .orElseThrow(() -> notFound("openingId", openingId, "stockingEventHistoryId", stockingEventHistoryId));
    }
    throw notFound("openingId", openingId, "auditEventId", null);
  }

  /** The Event Description popup of a regime's audit event. */
  @Transactional(readOnly = true)
  public Evt610Description standardsDescription(long regimeId, long auditEventId) {
    return dao.regimeEventDescription(regimeId, auditEventId).map(Evt610Description::new)
        .orElseThrow(() -> notFound("standardsId", regimeId, "auditEventId", auditEventId));
  }

  /**
   * The type O header (RESULTS610 and RESULTS615): the first client tier (R, O, A) with rows; more
   * than one row in that tier is the package's TOO_MANY_ROWS error; no tier: only the opening id.
   *
   * @param pkg the package named in the error text
   */
  Evt610OpeningHeader openingHeader(long openingId, String pkg) {
    for (String tier : CLIENT_TIERS) {
      List<Evt610Dao.HeaderRow> rows = dao.clientTier(openingId, tier);
      if (rows.isEmpty()) continue;
      if (rows.size() > 1) {
        throw new BusinessRuleException(RuleViolation.error(TOO_MANY, pkg, "GET", HEADER_TABLES));
      }
      Evt610Dao.HeaderRow h = rows.get(0);
      return new Evt610OpeningHeader(Long.toString(openingId), nz(h.cuttingPermitId()), nz(h.timberMark()),
          nz(h.cutBlockId()), nz(h.forestFileId()), nz(h.clientNumber()), nz(h.location()), nz(h.clientName()));
    }
    return Evt610OpeningHeader.empty(openingId);
  }

  /** The type S header; the id is the one asked for (legacy echoed the bucket's regime id). */
  Evt610StandardsHeader standardsHeader(long regimeId) {
    return dao.regime(regimeId)
        .map(r -> new Evt610StandardsHeader(Long.toString(regimeId), nz(r.name()), nz(r.objective())))
        .orElseGet(() -> new Evt610StandardsHeader(Long.toString(regimeId), "", ""));
  }

  static Evt610Row row(Evt610Dao.EventRow e) {
    String description = nz(e.description());
    boolean truncated = description.length() > DESCRIPTION_SHOWN;
    return new Evt610Row(text(e.amendmentNumber()), nz(e.eventDateTime()), nz(e.userName()), nz(e.event()),
        truncated ? description.substring(0, DESCRIPTION_SHOWN) : description, truncated, nz(e.xmlFileName()),
        nz(e.emailSentInd()), nz(e.sentTo()), e.auditEventId(), e.stockingEventHistoryId());
  }

  private static EntityNotFoundException notFound(String k1, Object v1, String k2, Object v2) {
    return new EntityNotFoundException(Evt610Description.class, k1, String.valueOf(v1), k2, String.valueOf(v2));
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }

  static String text(Long n) {
    return n == null ? "" : Long.toString(n);
  }
}
