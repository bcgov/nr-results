package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Set;

/**
 * Value rules shared by the forest cover view screens (RESULTS320 / 321 / 329), one method per
 * legacy rule. Spec: docs/legacy/plsql-catalog.md §2.7 "Forest cover".
 */
public final class Fc321Formats {

  /** Statuses in which 320 New / Delete Forest Cover are disabled (Results320ForestCovSummForm RESULTS-128). */
  static final Set<String> NO_FC_CHANGE_STATUSES = Set.of("AMG", "AMD", "DFT", "SUB");

  /** Statuses in which the 321 Edit link is disabled (Results321OpenForestCovForm.getSaveFCEnabled). */
  static final Set<String> NO_FC_EDIT_STATUSES = Set.of("AMG", "RET");

  private Fc321Formats() {}

  /** NULL as "" (bean:write of a null property). */
  static String nz(String s) {
    return s == null ? "" : s;
  }

  /**
   * A NUMBER read with {@code ResultSet.getString} by the legacy JDBC adaptors: the plain decimal
   * value without trailing zeros, "" for NULL (same reading as RESULTS310's {@code jdbcText}).
   */
  static String jdbcText(BigDecimal n) {
    if (n == null) return "";
    if (n.signum() == 0) return "0";
    return n.stripTrailingZeros().toPlainString();
  }

  /**
   * {@code P_OPENING_LAND_STATUS_DATE} as the 321 packages read it:
   * {@code TO_DATE(SUBSTR(p, 1, 10), 'YYYY-MM-DD')}. Blank is "the current forest cover" (null).
   * Anything that is not a date raised ORA-01858/01861 in legacy (a system error); here it is
   * an {@link IllegalArgumentException} (400).
   */
  static LocalDate landStatusDay(String p) {
    if (p == null || p.isBlank()) return null;
    String s = p.length() > 10 ? p.substring(0, 10) : p;
    try {
      return LocalDate.parse(s);
    } catch (DateTimeParseException e) {
      throw new IllegalArgumentException("landStatusDate must be YYYY-MM-DD");
    }
  }

  /** {@code l_opening_next_day := l_date + 1 - 1/86400}: the last second of the day. */
  static LocalDateTime endOfDay(LocalDate day) {
    return day.plusDays(1).atStartOfDay().minusSeconds(1);
  }

  /** {@code 'Y'} / {@code 'N'} to boolean, as legacy {@code equalsIgnoreCase("Y")}. */
  static boolean yes(String s) {
    return "Y".equalsIgnoreCase(s);
  }
}
