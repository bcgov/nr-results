package ca.bc.gov.nrs.results.api.search.opening;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SIL56 Opening Tenure Search: legacy {@code Sil56OpenTenSrchForm} validation
 * and formatting, {@code Sil56OpenTenSrchAction.handleGet}, and the package
 * call (docs/legacy/screens.md "SIL56 Opening Tenure Search").
 */
@Service
public class OpeningSearchService {

  /** Legacy header.jsp maxRecords: default 50 rows per page; UI may request 1..100. */
  public static final int PAGE_SIZE = 50;
  public static final int MAX_PAGE_SIZE = 100;

  static final Set<String> DATE_TYPES = Set.of("", "Disturbance", "Regen Delay", "Free Growing", "Update");

  private final OpeningSearchDao dao;
  private final ClientDao clients;
  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public OpeningSearchService(OpeningSearchDao dao, ClientDao clients, NamedParameterJdbcTemplate jdbc,
      MessageSource messages) {
    this.dao = dao;
    this.clients = clients;
    this.jdbc = jdbc;
    this.messages = messages;
  }

  /**
   * Defaults for a fresh (menu) render and for Clear ({@code setDefaults()}):
   * sort by opening; a user with a client gets their client and its name
   * (legacy form rule: client locations &gt; 0 means licensee defaults); otherwise
   * a ministry user gets their org unit. {@code clientLocked} is the JSP rule
   * (not a ministry user), which disables the client number field.
   */
  public OpeningSearchDefaults defaults(UserContext user) {
    if (user.hasClient()) {
      String name = clients.clientName(user.clientNumber());
      return new OpeningSearchDefaults("", user.clientNumber(), name == null ? "" : name, "O", !user.ministry());
    }
    return new OpeningSearchDefaults(user.orgUnitNo() == null ? "" : user.orgUnitNo().toString(), "", "", "O",
        !user.ministry());
  }

  @Transactional(readOnly = true)
  public OpeningSearchResponse search(OpeningSearchRequest r, int page, UserContext user) {
    return search(r, page, PAGE_SIZE, user);
  }

  @Transactional(readOnly = true)
  public OpeningSearchResponse search(OpeningSearchRequest r, int page, int size, UserContext user) {
    boolean licensee = !user.ministry();
    // A licensee's client field is locked to their own client (the JSP disabled it).
    String clientNumber = licensee ? user.clientNumber() : ClientField.resolve(jdbc, r.clientNumber());
    String locn = r.clientLocnCode().trim();
    // DBEntryForm.validate() ran forceFormats() before the validators, so they see formatted parts.
    OpeningNumber.Parts parts = OpeningNumber.format(r.openingNumber1(), r.openingNumber2(), r.openingNumber3(),
        r.openingNumber4());
    validate(r, parts, clientNumber, locn);
    String[] dates = datesFor(r);

    // Register S3: legacy never passed p_user_client_number, so a licensee searching by
    // Opening ID saw other licensees' openings. The client is now always enforced.
    String userClient = licensee ? user.clientNumber() : null;
    OpeningSearchDao.Criteria c = new OpeningSearchDao.Criteria(
        r.orgUnitNo().isBlank() ? null : Long.valueOf(r.orgUnitNo().trim()),
        userClient != null ? userClient : clientNumber, locn, userClient,
        parts.p1(), parts.p2(), parts.p3(), parts.p4(),
        r.forestFileId().toUpperCase(), r.openingId().isBlank() ? null : Long.valueOf(r.openingId()),
        r.licenseeOpeningId(), r.cuttingPermitId().toUpperCase(), r.timberMark().toUpperCase(),
        r.cutBlockId().toUpperCase(), r.blockStatus(), r.openCategoryCode(), r.openingStatusCode(), r.dateType(),
        LegacyValidators.parse(dates[0]), LegacyValidators.parse(dates[1]),
        r.includeOtherViewableCategories(), "L".equals(r.sortBy()) ? "L" : "O",
        r.sortField(), r.sortDir());

    String effectiveClient = c.clientNumber();
    String clientName = effectiveClient == null || effectiveClient.isEmpty() ? "" : nz(clients.clientName(effectiveClient));

    long total = dao.count(c);
    int safePage = Math.max(0, page);
    int safeSize = Math.max(1, Math.min(MAX_PAGE_SIZE, size));
    List<OpeningSearchRow> rows = total == 0 ? List.of() : dao.page(c, safePage * safeSize, safeSize);

    List<String> info = new ArrayList<>();
    if (!r.openingId().isBlank()) info.add(text("sil.web.warning.search.criteria.ignored.opening"));
    if (total == 0) info.add(text("sil.web.error.usr.noRecord"));
    return new OpeningSearchResponse(rows, safePage, safeSize, total, clientName, info);
  }

