package ca.bc.gov.nrs.results.api.xml.opening;

import java.sql.SQLException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.dao.RecoverableDataAccessException;

/**
 * How the legacy PL/SQL handlers turned an exception into message text (docs/legacy/esf-submissions.md §5 "Fatal vs
 * warning", §9 C.10): {@code WHEN OTHERS} wrote {@code 'An '||SQLCODE||[', ' | ',']||SQLERRM||' error has occurred
 * in <routine> ...'}, {@code NO_DATA_FOUND} / {@code TOO_MANY_ROWS} / {@code DUP_VAL_ON_INDEX} their own texts. The
 * opening is then rejected (non-recoverable), not retried.
 *
 * <p>Connection-level failures were not inside a PL/SQL handler in legacy (they surfaced to JDBC, recoverable: the
 * whole file was retried), so {@link #recoverable} ones are rethrown by the callers instead.
 */
final class XmlOpeningFailures {

  private XmlOpeningFailures() {}

  /** A failure legacy could not have caught inside the PL/SQL: lost connection, lock timeout, deadlock. */
  static boolean recoverable(RuntimeException e) {
    return e instanceof TransientDataAccessException || e instanceof RecoverableDataAccessException
        || e instanceof DataAccessResourceFailureException;
  }

  /** {@code SQLCODE}: the negative Oracle error number, or 1 for a user-defined exception (no ORA code). */
  static String sqlCode(RuntimeException e) {
    SQLException s = sql(e);
    if (s != null && s.getErrorCode() != 0) return Integer.toString(-s.getErrorCode());
    return "1";
  }

  /** {@code SQLERRM}: the Oracle message ({@code ORA-nnnnn: ...}), else the exception's message. */
  static String sqlErrm(RuntimeException e) {
    SQLException s = sql(e);
    String m = s != null ? s.getMessage() : e.getMessage();
    if (m == null) m = e.getClass().getSimpleName();
    m = m.strip();
    // Oracle's message ends with a newline; SQLERRM never carries the JDBC statement text.
    int nl = m.indexOf('\n');
    return nl < 0 ? m : m.substring(0, nl).strip();
  }

  /** {@code 'An '||SQLCODE||sep||SQLERRM||' error has occurred in '||where}. */
  static String others(RuntimeException e, String separator, String where) {
    return "An " + sqlCode(e) + separator + sqlErrm(e) + " error has occurred in " + where;
  }

  /**
   * The four handlers of a RESULTS_PROCESS_XML procedure (e.g. PX:2200-2218 for PROCESS_OPENING), with
   * {@code l_table_name} at the time of the failure.
   */
  static String processHandler(RuntimeException e, String table, String routine) {
    String t = table == null ? "" : table.trim();
    if (e instanceof EmptyResultDataAccessException) {
      return "No Records Found on table " + t + " in " + routine + " package/procedure";
    }
    if (e instanceof IncorrectResultSizeDataAccessException) {
      return "Multiple records were found in table " + t + " when expecting an exact fetch by " + routine
          + " package/procedure.";
    }
    if (e instanceof DuplicateKeyException) {
      return "A duplicate key has been detected on table " + t + " in " + routine + " package/procedure";
    }
    return others(e, ", ", routine + " package/procedure");
  }

  /** {@code modified_record}: {@code 'The record in table '||TRIM(l_table_name)||' has been previously modified by another user.'}. */
  static String modified(String table) {
    return "The record in table " + table.trim() + " has been previously modified by another user.";
  }

  private static SQLException sql(Throwable e) {
    Throwable t = e;
    while (t != null) {
      if (t instanceof SQLException s) return s;
      if (t instanceof DataAccessException d && d.getRootCause() instanceof SQLException s) return s;
      t = t.getCause();
    }
    return null;
  }
}
