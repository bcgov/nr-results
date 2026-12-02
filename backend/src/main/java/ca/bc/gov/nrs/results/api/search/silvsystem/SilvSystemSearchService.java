package ca.bc.gov.nrs.results.api.search.silvsystem;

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
 * SIL35 Silviculture System Search: Sil35SilvSysSrchAction (no criteria, no
 * validators; the list loads on every display) and
 * SIL_35_SILV_SYS_SRCH_V002.GET (nr-mof-db PACKAGE_BODIES V9.01057; legacy
 * packagemap.xml maps the bean to the V002 package).
 */
@Service
public class SilvSystemSearchService {

  /** The legacy cursor's FROM/WHERE, unchanged (variant is an outer join). */
  static final String FROM_WHERE = " FROM the.silv_system_code ssc, the.silv_system_variant_code ssvc,"
      + " the.silv_cut_phase_code scpc, the.silv_system_xref ssx"
      + " WHERE ssc.silv_system_code = ssx.silv_system_code"
      + " AND ssvc.silv_system_variant_code(+) = ssx.silv_system_variant_code"
      + " AND scpc.silv_cut_phase_code = ssx.silv_cut_phase_code";

  static final String SELECT = "SELECT ssx.silv_system_code, ssx.silv_system_variant_code, ssx.silv_cut_phase_code,"
      + " ssc.description || ' / ' || ssvc.description || DECODE(ssvc.description, NULL, NULL, ' / ')"
      + " || scpc.description description"
      + FROM_WHERE
      // Legacy order; the xref key is unique, so paging is stable.
      + " ORDER BY ssx.silv_system_code, ssx.silv_system_variant_code, ssx.silv_cut_phase_code"
      + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY";

  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public SilvSystemSearchService(NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.jdbc = jdbc;
    this.messages = messages;
  }

  @Transactional(readOnly = true)
  public PagedResult<SilvSystemSearchRow> search(int page) {
    MapSqlParameterSource p = new MapSqlParameterSource();
    Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM_WHERE, p, Long.class);
    long n = total == null ? 0 : total;
    int safePage = Math.max(0, page);
    List<SilvSystemSearchRow> rows = n == 0 ? List.of() : jdbc.query(SELECT,
        p.addValue("offset", safePage * PagedResult.LEGACY_PAGE_SIZE).addValue("size", PagedResult.LEGACY_PAGE_SIZE),
        (rs, i) -> new SilvSystemSearchRow(rs.getString("silv_system_code"), rs.getString("silv_system_variant_code"),
            rs.getString("silv_cut_phase_code"), rs.getString("description")));
    // Zero rows: a confirmation (UserMessage.confirmation), not an error.
    List<UiMessage> msgs = n == 0
        ? List.of(UiMessage.info(messages.getMessage("sil.web.error.usr.noRecord", null, "No records found.", Locale.CANADA)))
        : List.of();
    return new PagedResult<>(rows, safePage, PagedResult.LEGACY_PAGE_SIZE, n, msgs);
  }
}
