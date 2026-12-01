package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuLegacyErrors;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuTolerance;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The plant stock side of RESULTS317: {@code RESULTS_PLANTING_RSLT} validate / add (nr-mof-db
 * {@code PACKAGE_BODIES/V9.00874__RESULTS_PLANTING_RSLT.sql}; docs/legacy/plsql-catalog.md "RESULTS_PLANTING_RSLT")
 * as {@code RESULTS_317_MNT_ACT_RSLTS.SAVE} step 11 drove it, and the plant stock deletes of SAVE step 10 and
 * REMOVE step 3. Each row change is audited ({@code RESULTS_PR_AR_IUD_TRG}); after each actual insert
 * {@code post_update_processing} is {@link AtuStore#refreshActualPlanted} (docs/activities.md §6).
 *
 * <p>Kept from legacy:
 * <ul>
 *   <li>The tolerance check counts the current row only (the SUM's predicates contradict each other, 389-399).</li>
 *   <li>DS always needs a Lot, even with a Request ID; a NULL PL technique never needs one (AND / OR precedence,
 *       601-616).</li>
 *   <li>Lot / request comparisons are NULL-unsafe ({@code !=}): a NULL on either side never errors.</li>
 *   <li>A valid request overwrites the row's request key, item, lots and species from SPAR; else a valid lot
 *       overwrites the species.</li>
 *   <li>Rows are numbered 1..n in screen order ({@code add} re-sequences with MAX+1).</li>
 * </ul>
 * Changed: a Request ID whose year or sequence is not a number raised ORA-06502 out of {@code validate} (the
 * TO_NUMBERs are in the DECLARE section, 450-453), which ended the SAVE with the raw Oracle text; it is now the
 * row's {@code BadSRQRqst} message, as the package comment intended (the rest of that row's checks are skipped).
 */
@Component
public class Act317PlantStock {

  static final String TABLE = "PLANTING_RSLT";

  private final Act317Dao dao;
  private final AtuReader reader;
  private final AtuStore store;
  private final AuditService audit;

  public Act317PlantStock(Act317Dao dao, AtuReader reader, AtuStore store, AuditService audit) {
    this.dao = dao;
    this.reader = reader;
    this.store = store;
    this.audit = audit;
  }

  /** SAVE step 10: {@code DELETE FROM planting_rslt WHERE atu AND results_ind} (no post-update processing). */
  @Transactional(propagation = Propagation.MANDATORY)
  public void deleteFor(long atuId, String resultsInd) {
    for (Map<String, Object> row : dao.deleteStock(atuId, resultsInd)) audit.record(TABLE, "D", row, null);
  }

  /** REMOVE step 3 (PL / DS): every plant stock row of the activity. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void deleteAll(long atuId) {
    for (Map<String, Object> row : dao.deleteAllStock(atuId)) audit.record(TABLE, "D", row, null);
  }

  /**
   * SAVE step 11: for each row in order, set the values, {@code validate(i)}, and {@code add} when the row has no
   * error; errors of all rows accumulate and are thrown together (legacy rolled back on any error).
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void save(long atuId, String resultsInd, List<Stock> rows, UserContext user) {
    StringBuilder all = new StringBuilder();
    int i = 0;
    for (Stock s : rows) {
      i++;
      String err = validate(atuId, resultsInd, s, i);
      if (err.isEmpty()) {
        Map<String, Object> row = dao.insertStock(new Act317Dao.NewStock(atuId, resultsInd, s.species, s.numberPlanted,
            s.beyondLimit, s.cbst, s.bidPrice, s.seedlot, s.vegLot, s.requestSkey, s.itemId), user.userId());
        audit.record(TABLE, "I", null, row);
        store.refreshActualPlanted(atuId, resultsInd, user); // post_update_processing
      }
      all.append(err);
    }
    List<RuleViolation> v = AtuLegacyErrors.parse(all.toString());
    if (!v.isEmpty()) throw new BusinessRuleException(v);
  }

  /** The package values of one row ({@code init} + the 317 setters). */
  public static final class Stock {
    String species;
    BigDecimal numberPlanted;
    BigDecimal beyondLimit;
    String cbst;
    BigDecimal bidPrice;
    String seedlot;
    String vegLot;
    String requestId;
    Long requestSkey;
    String itemId;

    /**
     * The 317 setters (V9.00812 459-478): a Lot starting with {@code V} is a vegetative lot; the request id is
     * {@code UPPER(TRIM(...))}; request key and item are not posted by the screen (NULL).
     */
    public static Stock of(String species, BigDecimal numberPlanted, BigDecimal beyondLimit, String cbst,
        BigDecimal bidPrice, String lot, String sparRequestId) {
      Stock s = new Stock();
      s.species = emptyToNull(species);
      s.numberPlanted = numberPlanted;
      s.beyondLimit = beyondLimit;
      s.cbst = cbst;
      s.bidPrice = bidPrice;
      String l = emptyToNull(lot);
      if (l != null && l.startsWith("V")) {
        s.vegLot = l;
      } else {
        s.seedlot = l;
      }
      s.requestId = sparRequestId == null ? null : emptyToNull(sparRequestId.trim().toUpperCase(Locale.ROOT));
      return s;
    }

    public String species() {
      return species;
    }

    public String seedlot() {
      return seedlot;
    }

    public String vegLot() {
      return vegLot;
    }

    public Long requestSkey() {
      return requestSkey;
    }

    public String itemId() {
      return itemId;
    }
  }

  /** {@code validate(p_record_number)}: the legacy error text of the row ({@code key[:args];...}), "" when valid. */
  String validate(long atuId, String resultsInd, Stock s, int n) {
    StringBuilder err = new StringBuilder();
    AtuRecord atu = reader.find(atuId).orElse(null);
    validateMandatories(atu, s, n, err);
    validateTreesTolerance(atuId, atu, s, n, err);
    if (!validateSeedlotAndRequest(s, n, err)) return err.toString();
    // validate_planted_no_beyond_lmt: gb flag always 'Y' from 317; NULL-unsafe compare.
    if (s.beyondLimit != null && s.numberPlanted != null && s.beyondLimit.compareTo(s.numberPlanted) > 0) {
      err.append("results.web.usr.database.planted.beyond.row:").append(n).append(';');
    }
    return err.toString();
  }

  /** {@code validate_mandatories} (583-620). */
  static void validateMandatories(AtuRecord atu, Stock s, int n, StringBuilder err) {
    String row = " Row " + n + ": ";
    if (s.species == null) err.append("sil.error.usr.isrequired:").append(row).append("Species;");
    if (s.numberPlanted == null) err.append("sil.error.usr.isrequired:").append(row).append("Number Planted;");
    if (s.seedlot == null && s.vegLot == null && atu != null && "Y".equals(atu.resultsInd())) {
      String base = atu.silvBaseCode();
      String tech = atu.silvTechniqueCode();
      boolean plNeedsLot = "PL".equals(base) && tech != null && !"CG".equals(tech) && !"SE".equals(tech)
          && s.requestId == null;
      if ("DS".equals(base) || plNeedsLot) {
        err.append("sil.error.usr.isrequired:").append(row)
            .append("PL".equals(base) ? "Either Request ID or Lot Number;" : "Lot Number;");
      }
    }
  }

  /** {@code validate_trees_tolerance} (380-430): the current row only; PL against the SU NAR, DS over 99999. */
  void validateTreesTolerance(long atuId, AtuRecord atu, Stock s, int n, StringBuilder err) {
    Long opening = dao.openingOfAtu(atuId);
    if (opening == null) throw new IllegalStateException("Failed to retrieve opening id");
    BigDecimal total = s.numberPlanted == null ? BigDecimal.ZERO : s.numberPlanted;
    if (atu == null || !"Y".equals(atu.resultsInd())) return;
    boolean bad = ("PL".equals(atu.silvBaseCode())
        && !AtuTolerance.isTreesPlantedInTolerance(dao.nar(opening), total))
        || ("DS".equals(atu.silvBaseCode()) && total.compareTo(BigDecimal.valueOf(99999)) > 0);
    if (bad) err.append("results.web.usr.database.planted.tolerance.row:").append(n).append(';');
  }

  /**
   * {@code validate_seedlot_and_request} (438-578), with the derived overwrite.
   *
   * @return false when the request id could not be parsed (the rest of the row's checks are skipped)
   */
  boolean validateSeedlotAndRequest(Stock s, int n, StringBuilder err) {
    BigDecimal year;
    BigDecimal seq;
    try {
      year = toNumber(substr(s.requestId, 1, 4));
      seq = toNumber(substr(s.requestId, 8, 4));
    } catch (NumberFormatException e) {
      err.append("results.web.usr.database.record.BadSRQRqst.row:").append(n).append(';');
      return false;
    }
    String org = substr(s.requestId, 5, 3);
    String item = substr(s.requestId, 12, 1);
    if (item == null) item = "A";

    boolean lotValid = true;
    Act317Dao.Lot lot = null;
    if (s.seedlot != null || s.vegLot != null) {
      lot = dao.lot(s.seedlot, s.vegLot);
      if (lot == null || lot.lotNumber() == null) {
        lotValid = false;
        err.append("results.web.error.usr.lot_not_found.row:").append(n).append(';');
      } else if (differ(s.species, lot.species())) {
        lotValid = false;
        err.append("results.web.error.usr.invalid_species_for_lot.row:").append(n).append(';');
      }
    }

    boolean requestValid = true;
    Act317Dao.Request r = null;
    if (s.requestId != null) {
      r = dao.request(year, org, seq, item);
      if (r == null || r.requestSkey() == null) {
        requestValid = false;
        err.append("results.web.usr.database.record.SRQRqstNRF.row:").append(n).append(';');
      } else if (differ(s.seedlot, r.seedlotNumber()) || differ(s.vegLot, r.vegLotId())
          || differ(s.species, r.species())) {
        requestValid = false;
        err.append("results.web.usr.database.record.LotSpeciesRqstAgree.row:").append(n).append(';');
      }
    }

    if (requestValid && s.requestId != null) {
      s.requestSkey = r.requestSkey();
      s.itemId = r.itemId();
      s.seedlot = r.seedlotNumber();
      s.vegLot = r.vegLotId();
      s.species = r.species();
    } else if (lotValid && (s.seedlot != null || s.vegLot != null)) {
      s.species = lot.species();
    }
    return true;
  }

  /** PL/SQL {@code a != b}: true only when both are non-NULL and different. */
  static boolean differ(String a, String b) {
    return a != null && b != null && !Objects.equals(a, b);
  }

  /** Oracle {@code SUBSTR(s, pos, len)} (1-based); NULL for an empty result. */
  static String substr(String s, int pos, int len) {
    if (s == null || pos > s.length()) return null;
    String r = s.substring(pos - 1, Math.min(pos - 1 + len, s.length()));
    return r.isEmpty() ? null : r;
  }

  /** Oracle {@code TO_NUMBER}: NULL stays NULL; surrounding blanks allowed. */
  static BigDecimal toNumber(String s) {
    return s == null ? null : new BigDecimal(s.trim());
  }

  private static String emptyToNull(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
