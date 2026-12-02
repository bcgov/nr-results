package ca.bc.gov.nrs.results.api.opening.stocking.view;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * The value rules of RESULTS310, one method per legacy rule (each cites its source).
 */
public final class Ssu310Formats {

  /** {@code RESULTS_CONSTANTS.C_RESULTS_PROD_RLS_DATE} (2003-12-01). */
  static final LocalDateTime RESULTS_PROD_RLS_DATE = LocalDate.of(2003, 12, 1).atStartOfDay();

  /** {@code RESULTS_CONSTANTS.C_SPATIAL_CONVERSION_DATE} (2005-05-01). */
  static final LocalDateTime SPATIAL_CONVERSION_DATE = LocalDate.of(2005, 5, 1).atStartOfDay();

  /** {@code RESULTS_IS_SPATIAL_REQUIRED}'s NVL default for "no SP map": 0001-01-01. */
  static final LocalDateTime NO_SPATIAL = LocalDate.of(1, 1, 1).atStartOfDay();

  /** The 310 sub-layer query concatenates the first entry and LEAD 1..10: at most 11 species. */
  static final int MAX_SPECIES = 11;

  private Ssu310Formats() {}

  /** NULL as "" (bean:write of a null property). */
  static String nz(String s) {
    return s == null ? "" : s;
  }

  /**
   * A NUMBER read with {@code ResultSet.getString} (the legacy JDBC adaptors): the plain
   * decimal value without trailing zeros, "" for NULL.
   */
  static String jdbcText(BigDecimal n) {
    if (n == null) return "";
    if (n.signum() == 0) return "0";
    return n.stripTrailingZeros().toPlainString();
  }

  /**
   * One RESULTS310 species column ({@code RESULTS_310_SUB_LAYER.get_layers}): the layer's
   * species of one kind, by SPECIES_ORDER, each {@code code || '/' || TO_CHAR(min_height)}
   * (a NULL height leaves "FD/", and 0.5 is ".5" as Oracle prints it). The first entry is
   * followed by {@code ',  '} (two spaces) for preferred and {@code ', '} for acceptable,
   * every later one by {@code ', '}; only the first 11 entries are kept; then
   * {@code RTRIM(..., ', ')} strips trailing commas and spaces. No species: "".
   *
   * @param entries   {@code [code, minHeight]} pairs in SPECIES_ORDER
   * @param preferred true for the preferred column (the two-space separator)
   */
  static String speciesList(List<SpeciesEntry> entries, boolean preferred) {
    if (entries.isEmpty()) return "";
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < MAX_SPECIES; i++) {
      if (i < entries.size()) {
        SpeciesEntry e = entries.get(i);
        b.append(nz(e.code())).append('/').append(nz(OracleText.number(e.minHeight())));
      }
      if (i < MAX_SPECIES - 1) b.append(i == 0 && preferred ? ",  " : ", ");
    }
    return rtrimCommaSpace(b.toString());
  }

  /** One species of a 310 species column. */
  record SpeciesEntry(String code, BigDecimal minHeight) {}

  /** Oracle {@code RTRIM(s, ', ')}: drops trailing commas and spaces. */
  static String rtrimCommaSpace(String s) {
    int end = s.length();
    while (end > 0 && (s.charAt(end - 1) == ',' || s.charAt(end - 1) == ' ')) end--;
    return s.substring(0, end);
  }

  /** {@code hght_relative_to_comp || tree_size_unit_code} (implicit TO_CHAR; NULL || NULL is NULL). */
  static String htToComp(BigDecimal height, String unit) {
    return nz(OracleText.number(height)) + nz(unit);
  }

  /**
   * {@code RESULTS_IS_SPATIAL_REQUIRED(opening, category, approve_date, SYSDATE)}
   * (nr-mof-db {@code FUNCTIONS/V10.01493}), with Oracle's three-valued logic:
   * {@code SYSDATE > required_date AND NOT (approve_date < 2003-12-01 AND sp_date < 2005-05-01)}.
   * A NULL required date (category without a rule) is never required. With a NULL approve date
   * the NOT(...) is NULL (not required) when the SP map predates the conversion, else TRUE.
   *
   * @param now          SYSDATE
   * @param requiredDate {@code RESULTS_GET_SPATIAL_RQRD_DATE(category, 'OPENING')}
   * @param approveDate  OPENING.APPROVE_DATE
   * @param spSpatialDate {@code RESULTS_GET_SP_SPATIAL_DATE(opening)} (null: none)
   */
  static boolean spatialRequired(LocalDateTime now, LocalDateTime requiredDate, LocalDateTime approveDate,
      LocalDateTime spSpatialDate) {
    if (requiredDate == null || !now.isAfter(requiredDate)) return false;
    LocalDateTime sp = spSpatialDate == null ? NO_SPATIAL : spSpatialDate;
    boolean spBeforeConversion = sp.isBefore(SPATIAL_CONVERSION_DATE);
    if (approveDate == null) {
      // NULL AND x: NULL when x is TRUE (NOT NULL -> NULL -> not required), FALSE when x is FALSE.
      return !spBeforeConversion;
    }
    return !(approveDate.isBefore(RESULTS_PROD_RLS_DATE) && spBeforeConversion);
  }

  /**
   * {@code Results310StockingStdsForm.milestoneDatesAcceptable} (inverted): an FG milestone's
   * {@code due_late_date} as RESULTS325 formats it ({@code YYYY-MM}) parsed with
   * {@code SimpleDateFormat("yyyy-MM")} (the first of the month at midnight) and
   * {@code today.after(it)}. A blank or unparsable date is ignored (legacy caught the
   * ParseException).
   */
  static boolean dueLatePassed(LocalDateTime now, String dueLateYearMonth) {
    if (dueLateYearMonth == null || dueLateYearMonth.isBlank()) return false;
    try {
      return now.isAfter(YearMonth.parse(dueLateYearMonth.trim()).atDay(1).atStartOfDay());
    } catch (DateTimeParseException e) {
      return false;
    }
  }

  /**
   * The 310 cursor's {@code opening_amendment_number}: for an AMD or SUB opening
   * {@code DECODE(max-1, 0, NULL)} has no default, so it is always NULL; otherwise
   * MAX(OPENING_AMENDMENT_HISTORY.opening_amendment_number) (plsql-catalog RESULTS_310 get).
   */
  static String amendmentNumber(String openingStatusCode, Long maxAmendmentNumber) {
    if ("AMD".equals(openingStatusCode) || "SUB".equals(openingStatusCode)) return "";
    return maxAmendmentNumber == null ? "" : Long.toString(maxAmendmentNumber);
  }
}
