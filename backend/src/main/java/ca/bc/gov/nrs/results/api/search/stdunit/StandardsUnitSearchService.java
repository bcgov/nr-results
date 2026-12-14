package ca.bc.gov.nrs.results.api.search.stdunit;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS110 Standards Unit Search: Results110StdUnitSrchForm (setDefaults,
 * forceFormats, initValidators "Search"), Results110StdUnitSrchAction.handleGet
 * and RESULTS_110_STD_UNIT_SRCH.GET (docs/legacy/screens.md "RESULTS110").
 */
@Service
public class StandardsUnitSearchService {

  public static final int PAGE_SIZE = 50;

  private final StandardsUnitSearchDao dao;
  private final ClientDao clients;
  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public StandardsUnitSearchService(StandardsUnitSearchDao dao, ClientDao clients, NamedParameterJdbcTemplate jdbc,
      MessageSource messages) {
    this.dao = dao;
    this.clients = clients;
    this.jdbc = jdbc;
    this.messages = messages;
  }

  /**
   * setDefaults(): org unit and client (with its name) for every user, sort
   * by opening. A ministry user without a client gets a blank client.
   */
  public StandardsUnitSearchDefaults defaults(UserContext user) {
    String name = user.hasClient() ? nz(clients.clientName(user.clientNumber())) : "";
    return new StandardsUnitSearchDefaults(user.orgUnitNo() == null ? "" : user.orgUnitNo().toString(),
        user.clientNumber(), name, "O", !user.ministry());
  }

  @Transactional(readOnly = true)
  public StandardsUnitSearchResponse search(StandardsUnitSearchRequest r, int page, UserContext user) {
    // The JSP disabled the client number for non-ministry users, so it stayed the default (their client).
    String clientNumber = user.ministry() ? ClientField.resolve(jdbc, r.clientNumber()) : user.clientNumber();
    // forceFormats(): opening parts formatted (then trimmed by the bean setters), BEC zone upper /
    // subzone lower, licence / CP / timber mark / block upper. Licensee opening id is left as typed.
    OpeningNumber.Parts f = OpeningNumber.format(r.openingNumber1(), r.openingNumber2(), r.openingNumber3(),
        r.openingNumber4());
    OpeningNumber.Parts parts = new OpeningNumber.Parts(f.p1().trim(), f.p2().trim(), f.p3().trim(), f.p4().trim());
    BecFields bec = r.bec().formatted();
    String licence = r.forestFileId().toUpperCase(Locale.ROOT);

    validate(r, parts, bec, licence, clientNumber);

    StandardsUnitSearchDao.Criteria c = new StandardsUnitSearchDao.Criteria(
        r.orgUnitNo().isEmpty() ? null : Long.valueOf(r.orgUnitNo()),
        clientNumber, r.clientLocnCode(), user.clientNumber(),
        parts.p1(), parts.p2(), parts.p3(), parts.p4(), licence,
        r.openingId().isEmpty() ? null : Long.valueOf(r.openingId()),
        r.licenseeOpeningId(), r.cuttingPermitId().toUpperCase(Locale.ROOT),
        r.timberMark().toUpperCase(Locale.ROOT), r.cutBlockId().toUpperCase(Locale.ROOT),
        r.openCategoryCode(), r.standardsId().isEmpty() ? null : Long.valueOf(r.standardsId()), bec,
        r.dateType(), LegacyValidators.parse(r.dateFrom()), LegacyValidators.parse(r.dateTo()),
        r.includeOtherViewableCategories(), "L".equals(r.sortBy()) ? "L" : "O");

    List<UiMessage> msgs = new ArrayList<>();
    if (!r.standardsId().isEmpty()) {
      msgs.add(UiMessage.info(text("sil.web.warning.search.criteria.ignored.standards_id")));
    }
    long total = dao.count(c);
    int safePage = Math.max(0, page);
    List<StandardsUnitSearchRow> rows = total == 0 ? List.of() : dao.page(c, safePage * PAGE_SIZE, PAGE_SIZE);
    if (total == 0) msgs.add(UiMessage.info(text("results.web.error.usr.noRecord")));
    // The package returned Sil_Get_Client_Name(p_client_number) as the "Name:" shown.
    String clientName = clientNumber.isEmpty() ? "" : nz(clients.clientName(clientNumber));
    return new StandardsUnitSearchResponse(rows, safePage, PAGE_SIZE, total, List.copyOf(msgs), clientName);
  }

