package ca.bc.gov.nrs.results.api.opening.tenure;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS305 Multi-Tenure: {@code RESULTS_305_MULTI_TENURE.MAINLINE} GET / SAVE
 * (ADD, CHANGE + UPDATE_PRIMARY) / REMOVE (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00799__RESULTS_305_MULTI_TENURE.sql}) with the
 * legacy action around it ({@code Results305MultiTenureAction},
 * {@code Results305MultiTenureForm}). One method per legacy rule; the
 * javadoc cites the package body lines.
 */
@Service
public class MultiTenureService {

  static final String SCREEN = "RESULTS_305_MULTI_TENURE";
  static final String TABLE = "CUT_BLOCK_OPEN_ADMIN";

  static final String TENURE_OPENING = "results.web.usr.database.record.tenureOpening";
  static final String TENURE_EXISTS = "results.web.usr.database.record.tenureExists";
  static final String ONE_PRIME = "results.web.usr.database.record.onePrime";
  static final String NO_CHANGE_PRIMARY = "results.web.usr.database.record.noChangePrimary";
  static final String DISTURBANCE_EXISTS = "results.web.usr.database.record.disturbanceExists";
  static final String DELETE_PRIMARY = "results.web.usr.database.record.deletePrimary";
  static final String NO_DELETE = "results.web.usr.database.record.noDelete";
  static final String REQUIRED = "sil.error.usr.required";
  /** Server-side guard for the status lock legacy applied to the buttons only (no legacy key). */
  static final String STATUS_LOCKED = "results.error.forbidden";

  /** {@code Results305MultiTenureForm.getSaveEnabled}: buttons off for Retired / Amalgamated openings. */
  static final Set<String> LOCKED_STATUSES = Set.of("RET", "AMG");
  /** {@code RESULTS_OPENING.OPENING_CAN_BE_UPDATED}: the statuses that get an audit event. */
  static final Set<String> AUDITED_STATUSES = Set.of("APP", "AMD", "SUB", "AMG", "FG");
  static final String AUDIT_DESCRIPTION = "Opening/related details were modified.";

  private final CboaDao dao;
  private final TenureValidationDao openings;
  private final TenureValidation validation;
  private final CboaMaintenance cboa;
  private final OpeningWriteSupport writes;
  private final AuditService audit;
  private final TombstoneService tombstones;

  public MultiTenureService(CboaDao dao, TenureValidationDao openings, TenureValidation validation,
      CboaMaintenance cboa, OpeningWriteSupport writes, AuditService audit, TombstoneService tombstones) {
    this.dao = dao;
    this.openings = openings;
    this.validation = validation;
    this.cboa = cboa;
    this.writes = writes;
    this.audit = audit;
    this.tombstones = tombstones;
  }

  // ---------------------------------------------------------------- GET

  /** MAINLINE('GET'): the tombstone's view security first, then the list (body 783-843). */
  @Transactional(readOnly = true)
  public MultiTenure get(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    return load(openingId);
  }

  private MultiTenure load(long openingId) {
    return new MultiTenure(openingId, dao.list(openingId));
  }

  // ---------------------------------------------------------------- SAVE

  /**
   * Save: the form's Save validator, the key-changed test and write fence,
   * the status lock, the UPD audit event (created before the package's own
   * checks, as legacy), then ADD or CHANGE (body 484-522); returns the
   * re-read list (legacy handleGet after commit).
   */
  @Transactional
  public MultiTenure save(long openingId, TenureSaveRequest req, UserContext user) {
    // Results305MultiTenureForm.forceFormats (Save) upper-cases; the bean setters trimmed.
    TenureValues entered = new TenureValues(upper(req.forestFileId()), upper(req.cuttingPermitId()),
        upper(req.cutBlockId()), upper(req.timberMark()));
    String primeInd = trim(req.primeLicenceInd());
    requireLicence(entered);

    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    checkStatusLock(op);
    startAuditEvent(op, user);

    if (req.revisionCount() != null) {
      change(openingId, req.cutBlockOpenAdminId(), primeInd, req.revisionCount(), user);
    } else {
      add(openingId, entered, primeInd, user);
    }
    return load(openingId);
  }

  /** {@code RequiredFieldValidator(saveForm, "p_forest_file_id_c", "License Number")} (form :65-66, :190). */
  static void requireLicence(TenureValues entered) {
    if (entered.forestFileId() == null) {
      throw new BusinessRuleException(RuleViolation.fieldError("forestFileId", REQUIRED, "License Number"));
    }
  }

