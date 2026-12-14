package ca.bc.gov.nrs.results.api.search.activity;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS105 Activity Search (and its "Activity Search and Select" mode):
 * legacy {@code Results105ActivitySearchForm} (forceFormats, initValidators,
 * setDefaults), {@code Results105ActivitySearchAction.handleGet} and
 * RESULTS_105_ACTIVITY_SEARCH.GET (docs/legacy/screens.md "RESULTS105").
 *
 * <p>The select mode's ASSIGN_ACTIVITIES write belongs to the caller
 * (RESULTS525 Maintain Project); this service only searches.
 */
@Service
public class ActivitySearchService {

  private final ActivitySearchDao dao;
  private final ClientDao clients;
  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public ActivitySearchService(ActivitySearchDao dao, ClientDao clients, NamedParameterJdbcTemplate jdbc,
      MessageSource messages) {
    this.dao = dao;
    this.clients = clients;
    this.jdbc = jdbc;
    this.messages = messages;
  }

  /**
   * Normal-mode {@code setDefaults()}: Activity Status B, Results Indicator R,
   * sort O, the user's org unit only when it is a district
   * (Results105FieldManager.getDefaultOrgUnit), and the user's client and its
   * name when they have one. The client field is disabled for non-ministry users.
   */
  public ActivitySearchDefaults defaults(UserContext user) {
    String org = "D".equals(user.orgLevel()) && user.orgUnitNo() != null ? user.orgUnitNo().toString() : "";
    String name = user.hasClient() ? nz(clients.clientName(user.clientNumber())) : "";
    return new ActivitySearchDefaults(org, user.clientNumber(), name, "B", "R", "O", !user.ministry());
  }

  @Transactional(readOnly = true)
  public ActivitySearchResponse search(ActivitySearchRequest r, int page, UserContext user) {
    // The client number field is disabled for non-ministry users: their session value (their client) is used.
    String client = user.ministry() ? ClientField.resolve(jdbc, r.clientNumber()) : user.clientNumber();
    String locn = r.clientLocnCode().trim();
    Formatted f = forceFormats(r);
    validate(r, f, client, locn);

    // PL/SQL: IF p_user_client_number IS NOT NULL THEN p_client_number := NVL(p_client_number, p_user_client_number)
    String userClient = user.clientNumber();
    String effectiveClient = !userClient.isEmpty() && client.isEmpty() ? userClient : client;

    ActivitySearchDao.Criteria c = new ActivitySearchDao.Criteria(
        r.orgUnit().isEmpty() ? null : Long.valueOf(r.orgUnit().trim()), r.distAdminZone(), effectiveClient, locn,
        !userClient.isEmpty(), r.silvBaseCode(), r.silvTechniqueCode(), r.silvMethodCode(), f.projectId(),
        projectYear(f.projectId()), parseOrNull(r.planCompDateFrom()), parseOrNull(r.planCompDateTo()),
        r.activityStatusInd(), r.resultsInd(), f.parts().p1(), f.parts().p2(), f.parts().p3(), f.parts().p4(),
        f.licenseeNo(), r.openingId(), f.licenseeOpeningId(), f.cuttingPermit(), f.timberMark(), r.actFundSrceCode(),
        f.cutBlockId(), r.fiaProjectId(), r.openCategoryCode(), r.includeOtherViewableCategories(),
        r.selectMode() ? Long.valueOf(r.silvicultureProjectId().trim()) : null, r.sort().isEmpty() ? "O" : r.sort());

    String clientName = effectiveClient.isEmpty() ? "" : nz(clients.clientName(effectiveClient));
    long total = dao.count(c);
    int safePage = Math.max(0, page);
    List<ActivitySearchRow> rows = total == 0 ? List.of()
        : dao.page(c, safePage * PagedResult.LEGACY_PAGE_SIZE, PagedResult.LEGACY_PAGE_SIZE);
    List<UiMessage> msgs = total == 0 ? List.of(UiMessage.info(text("results.web.error.usr.noRecord"))) : List.of();
    return new ActivitySearchResponse(rows, safePage, PagedResult.LEGACY_PAGE_SIZE, total, clientName, msgs);
  }

  /** The values forceFormats() changed before validation and the package call. */
  record Formatted(OpeningNumber.Parts parts, String projectId, String licenseeNo, String cuttingPermit,
      String cutBlockId, String timberMark, String licenseeOpeningId) {}

  static Formatted forceFormats(ActivitySearchRequest r) {
    return new Formatted(
        OpeningNumber.format(r.openingPart1(), r.openingPart2(), r.openingPart3(), r.openingPart4()),
        r.projectId().toUpperCase(), r.licenseeNo().toUpperCase(), r.cuttingPermit().toUpperCase(),
        r.cutBlockId().toUpperCase(), r.timberMark().toUpperCase(), r.licenseeOpeningId().toUpperCase());
  }

