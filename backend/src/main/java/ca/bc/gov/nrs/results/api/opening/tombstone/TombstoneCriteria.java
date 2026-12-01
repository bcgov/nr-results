package ca.bc.gov.nrs.results.api.opening.tombstone;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;

/**
 * The criteria half of {@code RESULTS_TOMBSTONE.GET}
 * ({@code nr-mof-db PACKAGE_BODIES/V9.00897__RESULTS_TOMBSTONE.sql} lines 477-744), ported
 * statement by statement: which criteria were entered, the old-vs-new
 * comparison per criterion group, the minimum-criteria exception and the
 * org-unit rule. The result says which columns the dynamic WHERE filters on
 * ({@link TombstoneDao#build}).
 *
 * <p>Legacy semantics kept on purpose:
 * <ul>
 *   <li>A group whose NEW values all equal the OLD ({@code NVL(x,'X')}) ones is
 *       ignored. So after a search, changing one field of a group searches by
 *       the whole group plus the fields of the other groups that hold values.</li>
 *   <li>When nothing changed but a minimum criterion is present, every NEW
 *       value is used as typed (no LPAD), which in practice re-runs the
 *       search ("Go" twice).</li>
 *   <li>The licence group is licence + CP + cut block, and its "unchanged"
 *       branch also clears the cut block the timber-mark group kept.</li>
 *   <li>A value of {@code 'X'} compares equal to an empty one ({@code NVL}).</li>
 *   <li>Org unit: used only when it differs from the current one; NULL vs
 *       anything is "different" (SQL {@code =} with a NULL).</li>
 *   <li>An opening id replaces the whole WHERE clause (plus prime licence)
 *       and turns the client search off.</li>
 * </ul>
 */
public final class TombstoneCriteria {

  /** {@code minimum_criteria} exception text (P_ERROR_MESSAGE 'results.web.tombstone.minimum.criteria:;'). */
  public static final String MINIMUM_CRITERIA = "results.web.tombstone.minimum.criteria";

  private TombstoneCriteria() {}

  /**
   * The resolved search ({@code l_*} variables after line 744). Null means
   * "not a criterion".
   *
   * @param clientSearch {@code l_client_search}: licensee opening id + client + location
   *                     search, which joins the 'A' file client
   */
  public record Resolved(
      Long openingId,
      String openingNumber1,
      String openingNumber2,
      String openingNumber3,
      String openingNumber4,
      String licenseeOpeningId,
      String clientNumber,
      String clientLocnCode,
      String timberMark,
      String cutBlockId,
      String forestFileId,
      String cuttingPermitId,
      Long adminDistrictNo,
      boolean clientSearch) {}

