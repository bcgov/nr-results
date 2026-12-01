package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import java.time.LocalDate;

/**
 * The date rules of {@code RESULTS_531_TRMT_REG_ACT} (V9.00840): the {@code c_disturb} disturbance dates, the
 * activation base date and the planned date {@code ADD_MONTHS(base, offset * 12)}.
 */
final class Trt531Dates {

  private Trt531Dates() {}

  /**
   * {@code c_disturb} as {@code get} / {@code copy} used it (body 8-23, 50-57, 210-217): the end date is the
   * completion date of the DN activity with the latest completion (NULLs last); the start date is that activity's
   * start date when the end date is not null, else MAX(start date) over all DN activities.
   */
  record Disturbance(LocalDate start, LocalDate end) {
    static final Disturbance NONE = new Disturbance(null, null);

    static Disturbance of(LocalDate latestCompletion, LocalDate startOfLatest, LocalDate maxStart) {
      return latestCompletion != null ? new Disturbance(startOfLatest, latestCompletion)
          : new Disturbance(maxStart, null);
    }
  }

  /** The base: override if given, else disturbance end if not null, else disturbance start (may be null). */
  static LocalDate base(LocalDate override, Disturbance d) {
    if (override != null) return override;
    if (d.end() != null) return d.end();
    return d.start();
  }

  /** {@code ADD_MONTHS(base, offset * 12)}; NULL base gives NULL. */
  static LocalDate planned(LocalDate base, Integer offsetYears) {
    if (base == null || offsetYears == null) return null;
    return addMonths(base, offsetYears * 12L);
  }

  /**
   * Oracle {@code ADD_MONTHS}: when the date is the last day of its month (or the target month is shorter), the
   * result is the last day of the target month; otherwise the same day. So 2023-02-28 + 12 months is 2024-02-29.
   */
  static LocalDate addMonths(LocalDate d, long months) {
    LocalDate shifted = d.plusMonths(months); // clamps to the target month's last day
    if (d.getDayOfMonth() == d.lengthOfMonth()) return shifted.withDayOfMonth(shifted.lengthOfMonth());
    return shifted;
  }
}
