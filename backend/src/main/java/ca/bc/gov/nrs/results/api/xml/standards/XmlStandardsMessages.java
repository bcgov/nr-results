package ca.bc.gov.nrs.results.api.xml.standards;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;

/**
 * The legacy message forms of the standards area (docs/legacy/esf-submissions.md §3.5, §6 "Common mechanics",
 * §7 D.0, §9 C.10) and the Oracle text conversions their suffixes used.
 */
final class XmlStandardsMessages {

  static final String VALIDATE_STANDARDS = "RESULTS_OPENING_VALIDATION.VALIDATE_STANDARDS";
  static final String PROCESS_STANDARDS = "RESULTS_PROCESS_XML.PROCESS_STANDARDS";
  static final String PROCESS_MILESTONE = "RESULTS_PROCESS_XML.PROCESS_MILESTONE";

  private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("uuuu-MM-dd");

  private XmlStandardsMessages() {}

  /** {@code insert_xml_errors2(n, suffix)} / {@code add_error(n, suffix)}: RESULTS_VAL_XML_SUBS_TEMP. */
  static XmlMessage val(int number, String suffix) {
    return XmlMessage.number(XmlMessage.Kind.VALIDATION, number, suffix);
  }

  /** {@code insert_xml_errors2(0, NULL, text)}: the literal text. */
  static XmlMessage valLiteral(String text) {
    return XmlMessage.literal(XmlMessage.Kind.VALIDATION, text);
  }

  /** {@code insert_xml_pro_errors(n, suffix)}: RESULTS_PRO_XML_SUBS_TEMP. */
  static XmlMessage pro(int number, String suffix) {
    return XmlMessage.number(XmlMessage.Kind.PROCESSING, number, suffix);
  }

  /** {@code insert_xml_errors(text)}: raw text in RESULTS_PRO_XML_SUBS_TEMP. */
  static XmlMessage proLiteral(String text) {
    return XmlMessage.literal(XmlMessage.Kind.PROCESSING, text);
  }

  /** {@code RESULTS_XML_SUBMISSION.insert_errors(key)} (no package name). */
  static XmlMessage proKey(String key) {
    return XmlMessage.key(XmlMessage.Kind.PROCESSING, key, null);
  }

  /** Implicit {@code TO_CHAR(number)}; NULL concatenates as ''. */
  static String num(BigDecimal n) {
    return n == null ? "" : OracleText.number(n);
  }

  static String num(Long n) {
    return n == null ? "" : n.toString();
  }

  static String num(Integer n) {
    return n == null ? "" : n.toString();
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }

  /** {@code TO_CHAR(d, 'YYYY-MM-DD')}; NULL is ''. */
  static String ymd(LocalDate d) {
    return d == null ? "" : d.format(YMD);
  }

  // ── exceptions as the legacy WHEN OTHERS handlers wrote them ────────

  /**
   * True for a failure legacy's PL/SQL could never have caught (lost connection, timeouts): it stays an
   * infrastructure error (whole file retried) instead of an opening message.
   */
  static boolean infrastructure(RuntimeException ex) {
    return ex instanceof TransientDataAccessException || ex instanceof DataAccessResourceFailureException;
  }

  /** True for what a PL/SQL {@code WHEN OTHERS} turned into an error row. */
  static boolean handled(RuntimeException ex) {
    if (infrastructure(ex)) return false;
    return ex instanceof DataAccessException || ex instanceof BusinessRuleException
        || ex instanceof XmlStandardsModifiedException;
  }

  /** {@code SQLCODE}: the negative ORA number (or -20000-style user error), -1 when unknown. */
  static int sqlCode(RuntimeException ex) {
    SQLException sql = sqlException(ex);
    return sql == null || sql.getErrorCode() == 0 ? -1 : -sql.getErrorCode();
  }

  /** {@code SQLERRM}: the first line of the Oracle message. */
  static String sqlErrm(RuntimeException ex) {
    SQLException sql = sqlException(ex);
    String m = sql != null ? sql.getMessage() : ex.getMessage();
    if (m == null) return "";
    int nl = m.indexOf('\n');
    return (nl < 0 ? m : m.substring(0, nl)).trim();
  }

  private static SQLException sqlException(Throwable ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof SQLException s) return s;
    }
    return null;
  }

  /** A keyed write that matched no row (ours, or a shared port's {@code record.modified} rule exception). */
  static boolean modified(RuntimeException ex) {
    return ex instanceof XmlStandardsModifiedException || ex instanceof BusinessRuleException;
  }

  /** The table named by a keyed {@code record.modified:PKG,PROC,TABLE} violation, else the fallback. */
  static String modifiedTable(RuntimeException ex, String fallback) {
    if (ex instanceof XmlStandardsModifiedException m) return m.table();
    if (ex instanceof BusinessRuleException b && !b.getViolations().isEmpty()) {
      RuleViolation v = b.getViolations().get(0);
      if (v.args().size() >= 3) return v.args().get(2);
    }
    return fallback;
  }

  /**
   * The temp tables' VARCHAR2(n BYTE) columns as an implicit validation (§6 "Common mechanics": a column overflow
   * fell into WHEN OTHERS). Returns the ORA-12899 text, or null when the value fits.
   */
  static String tooLarge(String table, String column, String value, int maxBytes) {
    if (value == null) return null;
    int bytes = value.getBytes(StandardCharsets.UTF_8).length;
    if (bytes <= maxBytes) return null;
    return "ORA-12899: value too large for column \"THE\".\"" + table + "\".\"" + column + "\" (actual: " + bytes
        + ", maximum: " + maxBytes + ")";
  }
}
