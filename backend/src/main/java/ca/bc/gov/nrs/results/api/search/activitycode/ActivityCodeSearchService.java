package ca.bc.gov.nrs.results.api.search.activitycode;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SIL67 Activity Code Search: Sil67ActivityCodeSearchForm validation
 * (RequiredFieldValidator on Base) and SIL_67_ACTVTY_CODE_SEARCH_V002.GET
 * (nr-mof-db PACKAGE_BODIES V9.01065). Also the activity-code lookup
 * (legacy searchMethod / searchActivityCode sub-search).
 */
@Service
public class ActivityCodeSearchService {

  static final String FROM_WHERE = " FROM the.silv_base_code sbc, the.silv_technique_code stc,"
      + " the.silv_method_code smc, the.silv_activity_xref sax"
      + " WHERE UPPER(sax.silv_base_code) LIKE NVL(UPPER(:base), '%')"
      + " AND sbc.silv_base_code = sax.silv_base_code"
      + " AND stc.silv_technique_code(+) = sax.silv_technique_code"
      + " AND smc.silv_method_code(+) = sax.silv_method_code";

  static final String SELECT = "SELECT sax.silv_base_code, sax.silv_technique_code, sax.silv_method_code,"
      + " sax.silv_activity_measurement_code,"
      + " sbc.description||DECODE(stc.description, NULL, NULL, '/')||stc.description"
      + "||DECODE(smc.description, NULL, NULL, '/')||smc.description description" + FROM_WHERE
      // Legacy order; the measurement code is added only to make paging stable.
      + " ORDER BY NVL(sax.silv_base_code, '1'), NVL(sax.silv_technique_code, '1'), NVL(sax.silv_method_code, '1'),"
      + " sax.silv_activity_measurement_code"
      + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY";

  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public ActivityCodeSearchService(NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.jdbc = jdbc;
    this.messages = messages;
  }

  @Transactional(readOnly = true)
  public PagedResult<ActivityCodeSearchRow> search(ActivityCodeSearchRequest r, int page) {
    Violations v = new Violations();
    // RequiredFieldValidator: only an empty value fails (no trim).
    if (r.silvBaseCode().isEmpty()) {
      v.add(RuleViolation.fieldError("silvBaseCode", "sil.error.usr.required", "Base"));
    }
    v.throwIfAny();

    MapSqlParameterSource p = new MapSqlParameterSource("base", r.silvBaseCode());
    Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM_WHERE, p, Long.class);
    long n = total == null ? 0 : total;
    int safePage = Math.max(0, page);
    List<ActivityCodeSearchRow> rows = n == 0 ? List.of() : jdbc.query(SELECT,
        p.addValue("offset", safePage * PagedResult.LEGACY_PAGE_SIZE).addValue("size", PagedResult.LEGACY_PAGE_SIZE),
        (rs, i) -> new ActivityCodeSearchRow(rs.getString("silv_base_code"), rs.getString("silv_technique_code"),
            rs.getString("silv_method_code"), rs.getString("silv_activity_measurement_code"),
            rs.getString("description")));
    // Zero rows is a confirmation on this screen (Sil67ActivityCodeSearchAction.handleGet).
    List<UiMessage> msgs = n == 0
        ? List.of(UiMessage.info(messages.getMessage("sil.web.error.usr.noRecord", null, "No records found.",
            Locale.CANADA)))
        : List.of();
    return new PagedResult<>(rows, safePage, PagedResult.LEGACY_PAGE_SIZE, n, msgs);
  }
}
