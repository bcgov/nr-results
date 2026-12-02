package ca.bc.gov.nrs.results.api.search.objective;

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
 * RESULTS120 Objective Search: Results120ObjectiveSearchAction (no validators)
 * and RESULTS_120_OBJECTIVE_SEARCH.GET (nr-mof-db PACKAGE_BODIES V9.00788).
 * No expiry filtering, as legacy.
 */
@Service
public class ObjectiveSearchService {

  /** The legacy cursor's FROM/WHERE: LIKE on the base, so a blank base lists every pair. */
  static final String FROM_WHERE = " FROM the.silv_base_objective_xref sbo, the.silv_base_code sbc, the.silv_objective_code soc"
      + " WHERE UPPER(sbo.silv_base_code) LIKE NVL(UPPER(:base), '%')"
      + " AND sbc.silv_base_code = sbo.silv_base_code"
      + " AND soc.silv_objective_code = sbo.silv_objective_code";

  static final String SELECT = "SELECT sbo.silv_base_code, sbo.silv_objective_code,"
      + " sbc.description || ' / ' || soc.description description"
      + FROM_WHERE
      // Legacy had no ORDER BY (database order); the xref key makes paging stable.
      + " ORDER BY sbo.silv_base_code, sbo.silv_objective_code"
      + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY";

  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public ObjectiveSearchService(NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.jdbc = jdbc;
    this.messages = messages;
  }

  @Transactional(readOnly = true)
  public PagedResult<ObjectiveSearchRow> search(ObjectiveSearchRequest r, int page) {
    MapSqlParameterSource p = new MapSqlParameterSource()
        .addValue("base", r.silvBaseCode().isEmpty() ? null : r.silvBaseCode());
    Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM_WHERE, p, Long.class);
    long n = total == null ? 0 : total;
    int safePage = Math.max(0, page);
    List<ObjectiveSearchRow> rows = n == 0 ? List.of() : jdbc.query(SELECT,
        p.addValue("offset", safePage * PagedResult.LEGACY_PAGE_SIZE).addValue("size", PagedResult.LEGACY_PAGE_SIZE),
        (rs, i) -> new ObjectiveSearchRow(rs.getString("silv_base_code"), rs.getString("silv_objective_code"),
            rs.getString("description")));
    // Zero rows: a confirmation (Results120ObjectiveSearchAction.handleGet).
    List<UiMessage> msgs = n == 0
        ? List.of(UiMessage.info(messages.getMessage("results.web.error.usr.noRecord", null, "No records found.", Locale.CANADA)))
        : List.of();
    return new PagedResult<>(rows, safePage, PagedResult.LEGACY_PAGE_SIZE, n, msgs);
  }
}
