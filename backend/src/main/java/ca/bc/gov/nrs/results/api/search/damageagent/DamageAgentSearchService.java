package ca.bc.gov.nrs.results.api.search.damageagent;

import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS125 Damage Agent Search: Results125DamageAgentSrchForm.forceFormats
 * (upper-cases both criteria; no validators) and
 * RESULTS_125_DAMAGE_AGENT_SRCH.GET (nr-mof-db PACKAGE_BODIES V9.00789).
 * A typed {@code %} or {@code _} acts as a LIKE wildcard, as legacy.
 */
@Service
public class DamageAgentSearchService {

  /** The legacy cursor's WHERE: code prefix, description contains; blank criteria match all. */
  static final String FROM_WHERE = " FROM the.silv_damage_agent_code"
      + " WHERE ((UPPER(silv_damage_agent_code) LIKE UPPER(:code) || '%') OR (:code IS NULL))"
      + " AND ((UPPER(description) LIKE '%' || UPPER(:description) || '%') OR (:description IS NULL))";

  static final String SELECT = "SELECT silv_damage_agent_code silv_damage_agent_cd,"
      + " silv_damage_agent_code || ' - ' || description description"
      + FROM_WHERE
      // Legacy had no ORDER BY (database order); the code (the key) makes paging stable.
      + " ORDER BY silv_damage_agent_code"
      + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY";

  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public DamageAgentSearchService(NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.jdbc = jdbc;
    this.messages = messages;
  }

  @Transactional(readOnly = true)
  public PagedResult<DamageAgentSearchRow> search(DamageAgentSearchRequest r, int page) {
    // forceFormats: upper-case each criterion that has a value. The value is
    // otherwise passed as typed (Oracle treats '' as NULL, so blank = no criterion).
    MapSqlParameterSource p = new MapSqlParameterSource()
        .addValue("code", upperOrNull(r.damageAgentCode()))
        .addValue("description", upperOrNull(r.description()));
    Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM_WHERE, p, Long.class);
    long n = total == null ? 0 : total;
    int safePage = Math.max(0, page);
    List<DamageAgentSearchRow> rows = n == 0 ? List.of() : jdbc.query(SELECT,
        p.addValue("offset", safePage * PagedResult.LEGACY_PAGE_SIZE).addValue("size", PagedResult.LEGACY_PAGE_SIZE),
        (rs, i) -> new DamageAgentSearchRow(rs.getString("silv_damage_agent_cd"), rs.getString("description")));
    // Zero rows: a confirmation (Results125DamageAgentSrchAction.handleGet).
    List<UiMessage> msgs = n == 0
        ? List.of(UiMessage.info(messages.getMessage("results.web.error.usr.noRecord", null, "No records found.", Locale.CANADA)))
        : List.of();
    return new PagedResult<>(rows, safePage, PagedResult.LEGACY_PAGE_SIZE, n, msgs);
  }

  static String upperOrNull(String s) {
    return s == null || s.isEmpty() ? null : s.toUpperCase(Locale.ROOT);
  }
}
