package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS201 Inbox Search: {@code Results201InboxSrchForm} defaults, {@code forceFormats} and the "Search"
 * validators, {@code Results201InboxSrchAction.handleGet} and {@code RESULTS_201_INBOX_SRCH.MAINLINE('GET')}
 * (docs/legacy/screens.md "RESULTS201 Inbox Search"; plsql-catalog "RESULTS_201_INBOX_SRCH.GET").
 *
 * <p>Server-side (S1): a licensee's client criterion is always their own client (legacy only disabled the
 * field and relied on it for data security); a licensee with no client sees nothing.
 */
@Service
public class Inbox201SearchService {

  static final String CRITERIA_LABELS =
      " Org Unit, Opening Id, Opening Number, Standards ID, or Client Number and Location ";

  private final Inbox201Dao dao;
  private final ClientDao clients;
  private final NamedParameterJdbcTemplate jdbc;
  private final WebadeActions webade;
  private final MessageSource messages;

  public Inbox201SearchService(Inbox201Dao dao, ClientDao clients, NamedParameterJdbcTemplate jdbc,
      WebadeActions webade, MessageSource messages) {
    this.dao = dao;
    this.clients = clients;
    this.jdbc = jdbc;
    this.webade = webade;
    this.messages = messages;
  }

  /** {@code setDefaultValues}: sort T; ministry → their org unit; licensee → their client, locked. */
  public Inbox201Defaults defaults(UserContext user) {
    if (!user.ministry()) {
      String name = user.hasClient() ? clients.clientName(user.clientNumber()) : null;
      return new Inbox201Defaults("", user.clientNumber(), name == null ? "" : name, "T", true);
    }
    return new Inbox201Defaults(user.orgUnitNo() == null ? "" : user.orgUnitNo().toString(), "", "", "T", false);
  }

  @Transactional(readOnly = true)
  public Inbox201SearchResult search(Inbox201SearchRequest r, UserContext user) {
    boolean licensee = !user.ministry();
    String clientNumber = licensee ? user.clientNumber() : ClientField.resolve(jdbc, r.clientNumber());
    String locn = r.clientLocnCode().trim();
    OpeningNumber.Parts parts = OpeningNumber.format(r.openingNumber1(), r.openingNumber2(),
        r.openingNumber3(), r.openingNumber4());
    validate(r, parts, clientNumber, locn);

    Inbox201ButtonRules.Caller caller = caller(user, r.preapproved());
    String approveSelected = Inbox201ButtonRules.SCREEN + "/Approve Selected";
    if (licensee && !user.hasClient()) {
      // S1: fail closed rather than run the search unrestricted.
      return new Inbox201SearchResult(List.of(), r.preapproved(), webade.can(approveSelected), "",
          List.of(UiMessage.info(text("results.web.error.usr.noRecord"))));
    }
    Inbox201Dao.Criteria c = criteria(r, parts, clientNumber, locn, user);
    List<Inbox201Row> rows = dao.search(c).stream()
        .map(row -> row.withActions(Inbox201ButtonRules.actions(row, caller)))
        .toList();
    String clientName = clientNumber == null || clientNumber.isBlank() || ClientField.UNKNOWN.equals(clientNumber)
        ? "" : nz(clients.clientName(clientNumber));
    List<UiMessage> info = rows.isEmpty() ? List.of(UiMessage.info(text("results.web.error.usr.noRecord")))
        : List.of();
    return new Inbox201SearchResult(rows, r.preapproved(), webade.can(approveSelected), clientName, info);
  }

  /** The current caller for the button rules. */
  public Inbox201ButtonRules.Caller caller(UserContext user, boolean bulkMode) {
    Set<String> roles = RequestUtil.getCanonicalRoles();
    String org = user.orgUnitNo() == null ? "" : user.orgUnitNo().toString();
    return new Inbox201ButtonRules.Caller(webade::can, roles.contains(ResultsRoles.SYSTEM_ADMIN),
        roles.contains(ResultsRoles.PREVIEW), org, org.isEmpty() ? Set.of() : Set.of(org), bulkMode);
  }