  /**
   * Ports the criteria logic of GET.
   *
   * @param n the NEW (typed) keys, already formatted as the form's forceFormats left them
   * @param o the OLD keys: the tombstone currently shown ({@link TombstoneKeys#EMPTY} on a fresh screen)
   * @throws BusinessRuleException {@code results.web.tombstone.minimum.criteria} as GET raised it
   */
  public static Resolved resolve(TombstoneKeys n, TombstoneKeys o) {
    // Lines 487-518: was a minimum criterion entered (first match)?
    boolean entered = has(n.openingId())
        || (has(n.openingNumber1()) && has(n.openingNumber2()) && has(n.openingNumber3()) && has(n.openingNumber4()))
        || (has(n.licenseeOpeningId()) && has(n.clientNumber()) && has(n.clientLocnCode()))
        || (has(n.timberMark()) && has(n.cutBlockId()))
        || (has(n.forestFileId()) && has(n.cutBlockId()))
        || (has(n.forestFileId()) && has(n.cuttingPermitId()));

    boolean exist = false;
    boolean clientSearch = false;
    String openingId = null;
    String on1 = null;
    String on2 = null;
    String on3 = null;
    String on4 = null;
    String licensee = null;
    String client = null;
    String locn = null;
    String timberMark = null;
    String cutBlock = null;
    String licence = null;
    String cp = null;

    // Lines 524-535: opening id.
    if (!nvlEq(n.openingId(), o.openingId()) && has(n.openingId())) {
      exist = true;
      openingId = n.openingId();
    }

    // Lines 538-573: the four opening-number parts.
    if (nvlEq(n.openingNumber1(), o.openingNumber1()) && nvlEq(n.openingNumber2(), o.openingNumber2())
        && nvlEq(n.openingNumber3(), o.openingNumber3()) && nvlEq(n.openingNumber4(), o.openingNumber4())) {
      // unchanged: ignored
    } else if (has(n.openingNumber1()) && has(n.openingNumber2()) && has(n.openingNumber3())
        && has(n.openingNumber4())) {
      exist = true;
      on1 = lpad(n.openingNumber1(), 4, ' ');
      on2 = lpad(n.openingNumber2(), 3, '0');
      on3 = n.openingNumber3();
      on4 = lpad(n.openingNumber4(), 4, ' ');
    } else {
      if (has(n.openingNumber1())) on1 = lpad(n.openingNumber1(), 4, ' ');
      if (has(n.openingNumber2())) on2 = lpad(n.openingNumber2(), 3, '0');
      if (has(n.openingNumber3())) on3 = n.openingNumber3();
      if (has(n.openingNumber4())) on4 = lpad(n.openingNumber4(), 4, ' ');
    }

    // Lines 578-606: licensee opening id + client + location (the client search).
    if (nvlEq(n.licenseeOpeningId(), o.licenseeOpeningId()) && nvlEq(n.clientNumber(), o.clientNumber())
        && nvlEq(n.clientLocnCode(), o.clientLocnCode())) {
      // unchanged: ignored
    } else if (has(n.licenseeOpeningId()) && has(n.clientNumber()) && has(n.clientLocnCode())) {
      exist = true;
      clientSearch = true;
      licensee = n.licenseeOpeningId();
      client = n.clientNumber();
      locn = n.clientLocnCode();
    } else {
      if (has(n.licenseeOpeningId())) licensee = n.licenseeOpeningId();
      if (has(n.clientNumber())) client = n.clientNumber();
      if (has(n.clientLocnCode())) locn = n.clientLocnCode();
    }

    // Lines 609-628: timber mark + cut block.
    if (nvlEq(n.timberMark(), o.timberMark()) && nvlEq(n.cutBlockId(), o.cutBlockId())) {
      timberMark = null;
      cutBlock = null;
    } else if (has(n.timberMark()) && has(n.cutBlockId())) {
      exist = true;
      timberMark = n.timberMark();
      cutBlock = n.cutBlockId();
    } else {
      if (has(n.timberMark())) timberMark = n.timberMark();
      if (has(n.cutBlockId())) cutBlock = n.cutBlockId();
    }

    // Lines 631-658: licence + CP + cut block.
    if (nvlEq(n.forestFileId(), o.forestFileId()) && nvlEq(n.cuttingPermitId(), o.cuttingPermitId())
        && nvlEq(n.cutBlockId(), o.cutBlockId())) {
      licence = null;
      cp = null;
      cutBlock = null;
    } else if (has(n.forestFileId()) && has(n.cuttingPermitId()) && has(n.cutBlockId())) {
      exist = true;
      licence = n.forestFileId();
      cp = n.cuttingPermitId();
      cutBlock = n.cutBlockId();
    } else {
      if (has(n.forestFileId())) licence = n.forestFileId();
      if (has(n.cuttingPermitId())) cp = n.cuttingPermitId();
      if (has(n.cutBlockId())) cutBlock = n.cutBlockId();
    }

    // Lines 662-678: nothing changed but criteria entered -> every NEW value as typed.
    if (!exist && entered) {
      openingId = v(n.openingId());
      on1 = v(n.openingNumber1());
      on2 = v(n.openingNumber2());
      on3 = v(n.openingNumber3());
      on4 = v(n.openingNumber4());
      licensee = v(n.licenseeOpeningId());
      client = v(n.clientNumber());
      locn = v(n.clientLocnCode());
      timberMark = v(n.timberMark());
      cutBlock = v(n.cutBlockId());
      licence = v(n.forestFileId());
      cp = v(n.cuttingPermitId());
    } else if (!exist) {
      throw new BusinessRuleException(RuleViolation.error(MINIMUM_CRITERIA));
    }

    // Lines 681-686: org unit, SQL '=' (a NULL on either side is "different").
    String district = has(o.orgUnitNo()) && has(n.orgUnitNo()) && o.orgUnitNo().equals(n.orgUnitNo())
        ? null : v(n.orgUnitNo());

    Long openingIdNo = toNumber(openingId, "Opening Id");
    // Lines 740-744: an opening id overrides the WHERE clause and the client search.
    if (openingIdNo != null) clientSearch = false;

    return new Resolved(openingIdNo, on1, on2, on3, on4, licensee, client, locn, timberMark, cutBlock, licence, cp,
        toNumber(district, "Org Unit"), clientSearch);
  }

