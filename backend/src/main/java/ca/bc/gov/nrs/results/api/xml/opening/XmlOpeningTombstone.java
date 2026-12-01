package ca.bc.gov.nrs.results.api.xml.opening;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneCriteria;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneDao;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_TOMBSTONE.MAINLINE('GETXML', ...)} as {@code RESULTS_XML_SUBMISSION.VALID_OPENING} called it
 * (docs/legacy/esf-submissions.md §5 "Tombstone lookup"): every OLD value NULL, no org unit filter, the user's client
 * as {@code P_NEW_CLIENT_NUMBER} with a NULL location (so never a client search), and the user context
 * ({@code P_USER_IS_MINISTRY_IND} NULL, so a user with a default org unit counts as ministry, TS 591-595).
 *
 * <p>Reuses the online tombstone port ({@link TombstoneCriteria}, {@link TombstoneDao}); the view check is the
 * non-client-search half of {@code TombstoneService.viewAllowed} (TS 1264-1505), restated here because the ESF user
 * context differs from a screen user ({@code ministry} derived from the org unit).
 */
@Component
class XmlOpeningTombstone {

  /** Tombstone error keys ({@code P_ERROR_MESSAGE} token before the {@code ':'}), with their reference numbers (Appendix A). */
  static final String MINIMUM_CRITERIA = "results.web.tombstone.minimum.criteria";
  static final String NOT_FOUND = "results.web.usr.database.no.records.found";
  static final String TOO_MANY = "results.web.tombstone.toomany";
  static final String WRONG_LICENSEE = "results.error.opening.licensee";

  /**
   * The GETXML outputs VALID_OPENING read back.
   *
   * @param errorKey  the error key, or null
   * @param openingId {@code P_NEW_OPENING_ID} afterwards: the row's id when found; NULLed on a licensee failure;
   *                  otherwise the submitted value (not cleared on NRF / too many / minimum criteria: legacy gotcha)
   * @param orgUnitNo {@code P_NEW_ORG_UNIT_NO}: the opening's admin district when found, else NULL
   */
  record Result(String errorKey, Long openingId, Long orgUnitNo) {}

  private final TombstoneDao dao;

  XmlOpeningTombstone(TombstoneDao dao) {
    this.dao = dao;
  }

  /**
   * @param keys           the VALID_OPENING keys ({@code v_opening_number_1..4}, id, licence, CP, mark, block)
   * @param userClient     {@code P_NEW_CLIENT_NUMBER} / {@code P_USER_CLIENT_NUMBER} (null for ministry)
   * @param userOrgUnitNo  {@code P_USER_ORG_UNIT_NO} (null for licensees)
   */
  Result lookup(TombstoneKeys keys, String userClient, Long userOrgUnitNo) {
    Long submittedId = keys.openingId().isEmpty() ? null : Long.valueOf(keys.openingId().trim());
    TombstoneCriteria.Resolved r;
    try {
      r = TombstoneCriteria.resolve(keys, TombstoneKeys.EMPTY);
    } catch (BusinessRuleException e) {
      return new Result(MINIMUM_CRITERIA, submittedId, null);
    }
    List<TombstoneDao.Row> rows = dao.find(r);
    if (rows.size() > 1) return new Result(TOO_MANY, submittedId, null);
    if (rows.isEmpty()) return new Result(NOT_FOUND, submittedId, null);
    TombstoneDao.Row row = rows.get(0);
    if (!viewAllowed(row, blankToNull(userClient), userOrgUnitNo)) return new Result(WRONG_LICENSEE, null, null);
    return new Result(null, row.openingId(), row.adminDistrictNo());
  }

  /** The non-client-search view security of GET (TS 1264-1505), in legacy order. */
  boolean viewAllowed(TombstoneDao.Row row, String userClient, Long userOrgUnitNo) {
    long openingId = row.openingId();
    boolean ministry = userOrgUnitNo != null; // TS 591-595: NULL indicator + an org unit = ministry
    boolean ok = false;
    TombstoneDao.Tenure tenure = dao.firstTenure(openingId);

    if (ministry) {
      if (userClient != null && row.forestFileId() != null) {
        Long bctsOrg = dao.bctsOrgUnit(row.forestFileId());
        if (bctsOrg != null && !bctsOrg.equals(userOrgUnitNo)) {
          if (numericEquals(dao.distTenrClient(bctsOrg), userClient)) ok = true;
        } else {
          // Equal, or not a BCTS file (NULL <> x is not TRUE): allowed (§5 risk 7, kept).
          ok = true;
        }
      } else if (userClient == null) {
        ok = true;
      }
    }

    String category = tenure == null ? null : tenure.openCategoryCode();
    if (category != null && dao.viewableCount(category.toUpperCase(Locale.ROOT), openingId) != 0) ok = true;

    if (tenure == null
        || (tenure.cutBlockId() == null && tenure.forestFileId() == null && tenure.cuttingPermitId() == null)) {
      ok = true;
    }

    if (userClient == null) ok = true;

    if (userClient != null && !ok) {
      List<String> rh = dao.primeBlockClients(openingId, "R");
      if (!rh.isEmpty()) {
        ok = rh.contains(userClient);
      } else {
        List<String> oh = dao.primeBlockClients(openingId, "O");
        ok = !oh.isEmpty() ? oh.contains(userClient) : dao.primeFileClientsA(openingId).contains(userClient);
      }
    }
    return ok;
  }

  /** {@code DIST_TENR_DEFLT} client (a NUMBER column) compared with the user's client as numbers. */
  static boolean numericEquals(String a, String b) {
    if (a == null || b == null) return false;
    try {
      return new BigDecimal(a.trim()).compareTo(new BigDecimal(b.trim())) == 0;
    } catch (NumberFormatException e) {
      return a.equals(b);
    }
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s;
  }
}
