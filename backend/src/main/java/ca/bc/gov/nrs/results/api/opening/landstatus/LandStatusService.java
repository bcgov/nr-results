package ca.bc.gov.nrs.results.api.opening.landstatus;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.AreaFormat;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The opening land status: Java replacement of {@code RESULTS_LAND_STATUS}
 * (nr-mof-db {@code PACKAGE_BODIES/V9.00866__RESULTS_LAND_STATUS.sql}) and
 * the read of RESULTS330 ({@code RESULTS_330_LAND_STATUS}, {@code V9.00821}).
 *
 * <h2>For later phases</h2>
 * Call these inside your own {@code @Transactional} write (they join it):
 * <table>
 *   <caption>Legacy callers</caption>
 *   <tr><th>Legacy caller</th><th>Call</th></tr>
 *   <tr><td>Forest cover save, online 321 and ESF
 *       ({@code RESULTS_PROCESS_XML.PROCESS_FOREST_COVER} step 7, after the
 *       polygons are written; once per distinct (opening, submitter))</td>
 *       <td>{@link #createLandStatus(long, String)} with the submitter's user id.
 *       ESF logged a failure as a non-fatal processing error
 *       ("Called Package RESULTS_PROCESS_XML.PROCESS_FOREST_COVER.")</td></tr>
 *   <tr><td>{@code RESULTS_MILESTONES.DECLARE_SU_FG} (every FG declaration, first step)</td>
 *       <td>{@link #updateCurrentLandStatus(long)}; legacy discarded its error</td></tr>
 *   <tr><td>{@code GET_LAND_STATUS_DATE}: forest-cover map image
 *       ({@code RESULTS_MAP_IMAGE.InitializeFCImage}), amalgamation approval
 *       message, {@code FOREST_COVER.entry_timestamp} of a FC save</td>
 *       <td>{@link #getLandStatusDate(long)}</td></tr>
 * </table>
 * Neither write starts an audit event: {@code OPENING_LAND_STATUS} has no audit
 * trigger, and the package never called {@code RESULTS_AUDIT}.
 */
@Service
public class LandStatusService {

  static final String PKG = "RESULTS_LAND_STATUS";
  static final String PROC = "UPDATE_LAND_STATUS";
  static final String TABLE = "OPENING_LAND_STATUS";

  /** {@code results.web.usr.database.record.modified:RESULTS_LAND_STATUS,UPDATE_LAND_STATUS,OPENING_LAND_STATUS;} */
  static final RuleViolation MODIFIED = RevisionCheck.modified(PKG, PROC, TABLE);

  /**
   * {@code results.web.usr.database.unexpected:RESULTS_LAND_STATUS,UPDATE_LAND_STATUS,duplicate land status
   * records exist,please contact support.;} as legacy's parser split it (on commas) into four arguments.
   */
  static final RuleViolation DUPLICATES = RuleViolation.error("results.web.usr.database.unexpected",
      PKG, PROC, "duplicate land status records exist", "please contact support.");

  static final String YES = "Yes";
  static final String NO = "No";

  private static final DateTimeFormatter YYYY_MM_DD = DateTimeFormatter.ofPattern("uuuu-MM-dd");

  private final LandStatusDao dao;
  private final TombstoneService tombstones;

  public LandStatusService(LandStatusDao dao, TombstoneService tombstones) {
    this.dao = dao;
    this.tombstones = tombstones;
  }

  // ---------------------------------------------------------------------------------------------
  // RESULTS_LAND_STATUS
  // ---------------------------------------------------------------------------------------------

  /**
   * {@code CALCULATE_LAND_STATUS}: the eleven areas from the opening's current
   * forest cover (see {@link LandStatusFormulas}). Read-only.
   */
  @Transactional(readOnly = true)
  public LandStatusAreas calculate(long openingId) {
    return LandStatusFormulas.calculate(dao.forestCoverSums(openingId), dao.nonMappedSums(openingId),
        dao.fgNormArea(openingId));
  }

  /**
   * {@code CREATE_LAND_STATUS(opening, user)}: one row per opening per day.
   * <ul>
   *   <li>A row dated today ({@code TRUNC(date) = TRUNC(SYSDATE)}) exists: recalculate and
   *       update every row of today with the areas, {@code update_userid = userId},
   *       {@code update_timestamp = SYSDATE}, {@code revision_count + 1}, guarded by the
   *       revision just read.</li>
   *   <li>Otherwise insert a row dated {@code TRUNC(SYSDATE)}, entry/update user = userId,
   *       timestamps SYSDATE, revision 1.</li>
   * </ul>
   * A duplicate key on a concurrent insert propagates (legacy had no handler either).
   *
   * @param userId legacy {@code p_update_userid} (the submitter, e.g. {@code IDIR\USER})
   */
  @Transactional
  public LandStatusWrite createLandStatus(long openingId, String userId) {
    Optional<Long> todays = dao.todaysRevision(openingId);
    LandStatusAreas areas = calculate(openingId);
    if (todays.isPresent()) {
      int rows = dao.updateToday(openingId, areas, userId, todays.get());
      return new LandStatusWrite(LandStatusWrite.Outcome.UPDATED, areas, rowCountError(rows));
    }
    dao.insertToday(openingId, areas, userId);
    return new LandStatusWrite(LandStatusWrite.Outcome.INSERTED, areas, null);
  }

  /**
   * {@code UPDATE_CURRENT_LAND_STATUS(opening, user)} (FG declaration): recalculate
   * the opening's latest row (and any other row on the same day), <b>areas only</b>:
   * no audit columns and no revision increment (legacy "ptweb41522"; the legacy
   * {@code p_update_userid} was never used, so it is not a parameter). No row: nothing
   * is created ({@link LandStatusWrite.Outcome#NO_ROW}).
   */
  @Transactional
  public LandStatusWrite updateCurrentLandStatus(long openingId) {
    Optional<LandStatusDao.LatestRow> latest = dao.latestRow(openingId);
    if (latest.isEmpty()) return new LandStatusWrite(LandStatusWrite.Outcome.NO_ROW, null, null);
    LandStatusAreas areas = calculate(openingId);
    int rows = dao.updateAreasOnly(openingId, areas, latest.get().date(), latest.get().revisionCount());
    return new LandStatusWrite(LandStatusWrite.Outcome.UPDATED, areas, rowCountError(rows));
  }

  /** {@code GET_LAND_STATUS_DATE}: {@code MAX(opening_land_status_date)} (with its time), empty when none. */
  @Transactional(readOnly = true)
  public Optional<LocalDateTime> getLandStatusDate(long openingId) {
    return dao.maxDate(openingId);
  }

  /** {@code UPDATE_LAND_STATUS}: {@code SQL%ROWCOUNT = 0} → modified; {@code > 1} → duplicates (not undone). */
  static RuleViolation rowCountError(int rows) {
    if (rows == 0) return MODIFIED;
    if (rows > 1) return DUPLICATES;
    return null;
  }

  // ---------------------------------------------------------------------------------------------
  // RESULTS330 (RESULTS_330_LAND_STATUS.MAINLINE('GET'))
  // ---------------------------------------------------------------------------------------------

  /**
   * The 330 screen: tombstone view security first (legacy ran {@code RESULTS_TOMBSTONE}
   * then the local GET), then the three "all declared" indicators and the history.
   * Legacy also computed {@code P_OPENING_GROSS_AREA}; the JSP never showed it (the
   * tombstone has it), so it is not returned.
   */
  @Transactional(readOnly = true)
  public LandStatusScreen get(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    return new LandStatusScreen(
        allDeclared(openingId, "PH"),
        allDeclared(openingId, "RG"),
        allDeclared(openingId, "FG"),
        dao.rows(openingId).stream().map(LandStatusService::row).toList());
  }

  /** "Yes" iff the opening's SSUs have at least one milestone of the type and all are declared. */
  String allDeclared(long openingId, String milestoneType) {
    LandStatusDao.MilestoneCounts c = dao.milestoneCounts(openingId, milestoneType);
    return indicator(c.total(), c.declared());
  }

  static String indicator(long total, long declared) {
    return total == declared && total != 0 ? YES : NO;
  }

  static LandStatusScreen.Row row(LandStatusDao.StoredRow r) {
    BigDecimal totalNp = add(r.npUnn(), r.npNat(), r.npFor());
    BigDecimal totalNsr = add(r.nsrNpl(), r.nsrPl(), r.nsrNat());
    BigDecimal totalImm = add(r.srArt(), r.srNat());
    BigDecimal totalOther = add(r.mat(), r.ncBr());
    return new LandStatusScreen.Row(
        r.date() == null ? "" : r.date().format(YYYY_MM_DD),
        fmt(r.npUnn()), fmt(r.npNat()), fmt(r.npFor()), fmt(totalNp),
        fmt(r.nsrNpl()), fmt(r.nsrPl()), fmt(r.nsrNat()), fmt(totalNsr),
        fmt(r.srArt()), fmt(r.srNat()), fmt(totalImm),
        fmt(r.mat()), fmt(r.ncBr()), fmt(totalOther),
        fmt(r.fgNorm()),
        fmt(add(totalNp, totalNsr, totalImm, totalOther)));
  }

  /** Oracle {@code +}: NULL if any operand is NULL. */
  static BigDecimal add(BigDecimal... vs) {
    BigDecimal sum = BigDecimal.ZERO;
    for (BigDecimal v : vs) {
      if (v == null) return null;
      sum = sum.add(v);
    }
    return sum;
  }

  /**
   * {@code TO_CHAR(x,'fm999990.0')} / {@code 'fm9999990.0'}: one decimal, at least one
   * integer digit, NULL as "". The columns are {@code NUMBER(7,1)}, so both masks give
   * the same text as the tombstone's one-decimal format for every storable value.
   */
  static String fmt(BigDecimal v) {
    return AreaFormat.oneDecimal(v);
  }
}
