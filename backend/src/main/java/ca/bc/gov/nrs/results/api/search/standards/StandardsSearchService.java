package ca.bc.gov.nrs.results.api.search.standards;

import ca.bc.gov.nrs.results.api.opening.stocking.common.FspIdList;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS501 Standards Search (menus Search &gt; Code Table Search &gt; Standards
 * Search, Admin &gt; Standards Admin, Event Tracking &gt; Standards Search, and the
 * {@code searchStandards} lookup): Results501StdsSrchForm validation and
 * formatting, Results501StdsSrchAction.handleGet, and
 * RESULTS_501_STDS_SRCH.GET (docs/legacy/screens.md "S501").
 *
 * <p>No data-access restriction: any user who may enter the screen sees every
 * matching regime; a licensee's client is only a default criterion.
 */
@Service
public class StandardsSearchService {

  /** Client id placeholder legacy's client field stored for an unknown client (Sil30ClientDisplayField). */

  private final ClientDao clients;
  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public StandardsSearchService(ClientDao clients, NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.clients = clients;
    this.jdbc = jdbc;
    this.messages = messages;
  }

  /** setDefaultValues() (Results501StdsSrchForm.java:307-332); keyed on isMinistryUser, not on having a client. */
  public StandardsSearchDefaults defaults(UserContext user) {
    if (!user.ministry()) {
      String name = user.hasClient() ? clients.clientName(user.clientNumber()) : null;
      return new StandardsSearchDefaults("", user.clientNumber(), nz(name));
    }
    return new StandardsSearchDefaults(user.orgUnitNo() == null ? "" : user.orgUnitNo().toString(), "", "");
  }

  @Transactional(readOnly = true)
  public StandardsSearchResponse search(StandardsSearchRequest request, int page) {
    StandardsSearchRequest r = request.forceFormats();
    // The client field resolved what was typed (number or acronym) when the form was populated.
    String clientNumber = ClientField.resolve(jdbc, r.clientNumber());
    validate(r, clientNumber);

    StandardsSearchQuery.Criteria c = new StandardsSearchQuery.Criteria(
        longOrNull(r.orgUnitNo()), clientNumber, longOrNull(r.standardsRegimeId()), r.standardsRegimeName(),
        longOrNull(r.fspId()), r.defaultInd(), r.standardsObjective(), r.geographicDescription(),
        r.standardsRegimeStatusCode(), r.preferredSpecies(), r.acceptableSpecies(), r.bgcZoneCode(),
        r.bgcSubzoneCode(), r.bgcVariant(), r.bgcPhase(), r.becSiteSeriesCd(), r.becSiteSeriesPhaseCd(),
        r.becSeral());
    StandardsSearchQuery.Query q = StandardsSearchQuery.build(c);

    // p_client_name := sil_get_client_name(p_client_number); forceFormats blanked it with no client.
    String clientName = clientNumber.isEmpty() ? "" : nz(clients.clientName(clientNumber));

    Long total = jdbc.queryForObject("SELECT COUNT(*) FROM (" + q.sql() + ")", q.params(), Long.class);
    long n = total == null ? 0 : total;
    int safePage = Math.max(0, page);
    List<StandardsSearchRow> rows = n == 0 ? List.of() : page(q, safePage);
    List<UiMessage> msgs = n == 0
        // A confirmation on this screen (handleGet: UserMessage.confirmation).
        ? List.of(UiMessage.info(text("results.web.error.usr.noRecord", "No records found.")))
        : List.of();
    PagedResult<StandardsSearchRow> result =
        new PagedResult<>(rows, safePage, PagedResult.LEGACY_PAGE_SIZE, n, msgs);
    return StandardsSearchResponse.of(result, clientNumber, clientName);
  }

