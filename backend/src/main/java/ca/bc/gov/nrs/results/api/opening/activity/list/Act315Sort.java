package ca.bc.gov.nrs.results.api.opening.activity.list;

import java.util.Comparator;
import java.util.List;

/**
 * The RESULTS315 "Sort Order" select. Legacy never produced a defined order:
 * <ul>
 *   <li>{@code RESULTS_315_ACTIVITIES.get} ends with {@code ORDER BY v_sort_order}, a PL/SQL string, i.e. a
 *       constant (body 58-62, 98), and its {@code p_sort_order <> ''} test is always unknown;</li>
 *   <li>Sort (DISTURBANCE_DATE) then sorted in Java by start date with a comparator that returns 0 whenever a
 *       date is null and compares {@code o1}'s results indicator with itself
 *       ({@code Results315ActivitiesAction.java} handleSort), then reversed the list.</li>
 * </ul>
 * Ruling (deterministic, following the labels and the documented intent, docs/legacy/screens.md A315): see each
 * constant. Ties end on the ATU id. Empty dates sort last.
 */
public enum Act315Sort {

  /**
   * "COMPLETION DATE OF COMPLETED ACTIVITIES" (default, legacy GET): completed rows ({@code RESULTS_IND = 'Y'})
   * by completion date, latest first; then the other rows by planned date, earliest first.
   */
  COMPLETION_DATE(
      Comparator.<Act315Row, Integer>comparing(r -> "Y".equals(r.resultsInd()) ? 0 : 1)
          .thenComparing((a, b) -> "Y".equals(a.resultsInd())
              ? desc(a.completionDate(), b.completionDate())
              : asc(a.plannedDate(), b.plannedDate()))
          .thenComparingLong(Act315Row::activityTreatmentUnitId)),

  /** "DISTURBANCE START DATE" (legacy Sort): start date latest first, then results (Y) before planned. */
  DISTURBANCE_DATE(
      ((Comparator<Act315Row>) (a, b) -> desc(a.atuStartDate(), b.atuStartDate()))
          .thenComparing(r -> "Y".equals(r.resultsInd()) ? 0 : 1)
          .thenComparingLong(Act315Row::activityTreatmentUnitId));

  private final Comparator<Act315Row> order;

  Act315Sort(Comparator<Act315Row> order) {
    this.order = order;
  }

  /** The rows in this order. */
  public List<Act315Row> sort(List<Act315Row> rows) {
    return rows.stream().sorted(order).toList();
  }

  /** {@code null} or blank is the default (legacy GET); anything else must be a constant name. */
  public static Act315Sort of(String value) {
    return value == null || value.isBlank() ? COMPLETION_DATE : valueOf(value.trim());
  }

  /** YYYY-MM-DD texts compare as dates; empty last. */
  static int desc(String a, String b) {
    boolean ea = a == null || a.isEmpty();
    boolean eb = b == null || b.isEmpty();
    if (ea || eb) return Boolean.compare(ea, eb);
    return b.compareTo(a);
  }

  static int asc(String a, String b) {
    boolean ea = a == null || a.isEmpty();
    boolean eb = b == null || b.isEmpty();
    if (ea || eb) return Boolean.compare(ea, eb);
    return a.compareTo(b);
  }
}
