package ca.bc.gov.nrs.results.api.opening.tenure;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_CUT_BLOCK_OPEN_ADMIN} (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00857__RESULTS_CUT_BLOCK_OPEN_ADMIN.sql}): the
 * tenure-link rules shared by 302 and 305. ASSIGN_TENURE claims the FTA row
 * (else fills the opening's blank row, else inserts) and removes a leftover
 * blank row; SET_PRIME makes one tenure the prime licence; RECONCILE rolls the
 * DN (disturbance) activities up into every tenure row, the prime also taking
 * the unassigned ones; the 9-argument MAINLINE re-rolls one tenure after a
 * prime swap.
 *
 * <p>Must run inside the caller's transaction (a failure rolls everything
 * back, as the legacy Java rolled back on any message). SELECT INTO
 * statements that legacy did not guard (NO_DATA_FOUND / TOO_MANY_ROWS) throw
 * a data-access exception here too: a system error, as on the legacy screen.
 */
@Component
public class CboaMaintenance {

  private final CboaDao dao;

  public CboaMaintenance(CboaDao dao) {
    this.dao = dao;
  }

  /**
   * {@code RESULTS_OPENING.GET_OPENING_GROSS_AREA(id)} (V9.00870 body 83-105): the prime
   * row's {@code opening_gross_area}; NULL with no prime row; more than one
   * prime row raised TOO_MANY_ROWS (unhandled).
   */
  public BigDecimal openingGrossArea(long openingId) {
    List<BigDecimal> v = dao.primeGrossAreas(openingId);
    if (v.size() > 1) throw new IncorrectResultSizeDataAccessException(1, v.size());
    return v.isEmpty() ? null : v.get(0);
  }

  /**
   * {@code ASSIGN_TENURE} (CBOA body 680-891) with the arguments the 305
   * screen passes (opening gross area and prime indicator; the optional
   * disturbance / planned values are NULL).
   */
  public void assignTenure(long openingId, TenureValues in, BigDecimal grossArea, String primeInd,
      UserContext user) {
    // Lines 707-744: resolve the missing CP / mark (SELECT INTO, not guarded).
    TenureValues v;
    if (in.cutBlockId() != null) {
      CboaDao.CboaKey k = single(dao.resolveByBlock(in));
      v = new TenureValues(k.forestFileId(), k.cuttingPermitId(), k.cutBlockId(), k.timberMark());
    } else if (in.cuttingPermitId() != null) {
      String[] r = single(dao.resolveByPermit(in));
      v = new TenureValues(r[0], r[1], null, r[2]);
    } else {
      v = new TenureValues(in.forestFileId(), null, null, null);
    }

    // Lines 746-880: claim the FTA row; else fill the blank row; else insert. A claim removes the blank row.
    if (dao.claimRow(openingId, v, primeInd, grossArea, user) == 0) {
      if (dao.fillBlankRow(openingId, v, primeInd, grossArea, user) == 0) {
        dao.insertTenure(openingId, v, primeInd, grossArea, user);
      }
    } else {
      dao.deleteBlankRows(openingId);
    }

    // Lines 882-889.
    if ("Y".equals(primeInd)) {
      setPrime(openingId, v, user);
    }
  }

  /**
   * {@code SET_PRIME} (CBOA body 591-665): every row non-prime, then the
   * tenure's row(s) prime; none found is
   * {@code record.modified:RESULTS_CUT_BLOCK_OPEN_ADMIN,SET_PRIME,CBOA}
   * (legacy left every row non-prime and relied on the rollback). Then RECONCILE.
   */
  public void setPrime(long openingId, TenureValues v, UserContext user) {
    dao.clearPrime(openingId, user);
    if (dao.setPrime(openingId, v, user) == 0) {
      throw new BusinessRuleException(RevisionCheck.modified("RESULTS_CUT_BLOCK_OPEN_ADMIN", "SET_PRIME", "CBOA"));
    }
    reconcile(openingId, null, user);
  }

  /**
   * {@code RECONCILE} (CBOA body 498-581): for each tenure row, prime first,
   * the sum / first start / last end of its DN activities (planned ones
   * included); a prime row also takes the DN activities linked to no
   * tenure. A given gross area is written to every row.
   */
  public void reconcile(long openingId, BigDecimal grossArea, UserContext user) {
    for (CboaDao.ReconcileRow r : dao.reconcileRows(openingId)) {
      BigDecimal area = r.area();
      Timestamp start = r.start();
      Timestamp end = r.end();
      if ("Y".equals(r.primeInd())) {
        CboaDao.Rollup u = dao.unassignedDisturbance(openingId);
        area = nvl0(area).add(nvl0(u.area()));
        // "start IS NULL OR unassigned < start" (a NULL unassigned date never wins the comparison).
        if (start == null || (u.start() != null && u.start().before(start))) start = u.start();
        if (end == null || (u.end() != null && u.end().after(end))) end = u.end();
      }
      dao.reconcileRow(r, grossArea, new CboaDao.Rollup(area, start, end), user);
    }
  }

