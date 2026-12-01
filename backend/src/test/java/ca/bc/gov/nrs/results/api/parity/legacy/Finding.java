package ca.bc.gov.nrs.results.api.parity.legacy;

/**
 * One difference between legacy and new, for one screen (or write scenario) and one case (an opening, a
 * search criterion, ...).
 *
 * @param screen   screen or scenario id ({@code 315}, {@code TOMBSTONE}, {@code W305-prime})
 * @param subject  the case, e.g. {@code opening 1234}
 * @param location where: an OUT parameter / field ({@code P_NAR_AREA}), a cursor cell
 *                 ({@code P_RESULTS[atuId=5].silvBaseCode}), a table row ({@code OPENING[OPENING_ID=1].STATUS})
 * @param kind     what kind of difference
 * @param legacy   the legacy value (or description)
 * @param modern   the new value (or description)
 * @param register register id when the difference is expected (allow-list), else null
 * @param note     free text (allow-list note, mapping hint, exception text)
 */
public record Finding(
    String screen,
    String subject,
    String location,
    Kind kind,
    String legacy,
    String modern,
    String register,
    String note) {

  public enum Kind {
    /** Values differ. */
    VALUE(Severity.FAIL),
    /** A legacy row has no new counterpart. */
    MISSING_ROW(Severity.FAIL),
    /** A new row has no legacy counterpart. */
    EXTRA_ROW(Severity.FAIL),
    /** Legacy returned an error, new did not (or the reverse), or the error keys differ. */
    ERROR(Severity.FAIL),
    /** A call failed with an exception (SQL error, framework error). */
    EXCEPTION(Severity.FAIL),
    /** Same rows, different order (legacy had no reliable order in places: reported apart). */
    ORDER(Severity.ORDER),
    /** Same value once normalised (date / number / Y-N / blank formatting). */
    FORMAT(Severity.INFO),
    /** A legacy output with no mapped new field. */
    UNMAPPED_LEGACY(Severity.INFO),
    /** A new field with no mapped legacy output. */
    UNMAPPED_MODERN(Severity.INFO),
    /** The case could not be compared (no data, refused by the safety check, ...). */
    SKIPPED(Severity.INFO);

    public final Severity severity;

    Kind(Severity severity) {
      this.severity = severity;
    }
  }

  public enum Severity { FAIL, ORDER, INFO }

  public Finding {
    legacy = legacy == null ? "" : legacy;
    modern = modern == null ? "" : modern;
  }

  public static Finding of(String screen, String subject, String location, Kind kind, Object legacy,
      Object modern) {
    return new Finding(screen, subject, location, kind, ParityValues.text(legacy), ParityValues.text(modern),
        null, null);
  }

  public Finding withNote(String n) {
    return new Finding(screen, subject, location, kind, legacy, modern, register, n);
  }

  public Finding expected(String registerId, String n) {
    return new Finding(screen, subject, location, kind, legacy, modern, registerId, n);
  }

  public boolean isExpected() {
    return register != null;
  }

  /** An unexpected failure (counts against parity). */
  public boolean isUnexpectedFailure() {
    return !isExpected() && kind.severity == Severity.FAIL;
  }
}