  /** The legacy GET parameters after {@code forceFormats} (licence, CP, TM, CB upper-cased; parts formatted). */
  static Inbox201Dao.Criteria criteria(Inbox201SearchRequest r, OpeningNumber.Parts p, String clientNumber,
      String locn, UserContext user) {
    String p1 = blankToNull(p.p1());
    String p3 = blankToNull(p.p3());
    return new Inbox201Dao.Criteria(
        user.ministry() ? "M" : "L",
        user.effectiveRole(),
        r.orgUnitNo().isBlank() ? null : Long.valueOf(r.orgUnitNo().trim()),
        r.openingId().isEmpty() ? null : Long.valueOf(r.openingId()),
        p1 == null ? null : blankToNull(substr(p1, 0, 3)),
        p1 == null ? null : blankToNull(substr(p1, 3, 4)),
        blankToNull(p.p2()),
        p3 == null ? null : blankToNull(substr(p3, 0, 1)),
        p3 == null ? null : blankToNull(substr(p3, 2, 3)),
        blankToNull(p.p4()),
        blankToNull(r.statusCode()),
        blankToNull(clientNumber),
        blankToNull(locn),
        blankToNull(r.licenceNo().toUpperCase(Locale.ROOT)),
        blankToNull(r.cuttingPermitId().toUpperCase(Locale.ROOT)),
        blankToNull(r.timberMark().toUpperCase(Locale.ROOT)),
        blankToNull(r.cutBlockId().toUpperCase(Locale.ROOT)),
        blankToNull(r.licenseeOpeningId()),
        blankToNull(r.xmlFileName()),
        r.standardsId().isEmpty() ? null : Long.valueOf(r.standardsId()),
        r.preapproved(),
        r.sortBy());
  }

  /** The "Search" validators, in legacy order (initValidators). */
  void validate(Inbox201SearchRequest r, OpeningNumber.Parts parts, String clientNumber, String locn) {
    Violations v = new Violations();
    v.add(ClientField.validate(jdbc, clientNumber, locn));
    v.add(LegacyValidators.integer("openingId", r.openingId(), " Opening ID ", false, true));
    v.add(mandatoryFields(r, parts, clientNumber, locn));
    v.add(LegacyValidators.integer("standardsId", r.standardsId(), " Standards ID ", false, true));
    v.add(noApp(r.statusCode()));
    if (!r.orgUnitNo().isBlank() && !r.orgUnitNo().trim().matches("\\d+")) {
      v.add(RuleViolation.fieldError("orgUnitNo", "sil.error.usr.invalid.value", "Org Unit"));
    }
    v.throwIfAny();
  }

  /**
   * {@code mandatoryFields}: client and location blank and org unit, standards id, opening id and all four
   * opening-number parts blank. The message says "two criteria"; the code only requires one (Notes 8).
   */
  static RuleViolation mandatoryFields(Inbox201SearchRequest r, OpeningNumber.Parts parts, String client,
      String locn) {
    boolean clientBlank = (client == null || client.isBlank()) && locn.isBlank();
    if (clientBlank && r.orgUnitNo().isBlank() && r.standardsId().isBlank() && r.openingId().isBlank()
        && parts.p1().isBlank() && parts.p2().isBlank() && parts.p3().isBlank() && parts.p4().isBlank()) {
      return RuleViolation.error("results.web.error.user.searchCriteriaRequired", CRITERIA_LABELS);
    }
    return null;
  }

  /** {@code noApp}: APP is not an inbox status. */
  static RuleViolation noApp(String status) {
    return "APP".equals(status) ? RuleViolation.fieldError("statusCode", "results.web.error.usr.entry.not.allowed")
        : null;
  }

  private static String substr(String s, int from, int to) {
    if (s.length() <= from) return "";
    return s.substring(from, Math.min(to, s.length()));
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s;
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }
}
