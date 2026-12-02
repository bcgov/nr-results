package ca.bc.gov.nrs.results.api.opening.tombstone;

import java.util.List;

/**
 * The thirteen tombstone key fields, as legacy carried them in the
 * {@code P_*} (current, "old") and {@code P_NEW_*} (typed, "new") parameters
 * of {@code RESULTS_TOMBSTONE.GET} and in the session {@code ResultsBucket}.
 *
 * <p>All values are strings, as the legacy VARCHAR2 parameters were. Null is
 * normalised to {@code ""}; {@code ""} means NULL to the tombstone logic
 * (Oracle treats the empty string as NULL). Values are never trimmed: a value
 * of spaces is a value, as it was in legacy.
 *
 * @param orgUnitNo         Org Unit ({@code ORG_UNIT.ORG_UNIT_NO}), legacy {@code p_new_org_unit_no}
 * @param clientNumber      Client number (8 digits once resolved)
 * @param clientLocnCode    Client location
 * @param openingNumber1    Mapsheet grid + letter (legacy formatted to 4, e.g. {@code " 82A"})
 * @param openingNumber2    Mapsheet square ({@code "007"})
 * @param openingNumber3    Quadrant.subquadrant ({@code "1.2"})
 * @param openingNumber4    Opening number ({@code "  12"})
 * @param openingId         Opening Id
 * @param licenseeOpeningId Licensee Opening Id
 * @param forestFileId      Licence No
 * @param cuttingPermitId   CP
 * @param timberMark        Timber Mark
 * @param cutBlockId        Cut Block
 */
public record TombstoneKeys(
    String orgUnitNo,
    String clientNumber,
    String clientLocnCode,
    String openingNumber1,
    String openingNumber2,
    String openingNumber3,
    String openingNumber4,
    String openingId,
    String licenseeOpeningId,
    String forestFileId,
    String cuttingPermitId,
    String timberMark,
    String cutBlockId) {

  /** No keys (a fresh screen, or legacy's cleared bucket). */
  public static final TombstoneKeys EMPTY = new TombstoneKeys("", "", "", "", "", "", "", "", "", "", "", "", "");

  public TombstoneKeys {
    orgUnitNo = nz(orgUnitNo);
    clientNumber = nz(clientNumber);
    clientLocnCode = nz(clientLocnCode);
    openingNumber1 = nz(openingNumber1);
    openingNumber2 = nz(openingNumber2);
    openingNumber3 = nz(openingNumber3);
    openingNumber4 = nz(openingNumber4);
    openingId = nz(openingId);
    licenseeOpeningId = nz(licenseeOpeningId);
    forestFileId = nz(forestFileId);
    cuttingPermitId = nz(cuttingPermitId);
    timberMark = nz(timberMark);
    cutBlockId = nz(cutBlockId);
  }

  /** Only an opening id: what legacy auto-fill put in {@code p_new_opening_id} when a tab opened. */
  public static TombstoneKeys ofOpeningId(long openingId) {
    return new TombstoneKeys("", "", "", "", "", "", "", Long.toString(openingId), "", "", "", "", "");
  }

  /**
   * The keys in the order legacy {@code performKeyChangedTest} compared them
   * (opening id first), for the key-changed guard.
   */
  public List<String> inKeyChangedOrder() {
    return List.of(openingId, orgUnitNo, clientNumber, clientLocnCode, openingNumber1, openingNumber2,
        openingNumber3, openingNumber4, licenseeOpeningId, forestFileId, cuttingPermitId, timberMark, cutBlockId);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
