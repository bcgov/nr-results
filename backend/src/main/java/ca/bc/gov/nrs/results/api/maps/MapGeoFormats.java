package ca.bc.gov.nrs.results.api.maps;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/** Value rules of the map screens, one method per legacy rule (docs/legacy/screens.md "O335 / O336 / O337 / O342"). */
public final class MapGeoFormats {

  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
  private static final DateTimeFormatter DAY_TIME_24H = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

  private MapGeoFormats() {}

  /** {@code SIL_DATE_CONVERSION.CONVERT_TO_CHAR(d, 'YYYY-MM-DD HH24:MI:SS')}. */
  static String dateTime(LocalDateTime d) {
    return d == null ? "" : d.format(DAY_TIME_24H);
  }

  /** {@code SIL_DATE_CONVERSION.CONVERT_TO_CHAR(d, NULL)} = {@code TO_CHAR(d, 'YYYY-MM-DD')}. */
  static String day(LocalDateTime d) {
    return d == null ? "" : d.format(DAY);
  }

  /**
   * {@code Results335SpmapAction.totalNar}: the net areas that are not blank summed as doubles,
   * rounded to one decimal ({@code Math.round(x * 10) / 10}) and printed with
   * {@code String.valueOf(double)} (so "12.0", not "12"). Legacy computed it only when the SU list
   * was not empty ("" otherwise) and printed "Number Format Exception" for an unparsable area,
   * which a NUMBER column cannot produce.
   */
  static String totalNar(List<String> netAreas) {
    if (netAreas.isEmpty()) return "";
    double total = 0;
    for (String a : netAreas) {
      if (a != null && !a.isEmpty()) total += Double.parseDouble(a);
    }
    total = total * 10;
    total = Math.round(total);
    total = total / 10;
    return String.valueOf(total);
  }

  /**
   * The 336 {@code ?landStatusDate=}: {@code YYYY-MM-DD} (anything after the first 10 characters is
   * ignored, as the 321 packages' {@code SUBSTR(p, 1, 10)}). Blank = the current forest cover.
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
}
