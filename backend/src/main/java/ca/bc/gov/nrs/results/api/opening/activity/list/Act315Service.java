package ca.bc.gov.nrs.results.api.opening.activity.list;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuAudit;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS315 Activities: {@code RESULTS_315_ACTIVITIES.MAINLINE} GET / Sort / REMOVE (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00810__RESULTS_315_ACTIVITIES.sql}; docs/legacy/plsql-catalog.md "RESULTS_315_ACTIVITIES";
 * docs/legacy/screens.md A315) with the legacy action around it ({@code Results315ActivitiesAction},
 * {@code Results315ActivitiesForm}). Removal goes through the activities core (docs/activities.md §3-4, "315 REMOVE").
 */
@Service
public class Act315Service {

  /** Server-side guard for the status lock legacy applied to the Delete button only (S9; no legacy key). */
  static final String STATUS_LOCKED = "results.error.forbidden";
  /** {@code Results315ActivitiesForm.enableDelete} (:274-288): Delete off for Retired / Amalgamated openings. */
  static final Set<String> LOCKED_STATUSES = Set.of("RET", "AMG");

  private final Act315Dao dao;
  private final AtuReader reader;
  private final AtuValidator validator;
  private final AtuStore store;
  private final AtuAudit atuAudit;
  private final OpeningWriteSupport writes;
  private final TombstoneService tombstones;
  private final StoredObjects objects;

  public Act315Service(Act315Dao dao, AtuReader reader, AtuValidator validator, AtuStore store, AtuAudit atuAudit,
      OpeningWriteSupport writes, TombstoneService tombstones, StoredObjects objects) {
    this.dao = dao;
    this.reader = reader;
    this.validator = validator;
    this.store = store;
    this.atuAudit = atuAudit;
    this.writes = writes;
    this.tombstones = tombstones;
    this.objects = objects;
  }

  /** MAINLINE('GET') / ('Sort'): the tombstone's view security first (legacy ran the tombstone), then the list. */
  @Transactional(readOnly = true)
  public Act315List list(long openingId, Act315Sort sort, UserContext user) {
    tombstones.requireViewable(openingId, user);
    return load(openingId, sort);
  }

  Act315List load(long openingId, Act315Sort sort) {
    String[] dates = dao.maxDisturbanceDates(openingId);
    return new Act315List(openingId, sort, dao.trialComment(openingId), dates[0], dates[1],
        reader.disturbanceCount(openingId), reader.forestCoverExists(openingId) ? "Y" : "N",
        sort.sort(dao.rows(openingId)));
  }

  /** The resolver's lookup: which screen an ATU of this opening opens in (315 Details routing). */
  @Transactional(readOnly = true)
  public Act315Summary summary(long openingId, long atuId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    AtuRecord r = onOpening(openingId, atuId);
    return new Act315Summary(atuId, openingId, r.silvBaseCode() == null ? "" : r.silvBaseCode(),
        r.resultsInd() == null ? "" : r.resultsInd());
  }

  /**
   * Row Delete = MAINLINE('REMOVE') → {@code remove} (body 106-139), then the legacy handleGet (default sort,
   * {@code formBean.setSortOrder("")}). Steps:
   * <ol>
   *   <li>key-changed test and write fence ({@code writes.begin}, R16 / S10);</li>
   *   <li>the Delete button's status lock (not RET / AMG), enforced on the server (S9);</li>
   *   <li>no audit event first: MAINLINE set auditing 'N', so the ATU, milestone and CBOA writes are not audited;</li>
   *   <li>{@code results_atu.init(id); get; set_revision_count; validate_remove}, then {@code remove};</li>
   *   <li>the DEL event "Deleting Activity: Activity ID=&lt;id&gt;; Activity Base = &lt;base&gt; " after it;</li>
   *   <li>no OPENING update (unlike 316 / 317); map-image objects deleted after commit (T5).</li>
   * </ol>
   */
  @Transactional
  public Act315List remove(long openingId, long atuId, Act315DeleteRequest req, UserContext user) {
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    checkStatusLock(op.openingStatusCode());
    // Legacy SELECT opening_id, silv_base_code INTO (NO_DATA_FOUND unhandled): a row deleted meanwhile is the
    // record-modified message here (R7); a row of another opening is not found (scoped as R33).
    AtuRecord r = reader.find(atuId).orElseThrow(() -> new BusinessRuleException(RevisionCheck.modified2()));
    if (r.openingId() == null || r.openingId() != openingId) throw notFound(openingId, atuId);
    AtuDraft d = AtuDraft.of(r).revisionCount(req.revisionCount());
    List<RuleViolation> v = validator.validateRemove(d);
    if (!v.isEmpty()) throw new BusinessRuleException(v);
    List<String> keys = store.remove(d, user);
    atuAudit.deleteEvent(openingId, atuId, r.silvBaseCode(), user.userId());
    keys.forEach(objects::deleteAfterCommit);
    return load(openingId, Act315Sort.COMPLETION_DATE);
  }

  /** {@code enableDelete}: status not RET / AMG. */
  static void checkStatusLock(String status) {
    if (status != null && LOCKED_STATUSES.contains(status)) {
      throw new BusinessRuleException(RuleViolation.error(STATUS_LOCKED));
    }
  }

  private AtuRecord onOpening(long openingId, long atuId) {
    AtuRecord r = reader.find(atuId).orElseThrow(() -> notFound(openingId, atuId));
    if (r.openingId() == null || r.openingId() != openingId) throw notFound(openingId, atuId);
    return r;
  }

  private static EntityNotFoundException notFound(long openingId, long atuId) {
    return new EntityNotFoundException(AtuRecord.class, "openingId", Long.toString(openingId),
        "activityTreatmentUnitId", Long.toString(atuId));
  }
}
