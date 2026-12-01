package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationDao;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Dao.Facts;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.Candidate;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.Opening;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SelectionRequest;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SubmitRequest;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SubmitResult;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Writer.Saved;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneSearchRequest;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS345 Opening Amalgamation request ({@code Results345OpenAmalgAction}, {@code RESULTS_345_OPEN_AMALG.MAINLINE}
 * GET / SAVE; docs/legacy/screens.md "RESULTS345 Opening Amalgamation (submission)", docs/legacy/plsql-catalog.md
 * "RESULTS_345_OPEN_AMALG"). The request it creates (a new AMG opening plus {@code OPENING_AMALGAMATION}) is what
 * RESULTS210 ({@code opening.amalgamation.Amg210Service}) shows, approves or rejects.
 *
 * <p>Server-side checks added (legacy only enabled or disabled buttons, and trusted the session list): Select as
 * Primary / Add require status APP and (primary) no primary yet; Submit requires a primary and a listed opening,
 * re-checks every opening (view security, {@code USER_CAN_UPDATE_OPENING}, still APP, same district, no duplicates)
 * with the rows locked {@code FOR UPDATE}.
 */
@Service
public class Amg345Service {

  private final TombstoneService tombstones;
  private final Amg345Dao dao;
  private final Amg345Writer writer;
  private final Amg345Mail mail;
  private final AmalgamationDao amalgamations;
  private final ResultsAccessGuard guard;
  private final MessageSource messages;

  public Amg345Service(TombstoneService tombstones, Amg345Dao dao, Amg345Writer writer, Amg345Mail mail,
      AmalgamationDao amalgamations, ResultsAccessGuard guard, MessageSource messages) {
    this.tombstones = tombstones;
    this.dao = dao;
    this.writer = writer;
    this.mail = mail;
    this.amalgamations = amalgamations;
    this.guard = guard;
    this.messages = messages;
  }

  // ── Go ────────────────────────────────────────────────────────────────

  /** Go: {@code RESULTS_TOMBSTONE.MAINLINE('GET')} on the criteria, then {@code get}. */
  @Transactional(readOnly = true)
  public Candidate search(TombstoneSearchRequest request, UserContext user) {
    return candidate(tombstones.search(request, user));
  }

  /** Entry with an opening (legacy {@code p_new_opening_id = bucket.p_opening_id}, then GET). */
  @Transactional(readOnly = true)
  public Candidate get(long openingId, UserContext user) {
    return candidate(tombstones.requireViewable(openingId, user));
  }

  private Candidate candidate(Tombstone t) {
    long openingId = Long.parseLong(t.keys().openingId());
    Facts f = dao.facts(openingId);
    if (f == null) throw new BusinessRuleException(RevisionCheck.modified2());
    List<UiMessage> msgs = new ArrayList<>();
    if (!"APP".equalsIgnoreCase(t.openingStatusCode())) msgs.add(UiMessage.info(text(Amg345Rules.APP_ONLY)));
    return new Candidate(t, dao.opening(f), msgs);
  }

  // ── Select as Primary / Add to Amalgamation List ──────────────────────

  /** The row to put in the primary slot or the list, after the legacy (and button) checks. */
  @Transactional(readOnly = true)
  public Opening select(SelectionRequest r, boolean asPrimary, UserContext user) {
    if (r.openingId() == null) {
      throw new BusinessRuleException(RuleViolation.fieldError("openingId", "sil.error.usr.required", "Opening Id"));
    }
    tombstones.requireViewable(r.openingId(), user);
    Facts candidate = existing(r.openingId());
    List<Long> list = r.openingIds() == null ? List.of() : r.openingIds();
    Facts primary = r.primaryOpeningId() == null ? null : dao.facts(r.primaryOpeningId());
    Facts first = list.isEmpty() ? null : dao.facts(list.get(0));
    RuleViolation v = Amg345Rules.selection(candidate, asPrimary, r.primaryOpeningId(), primary, list, first);
    if (v != null) throw new BusinessRuleException(v);
    return dao.opening(candidate);
  }

  // ── Submit Amalgamation ───────────────────────────────────────────────

  /**
   * {@code handleSave}: {@code RESULTS_345_OPEN_AMALG.MAINLINE('SAVE')} ({@code RESULTS_OPENING_AMALGAMATION.SAVE}
   * with xml 'N', then {@code MAX(results_audit_event_id)} of the new opening), the two e-mails, and the legacy
   * messages. Legacy then cleared the whole form (primary, list and tombstone).
   */
  @Transactional
  public SubmitResult submit(SubmitRequest r, UserContext user) {
    RuleViolation incomplete = Amg345Rules.complete(r.primaryOpeningId(), r.openingIds());
    if (incomplete != null) throw new BusinessRuleException(incomplete);
    List<Long> ids = new ArrayList<>();
    ids.add(r.primaryOpeningId());
    ids.addAll(r.openingIds());

    for (Long id : ids) {
      tombstones.requireViewable(id, user);
      guard.assertCanUpdateOpening(id, user);
    }
    Map<Long, Facts> locked = dao.lock(ids);
    List<RuleViolation> errors = Amg345Rules.submit(ids, locked);
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);

    Saved saved = writer.save(ids, user.userId(), "N");
    Long event = amalgamations.latestAuditEvent(saved.newOpeningId());
    List<UiMessage> msgs = new ArrayList<>(mail.submitted(saved.newOpeningId(), user.userId(),
        Amg345Rules.openingIdList(ids), locked.get(ids.get(0)).adminDistrictNo(), event));
    msgs.add(UiMessage.info(text(Amg345Rules.SAVE_SUCCESS)));
    msgs.add(UiMessage.info(text(Amg345Rules.SUBMISSION_SUCCESS)));
    return new SubmitResult(saved.newOpeningId(), saved.amalgamationId(), msgs);
  }

  private Facts existing(long openingId) {
    Facts f = dao.facts(openingId);
    if (f == null) throw new BusinessRuleException(RevisionCheck.modified2());
    return f;
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }
}