  /** The validators legacy registered for "Search", in order (Sil56OpenTenSrchForm.initValidators). */
  void validate(OpeningSearchRequest r, OpeningNumber.Parts parts, String clientNumber, String locn) {
    Violations v = new Violations();
    v.add(clientField(clientNumber, locn));
    v.add(OpeningNumber.validate(parts.p1(), parts.p2(), parts.p3(), parts.p4(), "Opening", true, false));
    v.add(searchCriteria(r, parts));
    v.add(LegacyValidators.integer("openingId", r.openingId(), "Opening Id", false, true));
    v.add(LegacyValidators.yearInRange("dateTo", r.dateTo(), "Date To Year"));
    v.add(LegacyValidators.yearInRange("dateFrom", r.dateFrom(), "Date From Year"));
    // Date validators on the 8 bean fields: only the pair for the chosen date type is set.
    String[] d = datesFor(r);
    boolean update = "Update".equals(r.dateType());
    String fromLabel = update ? "Update Date From" : "Date From";
    String toLabel = update ? "Update Date To" : "Date To";
    v.add(LegacyValidators.date("dateFrom", d[0], "sil.error.usr.date.format.general", fromLabel, "YYYY-MM-DD", false));
    v.add(LegacyValidators.date("dateTo", d[1], "sil.error.usr.date.format.general", toLabel, "YYYY-MM-DD", false));
    v.add(LegacyValidators.dateLessOrEqual("dateTo", d[0], d[1], "sil.error.usr.field.lessthanequal", fromLabel, toLabel));
    v.add(dateType(r));
    if (!r.orgUnitNo().isBlank() && !r.orgUnitNo().trim().matches("\\d+")) {
      v.add(RuleViolation.fieldError("orgUnitNo", "sil.error.usr.invalid.value", "Org Unit"));
    }
    if (!DATE_TYPES.contains(r.dateType())) {
      v.add(RuleViolation.fieldError("dateType", "sil.error.usr.invalid.value", "Date Type"));
    }
    v.throwIfAny();
  }

  /** setDates(): the From/To boxes fill the bean pair for the chosen date type only. */
  static String[] datesFor(OpeningSearchRequest r) {
    return switch (r.dateType()) {
      case "Disturbance", "Regen Delay", "Free Growing", "Update" -> new String[] {r.dateFrom(), r.dateTo()};
      default -> new String[] {"", ""};
    };
  }

  /** searchCriteria: at least one of the listed criteria (legacy's message said two; the code counts one, M5). */
  static RuleViolation searchCriteria(OpeningSearchRequest r, OpeningNumber.Parts parts) {
    int n = 0;
    for (String s : List.of(parts.p1(), parts.p2(), parts.p3(), parts.p4(),
        r.openingId(), r.licenseeOpeningId(), r.timberMark(), r.forestFileId())) {
      if (!s.isEmpty()) n++;
    }
    if (!r.dateType().isEmpty()) {
      if (!r.dateFrom().isEmpty()) n++;
      if (!r.dateTo().isEmpty()) n++;
    }
    return n < 1 ? RuleViolation.error("results.web.error.user.searchCriteriaRequired",
        "Opening, Licence No, Timber Mark, Date Type & Date Range, Opening ID or Licensee Opening ID") : null;
  }

  static RuleViolation dateType(OpeningSearchRequest r) {
    boolean noType = r.dateType().isEmpty();
    if (noType && !r.dateFrom().isEmpty()) {
      return RuleViolation.fieldError("dateType", "sil.error.usr.mandatory", "Date Type", "Date From", "entered");
    }
    if (noType && !r.dateTo().isEmpty()) {
      return RuleViolation.fieldError("dateType", "sil.error.usr.mandatory", "Date Type", "Date To", "entered");
    }
    if (!noType && (r.dateTo().isEmpty() || r.dateFrom().isEmpty())) {
      return RuleViolation.fieldError("dateFrom", "sil.error.usr.mandatory", "Date From / To", "Date Type", "entered");
    }
    return null;
  }

  /** Sil30ValidatingClientDisplayField on Search (shared: validation/ClientField). */
  RuleViolation clientField(String client, String locn) {
    return ClientField.validate(jdbc, client, locn);
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
