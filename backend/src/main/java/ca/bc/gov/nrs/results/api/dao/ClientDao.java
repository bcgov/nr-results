package ca.bc.gov.nrs.results.api.dao;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Forest client reads (THE.V_CLIENT_PUBLIC), as the legacy SIL client functions did. */
@Repository
public class ClientDao {

  private final NamedParameterJdbcTemplate jdbc;

  public ClientDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** SIL_GET_CLIENT_NAME: the client's display name, or null when not found. */
  public String clientName(String clientNumber) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT client_name, legal_first_name, legal_middle_name"
            + " FROM the.v_client_public WHERE client_number = :cn",
        new MapSqlParameterSource("cn", clientNumber));
    if (rows.isEmpty()) return null;
    Map<String, Object> r = rows.get(0);
    return formatClientName((String) r.get("CLIENT_NAME"),
        (String) r.get("LEGAL_FIRST_NAME"), (String) r.get("LEGAL_MIDDLE_NAME"));
  }

  /**
   * SIL_GET_CLIENT_NAME's formatting, exactly: when either legal name is
   * non-blank, {@code name || ', ' || first || ' ' || middle}. Oracle's
   * {@code ||} treats NULL as '', so a missing part leaves its separator
   * (e.g. a trailing space when there is no middle name).
   */
  static String formatClientName(String name, String first, String middle) {
    boolean hasFirst = first != null && !first.trim().isEmpty();
    boolean hasMiddle = middle != null && !middle.trim().isEmpty();
    if (!hasFirst && !hasMiddle) return name;
    return nz(name) + ", " + nz(first) + " " + nz(middle);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
