package ca.bc.gov.nrs.results.api.search.client;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import ca.bc.gov.nrs.results.api.validation.OpeningNumber;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SIL21 Client Search: Sil21ClientSearchForm validation and
 * RESULTS_21_CLIENT_SEARCH.GET_CLIENT_SEARCH (nr-mof-db PACKAGE_BODIES
 * V9.00796). No licensee restriction: any client is listed; callers decide
 * what a licensee may pick (docs/legacy/screens.md SIL21).
 */
@Service
public class ClientSearchService {

  static final String FROM_WHERE = " FROM the.client_acronym t1, the.v_client_public t2, the.client_location t3"
      + " WHERE t2.client_number = t1.client_number(+) AND t2.client_number = t3.client_number"
      + " AND (:acronym IS NULL OR t1.client_acronym LIKE UPPER(:acronym || '%'))"
      + " AND (:clientNumber IS NULL OR t2.client_number = :clientNumber)"
      + " AND (:name IS NULL OR UPPER(t2.client_name) LIKE UPPER(:name || '%'))"
      + " AND (:first IS NULL OR UPPER(t2.legal_first_name) LIKE UPPER(:first || '%'))"
      + " AND (:middle IS NULL OR UPPER(t2.legal_middle_name) LIKE UPPER(:middle || '%'))";

  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public ClientSearchService(NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.jdbc = jdbc;
    this.messages = messages;
  }

  @Transactional(readOnly = true)
  public PagedResult<ClientSearchRow> search(ClientSearchRequest r, int page) {
    // forceFormats: the client number is left-padded with '0' to 8, then validated.
    String number = r.clientNumber().trim().isEmpty() ? "" : OpeningNumber.padLeft(r.clientNumber(), 8, '0');
    Violations v = new Violations();
    v.add(LegacyValidators.integer("clientNumber", number, "Client Number", false, false));
    if (r.clientAcronym().isEmpty() && number.isEmpty() && r.clientName().isEmpty()
        && r.legalFirstName().isEmpty() && r.legalMiddleName().isEmpty()) {
      v.add(RuleViolation.error("sil.web.error.usr.field.numberOfEntries",
          "Client Acronym, Client Number, Last Name, First Name or Middle Name", "1"));
    }
    v.throwIfAny();

    MapSqlParameterSource p = new MapSqlParameterSource()
        .addValue("acronym", blankToNull(r.clientAcronym()))
        .addValue("clientNumber", blankToNull(number))
        .addValue("name", blankToNull(r.clientName()))
        .addValue("first", blankToNull(r.legalFirstName()))
        .addValue("middle", blankToNull(r.legalMiddleName()));
    Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM_WHERE, p, Long.class);
    long n = total == null ? 0 : total;
    int safePage = Math.max(0, page);
    List<ClientSearchRow> rows = n == 0 ? List.of() : jdbc.query(
        "SELECT t2.client_number, t1.client_acronym, NVL(t1.client_acronym, t2.client_number) display_client_number,"
            + " TRIM(t2.client_name) client_name, TRIM(t2.legal_first_name) legal_first_name,"
            + " TRIM(t2.legal_middle_name) legal_middle_name, t3.client_locn_code, t3.client_locn_name, t3.city,"
            + " t2.client_status_code" + FROM_WHERE
            // Legacy order; client number added only to make paging stable.
            + " ORDER BY t2.client_name, t2.legal_first_name, t2.legal_middle_name, t3.client_locn_code, t2.client_number"
            + " OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY",
        p.addValue("offset", safePage * PagedResult.LEGACY_PAGE_SIZE).addValue("size", PagedResult.LEGACY_PAGE_SIZE),
        (rs, i) -> new ClientSearchRow(
            rs.getString("client_number"), rs.getString("client_acronym"), rs.getString("display_client_number"),
            rs.getString("client_name"), rs.getString("legal_first_name"), rs.getString("legal_middle_name"),
            ClientSearchRow.displayName(rs.getString("client_name"), rs.getString("legal_first_name"),
                rs.getString("legal_middle_name")),
            rs.getString("client_locn_code"), rs.getString("client_locn_name"), rs.getString("city"),
            rs.getString("client_status_code")));
    // Zero rows is an ERROR on this screen (SIL56 shows it as a confirmation).
    List<UiMessage> msgs = n == 0
        ? List.of(UiMessage.error(messages.getMessage("sil.web.error.usr.noRecord", null, "No records found.", Locale.CANADA)))
        : List.of();
    return new PagedResult<>(rows, safePage, PagedResult.LEGACY_PAGE_SIZE, n, msgs);
  }

  /** Most suggestions a type-ahead returns (nr-fta's ClientSearchService.suggest). */
  public static final int SUGGEST_LIMIT = 20;

  /**
   * Type-ahead for every client field (nr-fta {@code /clients/suggest}, on this app's client views): the
   * client locations whose client number (typed digits) or name contains the text, those starting with it
   * first. {@code ownClients} non-null restricts to those clients (a licensee may only pick their own, as
   * legacy Sil56/tombstone processClientSearchResults refused any other).
   */
  @Transactional(readOnly = true)
  public List<ClientSearchRow> suggest(String query, List<String> ownClients) {
    String typed = query == null ? "" : query.trim().toUpperCase(Locale.CANADA);
    if (typed.length() < 3 || (ownClients != null && ownClients.isEmpty())) {
      return List.of();
    }
    boolean byNumber = typed.chars().allMatch(Character::isDigit);
    String column = byNumber ? "t2.client_number" : "UPPER(t2.client_name)";
    MapSqlParameterSource p = new MapSqlParameterSource().addValue("typed", typed)
        .addValue("limit", SUGGEST_LIMIT);
    String own = "";
    if (ownClients != null) {
      own = " AND t2.client_number IN (:own)";
      p.addValue("own", ownClients);
    }
    return jdbc.query(
        "SELECT t2.client_number, t1.client_acronym, NVL(t1.client_acronym, t2.client_number) display_client_number,"
            + " TRIM(t2.client_name) client_name, TRIM(t2.legal_first_name) legal_first_name,"
            + " TRIM(t2.legal_middle_name) legal_middle_name, t3.client_locn_code, t3.client_locn_name, t3.city,"
            + " t2.client_status_code"
            + " FROM the.v_client_public t2 JOIN the.client_location t3 ON t3.client_number = t2.client_number"
            + " LEFT JOIN the.client_acronym t1 ON t1.client_number = t2.client_number"
            + " WHERE " + column + " LIKE '%' || :typed || '%'" + own
            + " ORDER BY CASE WHEN " + column + " LIKE :typed || '%' THEN 0 ELSE 1 END,"
            + " t2.client_name, t2.client_number, t3.client_locn_code FETCH FIRST :limit ROWS ONLY",
        p,
        (rs, i) -> new ClientSearchRow(
            rs.getString("client_number"), rs.getString("client_acronym"), rs.getString("display_client_number"),
            rs.getString("client_name"), rs.getString("legal_first_name"), rs.getString("legal_middle_name"),
            ClientSearchRow.displayName(rs.getString("client_name"), rs.getString("legal_first_name"),
                rs.getString("legal_middle_name")),
            rs.getString("client_locn_code"), rs.getString("client_locn_name"), rs.getString("city"),
            rs.getString("client_status_code")));
  }

  private static String blankToNull(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