  /** {@code getSaveEnabled} (form :393-401): Save/Delete/Update/Cancel are off for RET and AMG. */
  static void checkStatusLock(OpeningWriteContext op) {
    if (op.openingStatusCode() != null && LOCKED_STATUSES.contains(op.openingStatusCode())) {
      throw new BusinessRuleException(RuleViolation.error(STATUS_LOCKED));
    }
  }

  /** MAINLINE (body 846-855, 869-879): {@code INSERT_AUDIT_EVENT('UPD')} when OPENING_CAN_BE_UPDATED(status). */
  private void startAuditEvent(OpeningWriteContext op, UserContext user) {
    String status = op.openingStatusCode();
    if (status != null && AUDITED_STATUSES.contains(status)) {
      audit.startEvent(AuditEventRequest.forOpening(op.openingId(), "UPD", AUDIT_DESCRIPTION, user.userId())
          .withOpeningStatus(status));
    }
  }

  /** ADD (body 192-348). */
  void add(long openingId, TenureValues entered, String primeInd, UserContext user) {
    // Lines 258-271: the standard tenure edits with the opening's district and category.
    TenureValidationDao.OpeningInfo o = openings.opening(openingId);
    TenureValidation.Result r = validation.validate(o == null ? null : o.adminDistrictNo(),
        o == null ? null : o.openCategoryCode(), entered);
    if (!r.ok()) throw new BusinessRuleException(r.errors());
    TenureValues v = r.tenure();

    // Lines 275-301.
    if (dao.countTenureOnOtherOpenings(openingId, v) > 0) {
      throw new BusinessRuleException(RuleViolation.error(TENURE_OPENING));
    }
    if (dao.countTenureOnOpening(openingId, v) > 0) {
      throw new BusinessRuleException(RuleViolation.error(TENURE_EXISTS));
    }

    // Lines 303-318: anything but 'No' is prime; the opening's only blank row forces prime.
    String ind = "No".equals(primeInd) ? "N" : "Y";
    if (dao.blankRowCount(openingId) == 1) {
      ind = "Y";
    }

    // Lines 320-333: assign, then reconcile with the (re-read) prime gross area.
    cboa.assignTenure(openingId, v, cboa.openingGrossArea(openingId), ind, user);
    cboa.reconcile(openingId, cboa.openingGrossArea(openingId), user);
  }

  /** CHANGE (body 356-476): change which tenure is the prime licence. */
  void change(long openingId, Long cboaId, String primeInd, long revisionCount, UserContext user) {
    // Lines 384-389.
    String ind = "Yes".equals(primeInd) ? "Y" : "N";

    // Lines 393-402: the count includes the blank row; the prime's gross area is a SELECT INTO (not guarded).
    int count = dao.countForOpening(openingId);
    List<BigDecimal> prime = dao.primeGrossAreas(openingId);
    if (prime.isEmpty()) throw new EmptyResultDataAccessException(1);
    if (prime.size() > 1) throw new IncorrectResultSizeDataAccessException(1, prime.size());

    if (count == 1) {
      // Lines 405-410: the only tenure stays prime.
      if ("N".equals(ind)) throw new BusinessRuleException(RuleViolation.error(ONE_PRIME));
    } else if (count == 2) {
      // Lines 414-432: the two rows swap, whatever was asked for the non-prime one.
      Long primeId = firstOrNull(dao.primeIds(openingId));
      if (cboaId == null || primeId == null) return;
      if (!cboaId.equals(primeId)) {
        updatePrimary(openingId, cboaId, revisionCount, user);
      } else if ("N".equals(ind)) {
        throw new BusinessRuleException(RuleViolation.error(NO_CHANGE_PRIMARY));
      }
    } else if (count > 2) {
      // Lines 438-466.
      Long primeId = firstOrNull(dao.primeIds(openingId));
      if (cboaId == null || primeId == null) return;
      if ("N".equals(ind)) {
        if (cboaId.equals(primeId)) throw new BusinessRuleException(RuleViolation.error(NO_CHANGE_PRIMARY));
      } else if (!cboaId.equals(primeId)) {
        updatePrimary(openingId, cboaId, revisionCount, user);
      }
    }
  }