  /**
   * The validators legacy registered for "Search", in order
   * (Results501StdsSrchForm.initValidators, :221-230). Each validator or
   * chain adds at most one error; all of them run.
   */
  void validate(StandardsSearchRequest r, String clientNumber) {
    Violations v = new Violations();
    v.add(clientField(clientNumber));
    v.add(searchCriteria(r));
    v.add(becAlphaNumeric(r));
    v.add(becFieldFill(r));
    v.add(LegacyValidators.integer("standardsRegimeId", r.standardsRegimeId(), "Standard ID", false, true));
    v.add(LegacyValidators.integer("fspId", r.fspId(), "FSP ID", false, true));
    // Not in legacy (the value came from a dropdown and was concatenated as a number).
    if (!r.orgUnitNo().isBlank() && !r.orgUnitNo().trim().matches("\\d+")) {
      v.add(RuleViolation.fieldError("orgUnitNo", "sil.error.usr.invalid.value", "Org Unit"));
    }
    v.throwIfAny();
  }

  /**
   * Sil30ValidatingClientDisplayField.validate() with the location fixed blank
   * (this form's container has no location): only the unknown-client case fails.
   */
  static RuleViolation clientField(String clientNumber) {
    if (ClientField.UNKNOWN.equals(clientNumber.trim())) {
      return RuleViolation.fieldError("clientNumber", "sil.web.error.field.client.invalid2", "Client Location");
    }
    return null;
  }

  /**
   * searchCriteria (Results501StdsSrchForm.java:56-85). hasAValue does not
   * trim, so a space counts. The " criteria " argument is unused by the text.
   */
  static RuleViolation searchCriteria(StandardsSearchRequest r) {
    for (String s : List.of(r.clientNumber(), r.orgUnitNo(), r.standardsRegimeId(), r.standardsRegimeName(),
        r.fspId(), r.defaultInd(), r.standardsObjective(), r.preferredSpecies(), r.geographicDescription(),
        r.acceptableSpecies(), r.standardsRegimeStatusCode(), r.bgcZoneCode(), r.bgcSubzoneCode(), r.bgcVariant(),
        r.bgcPhase(), r.becSiteSeriesCd(), r.becSiteSeriesPhaseCd(), r.becSeral())) {
      if (!s.isEmpty()) return null;
    }
    return RuleViolation.error("results.web.error.user.oneSearchCriteriaRequired", " criteria ");
  }

  /**
   * BecValidatorSet "Search" chain (BecValidatorSet.java:60-66,133-142): the
   * first BEC field that is not alphanumeric (trimmed; Character.isLetterOrDigit).
   */
  static RuleViolation becAlphaNumeric(StandardsSearchRequest r) {
    String[][] chain = {
        {"bgcZoneCode", r.bgcZoneCode(), "BGC Zone"},
        {"bgcSubzoneCode", r.bgcSubzoneCode(), "BGC SubZone"},
        {"bgcVariant", r.bgcVariant(), "BGC Variant"},
        {"bgcPhase", r.bgcPhase(), "BGC Phase"},
        {"becSiteSeriesCd", r.becSiteSeriesCd(), "Site Series"},
        {"becSiteSeriesPhaseCd", r.becSiteSeriesPhaseCd(), "Site Series Phase"},
        {"becSeral", r.becSeral(), "Seral"},
    };
    for (String[] f : chain) {
      String value = f[1].trim();
      for (int i = 0; i < value.length(); i++) {
        if (!Character.isLetterOrDigit(value.charAt(i))) {
          return RuleViolation.fieldError(f[0], "sil.error.usr.field.notAlphaNumeric", f[2]);
        }
      }
    }
    return null;
  }

  /** bgcFieldFill (BecValidatorSet.java:69-90): BGC entered left to right. hasAValue does not trim. */
  static RuleViolation becFieldFill(StandardsSearchRequest r) {
    boolean zone = !r.bgcZoneCode().isEmpty();
    boolean subzone = !r.bgcSubzoneCode().isEmpty();
    if (subzone && !zone) {
      return RuleViolation.fieldError("bgcZoneCode", "results.error.usr.bgc.partial.entry", "BGC Fields");
    }
    if ((!r.bgcVariant().isEmpty() || !r.bgcPhase().isEmpty()) && !(zone && subzone)) {
      return RuleViolation.fieldError("bgcZoneCode", "results.error.usr.bgc.partial.entry", "BGC Fields");
    }
    return null;
  }

  