  /**
   * {@code GET_NRF_REASON} (lines 61-275): for each criterion that is set, in
   * this order, its label when nothing in RESULTS matches it; comma+space
   * separated. Null when every criterion exists on its own.
   */
  public static String nrfReason(Resolved r, NrfChecks c) {
    StringBuilder b = new StringBuilder();
    if (r.openingId() != null && !c.openingIdExists(r.openingId())) append(b, "Opening ID");
    if (r.openingNumber1() != null && r.openingNumber2() != null && r.openingNumber3() != null
        && r.openingNumber4() != null && !c.openingNumberExists(r)) {
      append(b, "Opening Number");
    }
    if (r.licenseeOpeningId() != null && !c.licenseeOpeningIdExists(r.licenseeOpeningId())) {
      append(b, "Licensee Opening ID");
    }
    if (r.clientNumber() != null && !c.clientNumberExists(r.clientNumber())) append(b, "Client Number");
    if (r.clientLocnCode() != null && !c.clientLocnCodeExists(r.clientLocnCode())) append(b, "Client Location Code");
    if (r.timberMark() != null && !c.timberMarkExists(r.timberMark())) append(b, "Timber Mark");
    if (r.cutBlockId() != null && !c.cutBlockIdExists(r.cutBlockId())) append(b, "Cut Block ID");
    if (r.forestFileId() != null && !c.forestFileIdExists(r.forestFileId())) append(b, "Licence Number");
    if (r.cuttingPermitId() != null && !c.cuttingPermitIdExists(r.cuttingPermitId())) append(b, "Cutting Permit ID");
    return b.isEmpty() ? null : b.toString();
  }

  /** The existence cursors of GET_NRF_REASON (implemented by {@link TombstoneDao}). */
  public interface NrfChecks {
    boolean openingIdExists(long openingId);

    boolean openingNumberExists(Resolved r);

    boolean licenseeOpeningIdExists(String licenseeOpeningId);

    boolean clientNumberExists(String clientNumber);

    boolean clientLocnCodeExists(String clientLocnCode);

    boolean timberMarkExists(String timberMark);

    boolean cutBlockIdExists(String cutBlockId);

    boolean forestFileIdExists(String forestFileId);

    boolean cuttingPermitIdExists(String cuttingPermitId);
  }

  private static void append(StringBuilder b, String label) {
    if (!b.isEmpty()) b.append(", ");
    b.append(label);
  }

  /** PL/SQL {@code LPAD(s, n, c)}: pads on the left, and truncates to n when longer. */
  static String lpad(String s, int n, char c) {
    if (s.length() >= n) return s.substring(0, n);
    return String.valueOf(c).repeat(n - s.length()) + s;
  }

  /** {@code NVL(a,'X') = NVL(b,'X')}, with "" as NULL. */
  static boolean nvlEq(String a, String b) {
    return (has(a) ? a : "X").equals(has(b) ? b : "X");
  }

  /** Oracle: the empty string is NULL. */
  static boolean has(String s) {
    return s != null && !s.isEmpty();
  }

  private static String v(String s) {
    return has(s) ? s : null;
  }

  /** Assignment of a VARCHAR2 to a NUMBER variable (implicit TO_NUMBER, surrounding spaces allowed). */
  private static Long toNumber(String s, String label) {
    if (s == null) return null;
    try {
      return Long.valueOf(s.trim());
    } catch (NumberFormatException e) {
      // Legacy raised VALUE_ERROR (a system error); the Go validators stop this earlier.
      throw new BusinessRuleException(RuleViolation.fieldError(
          "Opening Id".equals(label) ? "openingId" : "orgUnitNo", "sil.error.usr.invalid.value", label));
    }
  }
}