  /**
   * The 9-argument {@code MAINLINE} (CBOA body 214-490), called by 305
   * UPDATE_PRIMARY with {@code 'YN'} for the old prime and {@code 'NY'} for
   * the new one. Its "old" cursors run after 305 already flipped the flag, so
   * they usually find nothing (kept). The "changed" test is SQL three-valued:
   * an arm counts only when it is TRUE.
   */
  public void rollUpPrimeChange(long openingId, CboaDao.CboaKey row, char oldInd, char newInd, UserContext user) {
    String ff = row.forestFileId();
    String cp = row.cuttingPermitId();
    String cb = row.cutBlockId();
    String tm = row.timberMark();

    // Lines 337-349: timber mark from FTA CUT_BLOCK (last row of the loop).
    String vTm = tm;
    if (tm == null && ff != null && cp != null && cb != null) {
      vTm = last(dao.ftaTimberMarks(ff, cp, cb));
    }
    // Lines 351-362: licence / CP from FTA CUT_BLOCK.
    String vFf;
    String vCp;
    if ((ff == null || cp == null) && tm != null && cb != null) {
      String[] l = last(dao.ftaLicencePermits(tm, cb));
      vFf = l == null ? null : l[0];
      vCp = l == null ? null : l[1];
    } else {
      vFf = ff;
      vCp = cp == null ? " " : cp;
    }
    TenureValues resolved = new TenureValues(vFf, vCp, cb, vTm);

    int tenureCount = dao.countForOpening(openingId);

    // Lines 370-408: old values (areas NVL 0).
    BigDecimal oldGross = BigDecimal.ZERO;
    BigDecimal oldArea = BigDecimal.ZERO;
    Timestamp oldStart = null;
    Timestamp oldEnd = null;
    if ((oldInd == 'Y' || oldInd == 'N') && tenureCount >= 1) {
      CboaDao.Snapshot s = last(dao.rowsByIndicator(openingId, String.valueOf(oldInd), tenureCount > 1, resolved));
      if (s != null) {
        oldGross = nvl0(s.openingGrossArea());
        oldArea = nvl0(s.disturbanceGrossArea());
        oldStart = s.start();
        oldEnd = s.end();
      }
    }

    // Lines 410-429: new values (an aggregate row always comes back; SUM of nothing is NULL).
    BigDecimal newArea = BigDecimal.ZERO;
    Timestamp newStart = null;
    Timestamp newEnd = null;
    if (newInd == 'Y' || newInd == 'N') {
      CboaDao.Rollup n = dao.disturbanceOfTenure(openingId, newInd == 'Y', vFf, vCp, cb);
      newArea = n.area();
      newStart = n.start();
      newEnd = n.end();
    }

    // Lines 431-437.
    BigDecimal gross = row.openingGrossArea() == null ? oldGross : row.openingGrossArea();

    // Lines 439-478.
    boolean changed = differs(oldGross, gross) || gross == null
        || differs(oldArea, newArea) || newArea == null
        || differs(oldStart, newStart) || newStart == null
        || differs(oldEnd, newEnd) || newEnd == null;
    if (changed && tenureCount >= 1) {
      dao.updateRollup(openingId, tenureCount == 1, new TenureValues(ff, cp, cb, tm), gross,
          new CboaDao.Rollup(newArea, newStart, newEnd), user);
    }
  }

  // ---------------------------------------------------------------- helpers

  /** {@code a <> b} in SQL: TRUE only when both are non-null and differ. */
  static boolean differs(BigDecimal a, BigDecimal b) {
    return a != null && b != null && a.compareTo(b) != 0;
  }

  static boolean differs(Timestamp a, Timestamp b) {
    return a != null && b != null && !a.equals(b);
  }

  private static BigDecimal nvl0(BigDecimal v) {
    return v == null ? BigDecimal.ZERO : v;
  }

  /** The value a PL/SQL cursor FOR loop leaves behind: the last row, or null when there was none. */
  private static <T> T last(List<T> rows) {
    return rows.isEmpty() ? null : rows.get(rows.size() - 1);
  }

  /** PL/SQL {@code SELECT ... INTO}: exactly one row, else NO_DATA_FOUND / TOO_MANY_ROWS. */
  private static <T> T single(List<T> rows) {
    if (rows.isEmpty()) throw new EmptyResultDataAccessException(1);
    if (rows.size() > 1) throw new IncorrectResultSizeDataAccessException(1, rows.size());
    return rows.get(0);
  }
}
