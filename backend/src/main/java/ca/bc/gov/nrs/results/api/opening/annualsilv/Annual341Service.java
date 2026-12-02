package ca.bc.gov.nrs.results.api.opening.annualsilv;

import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Dao.Activity;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Dao.FileFacts;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Dao.StoredRow;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.Buttons;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.Header;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.Row;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.SaveRequest;
import ca.bc.gov.nrs.results.api.opening.annualsilv.Annual341Views.View;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS341 Annual Silviculture Accomplishments ({@code Results341AnnualSilvAccompAction},
 * {@code RESULTS_341_ANNUAL_SILV_ACCOMP.MAINLINE} GET / SAVE / REMOVE; docs/legacy/screens.md "RESULTS341 Annual
 * Silviculture Accomplishments"). Licence-level rows of {@code SILV_ACTIVITY_SUMMARY}; no opening is written, so the
 * opening write template and the audit trail do not apply (legacy wrote no audit either).
 *
 * <p>Server-side checks added (legacy only greyed the buttons): Save, Update and Delete apply the
 * {@code isSaveEnabled} rule (403 when disabled); Delete applies it to the stored row's licence and district (legacy
 * REMOVE had no authorization at all); an Update must hit a row of the screen's licence, district and fiscal year.
 */
@Service
public class Annual341Service {

  static final String BASE_CODES = "results.lookup.baseCodes";
  static final String TECHNIQUE_CODES = "results.lookup.techniqueCodes";
  static final String METHOD_CODES = "results.lookup.methodCodes";
  static final String FUND_CODES = "results.lookup.silvFundSrceCodes";

  private final Annual341Dao dao;
  private final ClientDao clients;
  private final CodeListService codes;
  private final Annual341Access access;
  private final MessageSource messages;
  private final Clock clock;

  @Autowired
  public Annual341Service(Annual341Dao dao, ClientDao clients, CodeListService codes, Annual341Access access,
      MessageSource messages) {
    this(dao, clients, codes, access, messages, Clock.systemDefaultZone());
  }

  Annual341Service(Annual341Dao dao, ClientDao clients, CodeListService codes, Annual341Access access,
      MessageSource messages, Clock clock) {
    this.dao = dao;
    this.clients = clients;
    this.codes = codes;
    this.access = access;
    this.messages = messages;
    this.clock = clock;
  }

  // ── Go ────────────────────────────────────────────────────────────────

  /** Go: the three criteria required, then {@code GET} ("No records found." when the grid is empty). */
  @Transactional(readOnly = true)
  public View get(String orgUnitNo, String forestFileId, String fiscalYear, UserContext user) {
    throwIfAny(Annual341Rules.criteria(orgUnitNo, forestFileId, fiscalYear));
    return load(Long.parseLong(orgUnitNo.trim()), Annual341Rules.licence(forestFileId),
        Long.parseLong(fiscalYear.trim()), user, new ArrayList<>());
  }

  /** {@code MAINLINE('GET')}: VIEW authorization, header, grid. */
  View load(long orgUnitNo, String licence, long fiscalYear, UserContext user, List<UiMessage> after) {
    FileFacts f = dao.file(licence);
    if (!Annual341Rules.viewAuthorized(f, user)) {
      throw new BusinessRuleException(RuleViolation.error(Annual341Rules.LICENCE_NOT_FOUND));
    }
    String org = Long.toString(orgUnitNo);
    Header h = new Header(org, licence, Long.toString(fiscalYear), nv(f.clientAcronym()), nv(f.clientNumber()),
        nv(f.clientLocnCode()), nv(clients.clientName(f.clientNumber())), nv(f.forestRegion()), nv(f.sbFundInd()));
    List<Row> rows = dao.rows(orgUnitNo, licence, fiscalYear);
    List<UiMessage> msgs = new ArrayList<>();
    if (rows.isEmpty()) msgs.add(UiMessage.info(text(Annual341Rules.NO_RECORD)));
    msgs.addAll(after);
    return new View(h, rows, buttons(user, h), msgs);
  }

  Buttons buttons(UserContext user, Header h) {
    return new Buttons(enabled(Annual341Rules.SAVE, user, h), enabled(Annual341Rules.UPDATE, user, h),
        enabled(Annual341Rules.DELETE, user, h));
  }

  private boolean enabled(String action, UserContext user, Header h) {
    return access.can(action) && Annual341Rules.buttonEnabled(user, access.systemAdmin(), h.orgUnitNo(),
        h.clientNumber(), h.sbFundInd());
  }

  // ── Save ──────────────────────────────────────────────────────────────