  /** The validators legacy registered for "Search", in order (Results105ActivitySearchForm.initValidators). */
  void validate(ActivitySearchRequest r, Formatted f, String client, String locn) {
    Violations v = new Violations();
    v.add(clientField(client, locn));
    v.add(searchCriteria(r, f));
    // Register M2: legacy passed the labels swapped ("Date To must be less than or equal to Date From.").
    v.add(LegacyValidators.dateLessOrEqual("planCompDateTo", r.planCompDateFrom(), r.planCompDateTo(),
        "sil.error.usr.field.lessthanequal", "Date From", "Date To"));
    v.add(LegacyValidators.date("planCompDateTo", r.planCompDateTo(), "sil.error.usr.date.format.general", "Date To",
        "YYYY-MM-DD", false));
    v.add(LegacyValidators.date("planCompDateFrom", r.planCompDateFrom(), "sil.error.usr.date.format.general",
        "Date From", "YYYY-MM-DD", false));
    v.add(yearRange("planCompDateTo", r.planCompDateTo(), "Date To Year"));
    v.add(yearRange("planCompDateFrom", r.planCompDateFrom(), "Date From Year"));
    OpeningNumber.Parts parts = f.parts();
    v.add(OpeningNumber.validate(parts.p1(), parts.p2(), parts.p3(), parts.p4(), "Opening", true, false));
    v.add(LegacyValidators.integer("openingId", r.openingId(), "Opening ID", false, false));
    v.add(LegacyValidators.integer("fiaProjectId", r.fiaProjectId(), "Intra-agency No", false, false));
    v.add(projectId(f.projectId(), "Project Id - Search Field"));
    // Not legacy checks: the package concatenated these unquoted into its SQL; they come from a dropdown
    // or the calling screen, so only a tampered request fails here.
    if (!r.orgUnit().isEmpty() && !r.orgUnit().trim().matches("\\d{1,15}")) {
      v.add(RuleViolation.fieldError("orgUnit", "sil.error.usr.invalid.value", "Org Unit"));
    }
    if (r.selectMode() && !r.silvicultureProjectId().trim().matches("\\d{1,15}")) {
      v.add(RuleViolation.fieldError("silvicultureProjectId", "sil.error.usr.invalid.value", "Project"));
    }
    v.throwIfAny();
  }

  /**
   * searchCriteria (Results105ActivitySearchForm:56-100). Select mode also
   * accepts the org unit, which the project always supplies. Legacy's message
   * says "minimum of two criteria"; the code counts one (M5).
   */
  static RuleViolation searchCriteria(ActivitySearchRequest r, Formatted f) {
    OpeningNumber.Parts o = f.parts();
    boolean any = !o.p1().isEmpty() || !o.p2().isEmpty() || !o.p3().isEmpty() || !o.p4().isEmpty()
        || !f.licenseeNo().isEmpty() || !f.timberMark().isEmpty() || !r.openingId().isEmpty()
        || !f.projectId().isEmpty();
    if (r.selectMode()) {
      return any || !r.orgUnit().isEmpty() ? null : RuleViolation.error(
          "results.web.error.user.searchCriteriaRequired", "Org Unit, Opening, Licence No, Timber Mark, Opening Id or Project ID");
    }
    return any ? null : RuleViolation.error(
        "results.web.error.user.searchCriteriaRequired", "Opening, Licence No, Timber Mark, Opening Id or Project ID");
  }

  /**
   * ProjectIdValidator (results/data/validators/ProjectIdValidator.java),
   * pieces split as ProjectBeanKey: base 1-2, year 3-6, org 7-9, sequence 10+.
   */
  static RuleViolation projectId(String key, String label) {
    String base = piece(key, 0, 2);
    String year = piece(key, 2, 6);
    String org = piece(key, 6, 9);
    String seq = key.length() > 9 ? key.substring(9) : "";
    if (!base.isEmpty()) {
      if (base.length() < 2) return RuleViolation.fieldError("projectId", "results.web.error.usr.field.partialProjectId", label);
      if (!all(base, Character::isLetter)) {
        return RuleViolation.fieldError("projectId", "results.web.error.usr.char.type", label + " (Base Code)");
      }
    }
    if (!year.isEmpty()) {
      if (year.length() < 4) return RuleViolation.fieldError("projectId", "results.web.error.usr.field.partialProjectId", label);
      try {
        Integer.parseInt(year);
      } catch (NumberFormatException e) {
        return RuleViolation.fieldError("projectId", "sil.error.usr.numeric.type", label + " (Year)");
      }
    }
    if (!org.isEmpty()) {
      if (org.length() < 3) return RuleViolation.fieldError("projectId", "results.web.error.usr.field.partialProjectId", label);
      if (!all(org, Character::isLetter)) {
        return RuleViolation.fieldError("projectId", "results.web.error.usr.char.type", label + " (Org Unit)");
      }
    }
    if (!seq.isEmpty() && !all(seq, Character::isLetterOrDigit)) {
      return RuleViolation.fieldError("projectId", "sil.error.usr.field.notAlphaNumeric", label + " (Sequence)");
    }
    return null;
  }

  /**
   * The unquoted fiscal-year piece, SUBSTR(id,3,4). Legacy concatenated it
   * as is; when absent (a 1-2 character Project ID such as "PL") the package
   * built invalid SQL and the user saw a system error. Here it binds as NULL,
   * so the search finds nothing.
   */
  static Long projectYear(String projectId) {
    String year = piece(projectId, 2, 6);
    return year.isEmpty() ? null : Long.valueOf(year);
  }

  /** ResultsDateYearValidator: year of a value of 10+ characters must be in [1900,2050]. */
  static RuleViolation yearRange(String field, String value, String label) {
    if (value.isEmpty() || value.length() < 10) return null;
    try {
      int year = Integer.parseInt(value.substring(0, 4));
      if (year < 1900 || year > 2050) {
        return RuleViolation.fieldError(field, "sil.error.usr.field.range", label, "1900", "2050");
      }
    } catch (NumberFormatException e) {
      // caught by the date validator
    }
    return null;
  }

  /** Sil30ValidatingClientDisplayField on Search (shared: validation/ClientField). */
  RuleViolation clientField(String client, String locn) {
    return ClientField.validate(jdbc, client, locn);
  }


  private static LocalDate parseOrNull(String v) {
    return v.isEmpty() ? null : LegacyValidators.parse(v);
  }

  private static String piece(String s, int from, int to) {
    if (s.length() <= from) return "";
    return s.substring(from, Math.min(to, s.length()));
  }

  private static boolean all(String s, java.util.function.IntPredicate p) {
    return s.chars().allMatch(p);
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
