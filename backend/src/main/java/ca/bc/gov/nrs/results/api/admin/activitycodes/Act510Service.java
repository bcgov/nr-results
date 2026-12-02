package ca.bc.gov.nrs.results.api.admin.activitycodes;

import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * RESULTS510 Activity Maintenance (legacy {@code Results510ActivityMaintAction}, docs/legacy/screens.md AD510):
 * Go lists SILV_ACTIVITY_XREF for a base (and technique); Save adds a base/technique/method xref or changes the
 * unit cost of the one loaded by Update.
 *
 * <p>Code lists: legacy {@code CodesManager} lived in the HTTP session and re-read a list once it was older than
 * {@code codesmanager-refresh} (5 minutes), so other users saw a new xref within 5 minutes. Our server cache has
 * the same 5-minute expiry; a successful Save also evicts the lists built from SILV_ACTIVITY_XREF after commit, so
 * the change shows on the next read (never later than legacy).
 */
@Service
public class Act510Service {

  /** The cached code lists read from SILV_ACTIVITY_XREF (codes.CodeListSql). */
  static final List<String> XREF_LISTS = List.of("results.lookup.baseTechMethXref",
      "results.lookup.baseTechMethXref.341", "results.lookup.dnTechniqueCodes");

  static final String BASE = "results.lookup.baseCodes";
  static final String TECHNIQUE = "results.lookup.techniqueCodes";
  static final String METHOD = "results.lookup.methodCodes";
  static final String UOM = "results.lookup.activityMeasurementCodes";

  private final Act510Dao dao;
  private final CodeListService codes;
  private final CacheManager caches;
  private final Clock clock;

  @Autowired
  public Act510Service(Act510Dao dao, CodeListService codes, CacheManager caches) {
    this(dao, codes, caches, Clock.systemDefaultZone());
  }

  Act510Service(Act510Dao dao, CodeListService codes, CacheManager caches, Clock clock) {
    this.dao = dao;
    this.codes = codes;
    this.caches = caches;
    this.clock = clock;
  }

  /** Go: "Base is mandatory.", then {@code get}. An empty list is "No records found." in the UI. */
  @Transactional(readOnly = true)
  public Act510List list(String base, String technique) {
    new Violations().add(Act510Rules.goBaseRequired(base)).throwIfAny();
    String tech = Act510Rules.s(technique);
    return new Act510List(base, tech, dao.list(base, tech));
  }

  /**
   * Save ({@code handleSave} + {@code RESULTS_510_ACTIVITY_MAINT.SAVE}): form rules, then ADD (duplicate combo
   * check, insert) or CHANGE (unit cost only, revision check). On success the list is re-read with the Go criteria
   * (legacy {@code clearSaveBean} + {@code handleGet}; "Save successful." in the UI).
   */
  @Transactional
  public Act510List save(Act510SaveRequest req, UserContext user) {
    Act510Xref stored = null;
    if (req.silvActivityXrefId() != null) {
      stored = dao.find(req.silvActivityXrefId());
      if (stored == null) throw new BusinessRuleException(RevisionCheck.modified2());
    }
    // Change: the selects were disabled, so the stored codes are what legacy posted (and they are exempt from
    // the expiry checks: CodeExpiryValidator.setBean took them as the exempt values on Update).
    Act510SaveRequest effective = stored == null ? req
        : new Act510SaveRequest(stored.silvActivityXrefId(), req.revisionCount(), stored.silvBaseCode(),
            stored.silvTechniqueCode(), stored.silvMethodCode(), stored.silvActivityMeasureCode(),
            req.estimatedUnitCost(), req.searchBaseCode(), req.searchTechniqueCode());
    Act510SaveRequest exempt = stored == null ? new Act510SaveRequest(null, null, "", "", "", "", "", "", "")
        : effective;

    Violations form = new Violations();
    Act510Rules.saveRules(form, effective, exempt, lists(), LocalDate.now(clock));
    form.throwIfAny();
    BigDecimal cost = Act510Rules.unitCost(effective.estimatedUnitCost());

    String base = Act510Rules.s(effective.silvBaseCode());
    String tech = Act510Rules.s(effective.silvTechniqueCode());
    String method = Act510Rules.s(effective.silvMethodCode());
    if (stored == null) {
      new Violations().add(Act510Rules.duplicateCombo(dao.comboExists(base, tech, method))).throwIfAny();
      try {
        dao.insert(base, tech, method, Act510Rules.s(effective.silvActivityMeasureCode()), cost, user);
      } catch (DuplicateKeyException e) {
        // SAX_UK, a concurrent add of the same combination.
        throw new BusinessRuleException(Act510Rules.duplicateCombo(true));
      }
    } else {
      // CHANGE's duplicate check compared the posted (= stored) codes with "=", so it only ever found this row.
      if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
      dao.updateCost(stored.silvActivityXrefId(), req.revisionCount(), cost, user);
    }
    evictXrefListsAfterCommit();

    String searchBase = Act510Rules.s(req.searchBaseCode());
    String searchTech = Act510Rules.s(req.searchTechniqueCode());
    // handleGet ran without the Go validators: no criteria base lists nothing.
    return new Act510List(searchBase, searchTech, searchBase.isEmpty() ? List.of() : dao.list(searchBase, searchTech));
  }

  private Act510Rules.Lists lists() {
    return new Act510Rules.Lists(codes.list(BASE), codes.list(TECHNIQUE), codes.list(METHOD), codes.list(UOM));
  }

  void evictXrefListsAfterCommit() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          evictXrefLists();
        }
      });
    } else {
      evictXrefLists();
    }
  }

  void evictXrefLists() {
    Cache cache = caches.getCache("codeLists");
    if (cache == null) return;
    XREF_LISTS.forEach(cache::evict);
  }
}
