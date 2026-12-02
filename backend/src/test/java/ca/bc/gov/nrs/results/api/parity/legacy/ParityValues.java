package ca.bc.gov.nrs.results.api.parity.legacy;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Value normalisation for legacy-vs-new comparisons.
 *
 * <p>Legacy procs returned display strings ({@code TO_CHAR(x,'fm9999990.0999')}, {@code 'Yes'/'No'},
 * {@code CONVERT_TO_CHAR} dates, JDBC {@code getString} of a DATE: {@code 2020-01-01 00:00:00.0}); the new
 * services return the same strings in most places, but sometimes numbers, booleans or ISO dates. A
 * comparison has three outcomes: {@link Outcome#EQUAL} (identical, or null vs blank), {@link Outcome#FORMAT}
 * (same value once dates, numbers, Y/N and blanks are normalised: reported apart, not a failure), and
 * {@link Outcome#DIFFERENT}.
 */
public final class ParityValues {

  public enum Outcome { EQUAL, FORMAT, DIFFERENT }

  private static final Pattern NUMBER = Pattern.compile("[-+]?(\\d{1,3}(,\\d{3})+|\\d+)?(\\.\\d*)?");
  private static final Pattern SPACES = Pattern.compile("\\s+");

  private static final List<DateTimeFormatter> DATE_TIMES = List.of(
      isoish(' '),
      isoish('T'),
      fmt("yyyy-MM-dd hh:mm:ss a"),
      fmt("yyyy-MM-dd hh:mm a"),
      fmt("yyyy/MM/dd HH:mm:ss"),
      fmt("dd-MMM-yy HH:mm:ss"));
  private static final List<DateTimeFormatter> DATES = List.of(
      fmt("yyyy-MM-dd"), fmt("yyyy/MM/dd"), fmt("dd-MMM-yyyy"), fmt("dd-MMM-yy"), fmt("yyyyMMdd"));

  private ParityValues() {}

  /** {@code yyyy-MM-dd<sep>HH:mm[:ss[.fraction]]} (JDBC getString, Timestamp, ISO). */
  private static DateTimeFormatter isoish(char sep) {
    return new DateTimeFormatterBuilder().appendPattern("yyyy-MM-dd").appendLiteral(sep).appendPattern("HH:mm")
        .optionalStart().appendPattern(":ss")
        .optionalStart().appendFraction(java.time.temporal.ChronoField.NANO_OF_SECOND, 0, 9, true).optionalEnd()
        .optionalEnd().toFormatter(Locale.ENGLISH);
  }

  private static DateTimeFormatter fmt(String pattern) {
    return new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern)
        .toFormatter(Locale.ENGLISH);
  }

  /** Text of any value as JDBC / Jackson would give it; null stays null. */
  public static String text(Object v) {
    if (v == null) return null;
    if (v instanceof BigDecimal b) return b.toPlainString();
    if (v instanceof Timestamp t) return t.toLocalDateTime().toString().replace('T', ' ');
    if (v instanceof java.sql.Date d) return d.toLocalDate().toString();
    return v.toString();
  }

  /** Compares a legacy value with a new one. */
  public static Outcome compare(Object legacy, Object modern) {
    String l = text(legacy);
    String m = text(modern);
    if (isBlank(l) && isBlank(m)) return Outcome.EQUAL;
    if (l != null && l.equals(m)) return Outcome.EQUAL;
    return canonical(l).equals(canonical(m)) ? Outcome.FORMAT : Outcome.DIFFERENT;
  }

  static boolean isBlank(String s) {
    return s == null || s.isBlank();
  }

  /**
   * Canonical form: trimmed, inner whitespace collapsed; blank → ""; Y/Yes/true → "Y", N/No/false → "N";
   * numbers → plain decimal without trailing zeros or thousands separators; dates → {@code yyyy-MM-dd}, with
   * {@code  HH:mm:ss} only when the time is not midnight.
   */
  public static String canonical(Object value) {
    String s = text(value);
    if (s == null) return "";
    s = SPACES.matcher(s.strip()).replaceAll(" ");
    if (s.isEmpty()) return "";
    switch (s.toUpperCase(Locale.ROOT)) {
      case "Y", "YES", "TRUE" -> {
        return "Y";
      }
      case "N", "NO", "FALSE" -> {
        return "N";
      }
      default -> {
        // fall through to number / date
      }
    }
    String number = number(s);
    if (number != null) return number;
    String date = date(s);
    return date != null ? date : s;
  }

  static String number(String s) {
    if (s.isEmpty() || s.equals(".") || s.equals("-") || s.equals("+") || !NUMBER.matcher(s).matches()) {
      return null;
    }
    try {
      BigDecimal b = new BigDecimal(s.replace(",", "").replace("+", ""));
      b = b.stripTrailingZeros();
      if (b.signum() == 0) return "0";
      return b.toPlainString();
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static String date(String s) {
    for (DateTimeFormatter f : DATE_TIMES) {
      LocalDateTime t = tryParse(s, f, true);
      if (t != null) {
        return t.toLocalTime().equals(LocalTime.MIDNIGHT)
            ? t.toLocalDate().toString()
            : t.toLocalDate() + " " + t.toLocalTime().withNano(0).format(DateTimeFormatter.ISO_LOCAL_TIME);
      }
    }
    for (DateTimeFormatter f : DATES) {
      LocalDateTime t = tryParse(s, f, false);
      if (t != null) return t.toLocalDate().toString();
    }
    return null;
  }

  private static LocalDateTime tryParse(String s, DateTimeFormatter f, boolean withTime) {
    try {
      TemporalAccessor a = f.parse(s);
      LocalDate d = LocalDate.from(a);
      return withTime ? LocalDateTime.of(d, LocalTime.from(a)) : d.atStartOfDay();
    } catch (java.time.DateTimeException e) {
      return null;
    }
  }
}