  private List<StandardsSearchRow> page(StandardsSearchQuery.Query q, int page) {
    // Legacy ORDER BY sr.standards_regime_id, src.client_number; fsp_id added so paging is stable.
    String sql = "SELECT " + StandardsSearchQuery.COLUMNS + " FROM (" + q.sql() + ")"
        + " ORDER BY standards_regime_id, client_number, fsp_id"
        + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY";
    MapSqlParameterSource p = q.params()
        .addValue("offset", page * PagedResult.LEGACY_PAGE_SIZE)
        .addValue("size", PagedResult.LEGACY_PAGE_SIZE);
    List<Object[]> raw = jdbc.query(sql, p, (rs, i) -> new Object[] {
        rs.getLong("standards_regime_id"), rs.getString("has_fsp"), rs.getString("standards_regime_name"),
        rs.getObject("fsp_id") == null ? null : rs.getLong("fsp_id"), rs.getString("default_ind"),
        rs.getString("standards_objective"), rs.getString("bgc"), rs.getString("client_number"),
        rs.getString("description"), rs.getString("expiry_date")});
    Map<Long, List<FspXref>> fsps = fspLists(raw.stream().map(o -> (Long) o[0]).distinct().toList());
    List<StandardsSearchRow> rows = new ArrayList<>(raw.size());
    for (Object[] o : raw) {
      Long regimeId = (Long) o[0];
      List<FspXref> list = fsps.getOrDefault(regimeId, List.of());
      String description = (String) o[8];
      rows.add(new StandardsSearchRow(regimeId, (String) o[2], (Long) o[3], (String) o[4], (String) o[5],
          (String) o[6], (String) o[7], description, (String) o[9],
          String.join(",", list.stream().map(x -> Long.toString(x.fspId())).toList()),
          list.stream().map(x -> new StandardsSearchRow.FspLink(Long.toString(x.fspId()), x.amendmentNumber()))
              .toList(),
          // fsp_id_list is non-blank exactly when the regime has an XREF row (has_fsp).
          StandardsSearchRow.detailsReadOnly("Y".equals(o[1]), description)));
    }
    return rows;
  }

  /** One XREF row: an FSP and its latest amendment number ("" when the FSP is missing). */
  record FspXref(long fspId, String amendmentNumber) {}

  /**
   * RESULTS_GET_FSP_ID_LIST / RESULTS_GET_FSP_WITH_AMD_LIST for the given
   * regimes: the cursor took {@code ROWNUM < 5} before its ORDER BY, i.e. the
   * first four XREF rows in access order (the FSPSRX_SR_FK_I index: ROWID
   * within the regime), then sorted them by FSP id. There is one XREF row per
   * FSP amendment referencing the regime, so an FSP can repeat. The amendment
   * is the FSP's MAX(fsp_amendment_number) of any status.
   */
  Map<Long, List<FspXref>> fspLists(List<Long> regimeIds) {
    Map<Long, List<FspXref>> firstFour = new LinkedHashMap<>();
    if (regimeIds.isEmpty()) return firstFour;
    jdbc.query("SELECT x.standards_regime_id, x.fsp_id,"
            + " (SELECT MAX(f.fsp_amendment_number) FROM the.forest_stewardship_plan f WHERE f.fsp_id = x.fsp_id) amd"
            + " FROM the.fsp_standards_regime_xref x WHERE x.standards_regime_id IN (:ids)"
            + " ORDER BY x.standards_regime_id, x.ROWID",
        new MapSqlParameterSource("ids", regimeIds), rs -> {
          firstFour.computeIfAbsent(rs.getLong("standards_regime_id"), k -> new ArrayList<>())
              .add(new FspXref(rs.getLong("fsp_id"), nz(rs.getString("amd"))));
        });
    firstFour.replaceAll((regime, l) -> FspIdList.firstFourSorted(l, FspXref::fspId));
    return firstFour;
  }

  private static Long longOrNull(String s) {
    // Blank after trim: validators accept it; legacy then sent it to the package and failed (ORA-00936).
    return s == null || s.isBlank() ? null : Long.valueOf(s.trim());
  }

  private String text(String key, String fallback) {
    return messages.getMessage(key, null, fallback, Locale.CANADA);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
