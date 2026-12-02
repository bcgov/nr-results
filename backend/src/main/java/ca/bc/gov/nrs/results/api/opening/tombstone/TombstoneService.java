package ca.bc.gov.nrs.results.api.opening.tombstone;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.OpeningAccessRules;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.StringTokenizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The opening tombstone: {@code RESULTS_TOMBSTONE.GET} (search + view
 * security) and the Go validators of {@code TombstoneValidatorSet}, plus the
 * edit flags the opening screens need.
 *
 * <p>Use from opening screens:
 * <ul>
 *   <li>{@link #get(long, UserContext)}: the tombstone of an opening id, as legacy's
 *       auto-fill ran it on every tab (no Go validators). Throws the legacy
 *       errors (not found, another licensee's opening).</li>
 *   <li>{@link #requireViewable}: call first in every opening screen GET, as each
 *       screen's {@code MAINLINE('GET')} ran the tombstone first: it enforces
 *       the legacy view security.</li>
 *   <li>{@link #search}: the tombstone Go.</li>
 *   <li>{@link #editEnabled}: getOpeningSecurity for a licence other than the
 *       tombstone's (e.g. 305's previous licence).</li>
 * </ul>
 */
@Service
public class TombstoneService {

  private static final Logger log = LoggerFactory.getLogger(TombstoneService.class);

  static final String TOO_MANY = "results.web.tombstone.toomany";
  static final String NOT_FOUND = "results.web.usr.database.no.records.found";
  static final String WRONG_LICENSEE = "results.error.opening.licensee";

  /**
   * {@code TombstoneValidatorSet} builds its OpeningValidator with
   * {@code requiredInd=true}, which returns "Opening is mandatory." whenever
   * opening part 2 is blank, even when an Opening Id or another minimum
   * criterion was given (docs/legacy/business-rules-java.md "Tombstone").
   * Applying it would make the tombstone unusable without an opening number,
   * contradicting the minimum-criteria rule beside it, so it is off pending a
   * ruling (proposed register item; see docs/opening-writes.md "Decisions").
   */
  static final boolean LEGACY_OPENING_REQUIRED = false;

  private final TombstoneDao dao;
  private final ClientDao clients;
  private final OpeningEditFactsDao editFacts;
  private final ResultsAccessGuard guard;
  private final NamedParameterJdbcTemplate jdbc;

  public TombstoneService(TombstoneDao dao, ClientDao clients, OpeningEditFactsDao editFacts,
      ResultsAccessGuard guard, NamedParameterJdbcTemplate jdbc) {
    this.dao = dao;
    this.clients = clients;
    this.editFacts = editFacts;
    this.guard = guard;
    this.jdbc = jdbc;
  }

  /** The tombstone of an opening (legacy auto-fill: {@code p_new_opening_id} and Go, no validators). */
  @Transactional(readOnly = true)
  public Tombstone get(long openingId, UserContext user) {
    return withFlags(run(TombstoneKeys.ofOpeningId(openingId), TombstoneKeys.EMPTY, user), user);
  }

  /** Same as {@link #get}; name it this way at the top of a screen GET to make the view check explicit. */
  @Transactional(readOnly = true)
  public Tombstone requireViewable(long openingId, UserContext user) {
    return get(openingId, user);
  }

  /** The tombstone Go: legacy formatting, the Go validators in legacy order, then GET. */
  @Transactional(readOnly = true)
  public Tombstone search(TombstoneSearchRequest req, UserContext user) {
    TombstoneKeys typed = req.criteria();
    String client = ClientField.resolve(jdbc, typed.clientNumber());
    OpeningNumber.Parts parts = OpeningNumber.format(typed.openingNumber1(), typed.openingNumber2(),
        typed.openingNumber3(), typed.openingNumber4());
    // Results301OpeningInquiryForm.formatTombstone (forceFormats on Go).
    TombstoneKeys n = new TombstoneKeys(typed.orgUnitNo(), client, typed.clientLocnCode(), parts.p1(), parts.p2(),
        parts.p3(), parts.p4(), typed.openingId(), typed.licenseeOpeningId(), upper(typed.forestFileId()),
        upper(typed.cuttingPermitId()), upper(typed.timberMark()), upper(typed.cutBlockId()));
    validateGo(n);
    return withFlags(run(n, req.current(), user), user);
  }

  /**
   * The Go validators, in the order the form registered them: the client field
   * ({@code Sil30ValidatingClientDisplayField}), then {@code TombstoneValidatorSet}
   * (opening number, Opening Id integer, minimum criteria).
   */
  void validateGo(TombstoneKeys n) {
    Violations v = new Violations();
    v.add(ClientField.validate(jdbc, n.clientNumber(), n.clientLocnCode()));
    v.add(OpeningNumber.validate(n.openingNumber1(), n.openingNumber2(), n.openingNumber3(), n.openingNumber4(),
        "Opening", true, LEGACY_OPENING_REQUIRED));
    v.add(LegacyValidators.integer("openingId", n.openingId(), "Opening Id", false, true));
    v.add(minimumCriteria(n));
    // Legacy assigned the org unit to a NUMBER variable (VALUE_ERROR otherwise); the select only offers numbers.
    if (!n.orgUnitNo().isEmpty() && !n.orgUnitNo().trim().matches("\\d+")) {
      v.add(RuleViolation.fieldError("orgUnitNo", "sil.error.usr.invalid.value", "Org Unit"));
    }
    v.throwIfAny();
  }

  /**
   * {@code TombstoneValidatorSet.MinimumCriteriaValidator} (hasAValue, no trim):
   * opening id; timber mark + cut block; licence + cut block; all 4 opening
   * parts; licensee opening id + client + location. Licence + CP alone (which
   * the PL/SQL would accept) is refused here, as in legacy.
   */
  static RuleViolation minimumCriteria(TombstoneKeys n) {
    boolean ok = has(n.openingId())
        || (has(n.timberMark()) && has(n.cutBlockId()))
        || (has(n.forestFileId()) && has(n.cutBlockId()))
        || (has(n.openingNumber1()) && has(n.openingNumber2()) && has(n.openingNumber3())
            && has(n.openingNumber4()))
        || (has(n.licenseeOpeningId()) && has(n.clientNumber()) && has(n.clientLocnCode()));
    return ok ? null : RuleViolation.error(TombstoneCriteria.MINIMUM_CRITERIA);
  }

  /** GET lines 477-1427: resolve, select, count, view security, display client. */
  Tombstone run(TombstoneKeys n, TombstoneKeys o, UserContext user) {
    TombstoneCriteria.Resolved r = TombstoneCriteria.resolve(n, o);
    List<TombstoneDao.Row> rows = dao.find(r);
    if (rows.size() > 1) {
      throw new BusinessRuleException(RuleViolation.error(TOO_MANY));
    }
    if (rows.isEmpty()) {
      String reason = TombstoneCriteria.nrfReason(r, dao);
      throw new BusinessRuleException(RuleViolation.error(NOT_FOUND, packageArgs(reason)));
    }
    TombstoneDao.Row row = rows.get(0);
    long openingId = row.openingId();
    if (!viewAllowed(row, r.clientSearch(), user)) {
      throw new BusinessRuleException(RuleViolation.error(WRONG_LICENSEE));
    }

    String clientNumber;
    String clientLocn;
    String clientName;
    if (r.clientSearch()) {
      clientNumber = row.clientNumber();
      clientLocn = row.clientLocnCode();
      clientName = row.clientName();
    } else {
      TombstoneDao.DisplayClient dc = dao.displayClient(openingId);
      clientNumber = dc == null ? null : dc.clientNumber();
      clientLocn = dc == null ? null : dc.clientLocnCode();
      clientName = clientNumber == null ? null : clients.clientName(clientNumber);
    }

    TombstoneKeys keys = new TombstoneKeys(
        row.adminDistrictNo() == null ? "" : row.adminDistrictNo().toString(), clientNumber, clientLocn,
        row.openingNumber1(), row.openingNumber2(), row.openingNumber3(), row.openingNumber4(),
        Long.toString(openingId), row.licenseeOpeningId(), row.forestFileId(), row.cuttingPermitId(),
        row.timberMark(), row.cutBlockId());
    TombstoneDao.OpeningFacts facts = dao.openingFacts(openingId);
    return new Tombstone(keys, nz(row.openingStatusCode()), nz(row.openingStatusDesc()), nz(clientName),
        AreaFormat.fourDecimals(row.exhibitAArea()), AreaFormat.fourDecimals(row.disturbanceGrossArea()),
        AreaFormat.oneDecimal(row.narArea()), AreaFormat.oneDecimal(row.forestCoverArea()),
        openingGrossArea(openingId), facts == null ? "" : nz(facts.openCategoryCode()),
        facts == null ? null : facts.revisionCount(), false, false);
  }

  /**
   * The VIEW security of GET (lines 987-1147 for a client search, 1210-1391
   * otherwise), in legacy order. {@code row} is the copied temp row, so the
   * licence is the matched CBOA row's ({@code p_forest_file_id} after the copy).
   */
  boolean viewAllowed(TombstoneDao.Row row, boolean clientSearch, UserContext user) {
    long openingId = row.openingId();
    String userClient = user.hasClient() ? user.clientNumber() : null;
    boolean ok = false;
    TombstoneDao.Tenure tenure = dao.firstTenure(openingId);

    // Ministry users can see data, BCTS-as-client users subject to the CR14 org check.
    if (user.ministry()) {
      if (userClient != null && row.forestFileId() != null) {
        Long bctsOrg = dao.bctsOrgUnit(row.forestFileId());
        if (bctsOrg != null && user.orgUnitNo() != null && !bctsOrg.equals(user.orgUnitNo())) {
          // l_bcts_client_number is declared NUMBER (DIST_TENR_DEFLT.admin_forest_dist%TYPE),
          // so the client numbers compare as numbers.
          if (numericEquals(dao.distTenrClient(bctsOrg), userClient)) ok = true;
        } else {
          // Equal org units, or a NULL on either side ("NULL <> x" is not TRUE): allowed.
          ok = true;
        }
      } else if (userClient == null) {
        ok = true;
      }
      // else: BCTS logged in as a client without a licence on the row: client rules below.
    }

    // All clients can see openings of a viewable category (OPEN_VIEWABLE_CATEGORY).
    String category = tenure == null ? null : tenure.openCategoryCode();
    if (category != null && dao.viewableCount(category.toUpperCase(Locale.ROOT), openingId) != 0) ok = true;

    // No tenure on the first CBOA row: all clients can see it (no row at all leaves the variables NULL too).
    if (tenure == null
        || (tenure.cutBlockId() == null && tenure.forestFileId() == null && tenure.cuttingPermitId() == null)) {
      ok = true;
    }

    // Non-client search only: a user without a client is a ministry user.
    if (!clientSearch && userClient == null) ok = true;

    // Licensee: R holders, else O holders, else the A licensee of the prime licence.
    if (userClient != null && !ok) {
      List<String> r = dao.primeBlockClients(openingId, "R");
      if (!r.isEmpty()) {
        ok = r.contains(userClient);
      } else {
        List<String> o = dao.primeBlockClients(openingId, "O");
        if (!o.isEmpty()) {
          ok = o.contains(userClient);
        } else {
          ok = dao.primeFileClientsA(openingId).contains(userClient);
        }
      }
    }
    return ok;
  }

  /**
   * The UI flags. {@code editEnabled}: {@code ResultsForm.getSaveEnabled}
   * step 2 (SYSTEM_ADMIN) then step 3 ({@code getOpeningSecurity}) with the
   * tombstone's client, org unit and licence. Step 1 (the button's WebADE
   * action) is checked per button by the caller.
   */
  Tombstone withFlags(Tombstone t, UserContext user) {
    Long org = t.keys().orgUnitNo().isEmpty() ? null : Long.valueOf(t.keys().orgUnitNo());
    boolean edit = editEnabled(t.openingId(), t.keys().clientNumber(), org, t.keys().forestFileId(), user);
    boolean update = guard.canUpdateOpening(t.openingId(), user);
    return new Tombstone(t.keys(), t.openingStatusCode(), t.openingStatusDesc(), t.clientName(), t.exhibitAArea(),
        t.disturbanceGrossArea(), t.narArea(), t.forestCoverArea(), t.openingGrossArea(), t.openCategoryCode(),
        t.openingRevisionCount(), edit, update);
  }

  /**
   * {@code ResultsForm.getSaveEnabled} steps 2-3 for an opening: true for
   * SYSTEM_ADMIN, otherwise {@code BaseButtonManager.getOpeningSecurity}.
   * Fails closed (false) if a fact cannot be loaded.
   */
  public boolean editEnabled(Long openingId, String openingClientNumber, Long openingOrgUnitNo,
      String licenceNumber, UserContext user) {
    if (ResultsRoles.SYSTEM_ADMIN.equals(user.effectiveRole())) return true;
    try {
      return OpeningAccessRules.editEnabled(user,
          editFacts.facts(openingId, openingClientNumber, openingOrgUnitNo, licenceNumber, user));
    } catch (RuntimeException e) {
      log.warn("Opening {} edit facts failed; disabling edit", openingId, e);
      return false;
    }
  }

  private String openingGrossArea(long openingId) {
    BigDecimal[] v = dao.primeOpeningGrossArea(openingId);
    if (v.length == 0) return "0";
    if (v.length > 1) {
      // Legacy raised TOO_MANY_ROWS (a system error on the screen); show nothing rather than fail the header.
      log.warn("Opening {} has {} prime licence rows", openingId, v.length);
      return "";
    }
    return nz(OracleText.number(v[0]));
  }

  /**
   * How legacy {@code PackageErrorMessage} split a {@code key:args} token:
   * comma-separated, empty tokens skipped, not trimmed. The not-found list is
   * itself comma-separated, so only its first label reaches {@code {0}} (kept).
   */
  static String[] packageArgs(String raw) {
    if (raw == null) return new String[0];
    List<String> out = new ArrayList<>();
    StringTokenizer tk = new StringTokenizer(raw, ",");
    while (tk.hasMoreTokens()) out.add(tk.nextToken());
    return out.toArray(new String[0]);
  }

  /** Oracle NUMBER = VARCHAR2 comparison (the string converted to a number). */
  static boolean numericEquals(String a, String b) {
    if (a == null || b == null) return false;
    try {
      return new BigDecimal(a.trim()).compareTo(new BigDecimal(b.trim())) == 0;
    } catch (NumberFormatException e) {
      // Legacy raised ORA-06502/ORA-01722 here; treat as no match.
      log.warn("Non-numeric client number compared as NUMBER: '{}' / '{}'", a, b);
      return Objects.equals(a, b);
    }
  }

  private static String upper(String s) {
    return s == null || s.isBlank() ? s : s.toUpperCase(Locale.ROOT);
  }

  private static boolean has(String s) {
    return s != null && !s.isEmpty();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