  /** The validators registered for "Search", in Results110StdUnitSrchForm.initValidators order. */
  void validate(StandardsUnitSearchRequest r, OpeningNumber.Parts parts, BecFields bec, String licence,
      String clientNumber) {
    Violations v = new Violations();
    v.add(clientField(clientNumber, r.clientLocnCode()));
    v.add(searchCriteria(r, parts, licence));
    v.add(OpeningNumber.validate(parts.p1(), parts.p2(), parts.p3(), parts.p4(), "Opening", true, false));
    v.add(LegacyValidators.dateLessOrEqual("dateFrom", r.dateFrom(), r.dateTo(), "sil.error.usr.field.lessthanequal",
        "Date From", "Date To"));
    v.add(LegacyValidators.date("dateTo", r.dateTo(), "sil.error.usr.date.format.general", "Date To", "YYYY-MM-DD",
        false));
    v.add(LegacyValidators.date("dateFrom", r.dateFrom(), "sil.error.usr.date.format.general", "Date From",
        "YYYY-MM-DD", false));
    v.add(yearInRange("dateTo", r.dateTo(), "Date To Year"));
    v.add(yearInRange("dateFrom", r.dateFrom(), "Date From Year"));
    v.add(typeMandatory(r.dateType(), r.dateTo(), "Date To"));
    v.add(typeMandatory(r.dateType(), r.dateFrom(), "Date From"));
    v.add(LegacyValidators.integer("openingId", r.openingId(), "Opening ID", false, false));
    v.add(LegacyValidators.integer("standardsId", r.standardsId(), "Standards ID", false, false));
    bec.validateForSearch(v);
    // Not a legacy rule: the org unit came from a dropdown; guards the numeric bind.
    if (!r.orgUnitNo().isEmpty() && !r.orgUnitNo().matches("\\d{1,18}")) {
      v.add(RuleViolation.fieldError("orgUnitNo", "sil.error.usr.invalid.value", "Org Unit"));
    }
    v.throwIfAny();
  }

  /** searchCriteria: one of licence, timber mark, opening parts, licensee opening id, opening id, standards id (legacy's message says two; the code counts one, M5). */
  static RuleViolation searchCriteria(StandardsUnitSearchRequest r, OpeningNumber.Parts parts, String licence) {
    boolean none = licence.isEmpty() && r.timberMark().isEmpty() && parts.p1().isEmpty() && parts.p2().isEmpty()
        && parts.p3().isEmpty() && parts.p4().isEmpty() && r.licenseeOpeningId().isEmpty() && r.openingId().isEmpty()
        && r.standardsId().isEmpty();
    return none ? RuleViolation.error("results.web.error.user.searchCriteriaRequired",
        "Opening, Licence No, Opening ID, Standards ID, Timber Mark or Licensee Opening ID") : null;
  }

  /**
   * MandatoryTextFieldValidator(p_data_type, "", dateField, ..., "Date Type", label, bEqual=false):
   * the date is not "" and the type is empty. The condition "" is the third message argument.
   */
  static RuleViolation typeMandatory(String dateType, String date, String dateLabel) {
    if (!date.isEmpty() && dateType.isEmpty()) {
      return RuleViolation.fieldError("dateType", "sil.error.usr.date.compare.required", "Date Type", dateLabel, "");
    }
    return null;
  }

  /** ResultsDateYearValidator: any value of 10 or more characters whose first 4 parse as a year. */
  static RuleViolation yearInRange(String field, String value, String label) {
    if (value.length() < 10) return null;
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

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