  /**
   * Save ({@code id} null: a new row) or Save after a row's Update ({@code id} set): the form validators, the
   * button rule, then {@code SAVE} (UPDATE authorization, duplicates, insert / revision-checked update), then the
   * re-GET with "Save successful.".
   */
  @Transactional
  public View save(Long id, SaveRequest r, UserContext user) {
    List<RuleViolation> errors = new ArrayList<>(
        Annual341Rules.criteria(r.orgUnitNo(), r.forestFileId(), r.fiscalYear()));
    StoredRow loaded = id == null ? null : dao.row(id);
    LocalDate today = LocalDate.now(clock);
    errors.addAll(Annual341Rules.saveForm(r, Annual341Rules.lookups(dao), new Annual341Rules.CodeLists(
        codes.list(BASE_CODES), codes.list(TECHNIQUE_CODES), codes.list(METHOD_CODES), codes.list(FUND_CODES)),
        loaded, today));
    throwIfAny(errors);

    long org = Long.parseLong(r.orgUnitNo().trim());
    String licence = Annual341Rules.licence(r.forestFileId());
    long fy = Long.parseLong(r.fiscalYear().trim());
    FileFacts f = dao.file(licence);
    requireButton(id == null ? List.of(Annual341Rules.SAVE) : List.of(Annual341Rules.SAVE, Annual341Rules.UPDATE),
        user, Long.toString(org), f);

    // SAVE → validate: UPDATE authorization, else duplicates (both duplicate messages can show).
    if (!Annual341Rules.updateAuthorized(f, user, Long.toString(org))) {
      throw new BusinessRuleException(RuleViolation.error(Annual341Rules.CANNOT_SAVE_LICENCE));
    }
    Activity a = new Activity(r.baseCode(), Annual341Rules.blankToNull(r.techniqueCode()),
        Annual341Rules.blankToNull(r.methodCode()), r.fundSourceCode(), area(r.area()));
    List<RuleViolation> dups = new ArrayList<>();
    if (dao.summaryDuplicate(licence, fy, a, id)) dups.add(RuleViolation.error(Annual341Rules.SUMM_DUP));
    if (dao.atuDuplicate(licence, fy, a)) dups.add(RuleViolation.error(Annual341Rules.SUMM_DUP_ATU));
    throwIfAny(dups);

    if (id == null) {
      dao.insert(org, licence, fy, a, user.userId());
    } else {
      long rc = r.revisionCount() == null ? -1 : r.revisionCount();
      if (dao.update(id, rc, org, licence, fy, a, user.userId()) != 1) {
        throw new BusinessRuleException(RuleViolation.error(Annual341Rules.MODIFIED_NO_PARAMS));
      }
    }
    return load(org, licence, fy, user, List.of(UiMessage.info(text(Annual341Rules.SAVE_SUCCESS))));
  }

  // ── Delete ────────────────────────────────────────────────────────────

  /**
   * Delete: {@code REMOVE} (id and revision; another row count is the keyed "unexpected" message), then the re-GET
   * of the row's licence / district / fiscal year. Legacy showed no success message.
   */
  @Transactional
  public View delete(long id, long revisionCount, UserContext user) {
    StoredRow row = dao.row(id);
    if (row == null) throw new BusinessRuleException(Annual341Rules.removeFailed(0));
    FileFacts f = dao.file(row.forestFileId());
    requireButton(List.of(Annual341Rules.DELETE), user, Long.toString(row.orgUnitNo()), f);
    int n = dao.delete(id, revisionCount);
    if (n != 1) throw new BusinessRuleException(Annual341Rules.removeFailed(n));
    return load(row.orgUnitNo(), row.forestFileId(), row.fiscalYear(), user, List.of());
  }

  private void requireButton(List<String> actions, UserContext user, String org, FileFacts f) {
    boolean ok = actions.stream().allMatch(access::can) && Annual341Rules.buttonEnabled(user, access.systemAdmin(),
        org, f == null ? "" : f.clientNumber(), f == null ? "" : f.sbFundInd());
    if (!ok) throw new AccessDeniedException("RESULTS341: the button is disabled for this licence");
  }

  /** Oracle {@code TO_NUMBER(p_area)}: a value Java's float check accepted but Oracle would not ("1e3", "2f"). */
  static BigDecimal area(String area) {
    try {
      return new BigDecimal(area.trim());
    } catch (NumberFormatException e) {
      throw new BusinessRuleException(RuleViolation.fieldError("area", "sil.error.usr.numeric.float.type",
          "Area (ha)"));
    }
  }

  private static void throwIfAny(List<RuleViolation> errors) {
    if (!errors.isEmpty()) throw new BusinessRuleException(List.copyOf(errors));
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }

  private static String nv(String s) {
    return s == null ? "" : s;
  }
}