  /** UPDATE_PRIMARY (body 68-184): old prime off, its roll-up; new prime on (revision-checked), its roll-up. */
  void updatePrimary(long openingId, long newPrimeId, long revisionCount, UserContext user) {
    CboaDao.CboaKey old = firstOrNull(dao.otherPrimeRows(openingId, newPrimeId));
    if (dao.unsetOtherPrimes(openingId, newPrimeId, user) <= 0) throw updatePrimaryModified();
    cboa.rollUpPrimeChange(openingId, old == null ? emptyKey() : old, 'Y', 'N', user);

    CboaDao.CboaKey row = firstOrNull(dao.rowOfOpening(openingId, newPrimeId));
    if (dao.makePrime(openingId, newPrimeId, revisionCount, user) <= 0) throw updatePrimaryModified();
    cboa.rollUpPrimeChange(openingId, row == null ? emptyKey() : row, 'N', 'Y', user);
  }

  /** {@code record.modified:RESULTS_305_MULTI_TENURE,UPDATE_PRIMARY ,CUT_BLOCK_OPEN_ADMIN} (the space is legacy's). */
  private static BusinessRuleException updatePrimaryModified() {
    return new BusinessRuleException(RevisionCheck.modified(SCREEN, "UPDATE_PRIMARY ", TABLE));
  }

  // ---------------------------------------------------------------- REMOVE

  /**
   * Delete: key-changed test and write fence, status lock, UPD audit event,
   * then REMOVE (body 530-707) with the row's listed values; returns the
   * re-read list.
   */
  @Transactional
  public MultiTenure remove(long openingId, long cboaId, TenureDeleteRequest req, UserContext user) {
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    checkStatusLock(op);
    startAuditEvent(op, user);
    removeTenure(openingId, cboaId, trimToNull(req.forestFileId()), trimToNull(req.cutBlockId()),
        trim(req.primeLicenceInd()), req.revisionCount(), user);
    return load(openingId);
  }

  void removeTenure(long openingId, long cboaId, String forestFileId, String cutBlockId, String primeInd,
      Long revisionCount, UserContext user) {
    // Lines 569-574: any DN activity linked to any tenure blocks every removal.
    if (dao.disturbanceLinked(openingId)) {
      throw new BusinessRuleException(RuleViolation.error(DISTURBANCE_EXISTS));
    }
    // Lines 578-586.
    int count = dao.countForOpening(openingId);
    if (count > 1 && "Yes".equals(primeInd)) {
      throw new BusinessRuleException(RuleViolation.error(DELETE_PRIMARY));
    }
    // Lines 588-606: a non-prime tenure is released to FTA (logical delete).
    if ("No".equals(primeInd)) {
      requireOneRow(revisionCount == null ? 0 : dao.unlink(openingId, cboaId, revisionCount, user));
    }
    // Lines 608-695: the last tenure.
    if (count == 1 && "Yes".equals(primeInd)) {
      String category = openings.openCategory(openingId);
      if (openings.siteplanCategoryCount(category) == 1) {
        throw new BusinessRuleException(RuleViolation.error(NO_DELETE));
      }
      // Lines 631-640 (SELECT INTO by id; a vanished row is reported as modified rather than a system error).
      CboaDao.Snapshot s = firstOrNull(dao.snapshotOfRow(openingId, cboaId));
      if (s == null) throw removeModified();
      // Lines 643-666: the blank prime row that keeps the opening's areas.
      dao.insertBlankRow(openingId, s, user);
      // Lines 670-690: a partial tenure (licence without block) is deleted, any other is released.
      int rows;
      if (revisionCount == null) {
        rows = 0;
      } else if (cutBlockId == null && forestFileId != null) {
        rows = dao.deleteRow(openingId, cboaId, revisionCount);
      } else {
        rows = dao.unlink(openingId, cboaId, revisionCount, user);
      }
      requireOneRow(rows);
    }
  }

  private static void requireOneRow(int rows) {
    if (rows <= 0) throw removeModified();
  }

  /** {@code record.modified:RESULTS_305_MULTI_TENURE,REMOVE,CUT_BLOCK_OPEN_ADMIN}. */
  private static BusinessRuleException removeModified() {
    return new BusinessRuleException(RevisionCheck.modified(SCREEN, "REMOVE", TABLE));
  }

  // ---------------------------------------------------------------- helpers

  private static CboaDao.CboaKey emptyKey() {
    return new CboaDao.CboaKey(null, null, null, null, null, null);
  }

  private static <T> T firstOrNull(List<T> rows) {
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** Legacy bean setter (trim) then {@code forceFormats} (upper case); blank is NULL to the package. */
  static String upper(String s) {
    String t = trimToNull(s);
    return t == null ? null : t.toUpperCase(Locale.ROOT);
  }

  static String trimToNull(String s) {
    if (s == null) return null;
    String t = s.trim();
    return t.isEmpty() ? null : t;
  }

  private static String trim(String s) {
    return s == null ? "" : s.trim();
  }
}
