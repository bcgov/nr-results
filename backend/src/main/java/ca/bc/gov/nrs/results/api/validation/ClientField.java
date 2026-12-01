package ca.bc.gov.nrs.results.api.validation;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * The legacy client field used on search screens
 * ({@code Sil30ValidatingClientDisplayField}, docs/legacy/screens.md 0.6):
 * resolve what was typed (number or acronym) to a client number, then validate
 * it with the location.
 */
public final class ClientField {

  /** What legacy resolveClientId set when the client was not on file. */
  public static final String UNKNOWN = "-1";

  private ClientField() {}

  /**
   * Sil30ClientDisplayField.setId/resolveClientId with PKG_SIL30_CLIENT.FILL_CLIENT:
   * upper-cased; an integer is left-padded to 8 and looked up as a number,
   * anything else as an acronym. Not on file gives {@link #UNKNOWN}.
   */
  public static String resolve(NamedParameterJdbcTemplate jdbc, String typed) {
    if (typed == null || typed.trim().isEmpty()) return "";
    String id = typed.trim().toUpperCase(Locale.ROOT);
    String number;
    String acronym;
    try {
      Integer.parseInt(id);
      number = OpeningNumber.padLeft(id, 8, '0');
      acronym = null;
    } catch (NumberFormatException e) {
      number = null;
      acronym = id;
    }
    MapSqlParameterSource p = new MapSqlParameterSource("acronym", acronym).addValue("number", number);
    List<String> found = jdbc.queryForList("SELECT client_number FROM the.client_acronym"
        + " WHERE client_acronym = :acronym OR client_number = :number", p, String.class);
    if (found.size() == 1) return found.get(0);
    if (found.isEmpty() && number != null) {
      found = jdbc.queryForList("SELECT client_number FROM the.v_client_public WHERE client_number = :number", p,
          String.class);
      if (!found.isEmpty()) return found.get(0);
    }
    return UNKNOWN;
  }

  /**
   * Sil30ValidatingClientDisplayField.validate() on Search, in legacy order:
   * unknown client without a location; a location without a client; a
   * location the client doesn't have.
   */
  public static RuleViolation validate(NamedParameterJdbcTemplate jdbc, String client, String locn) {
    String c = client == null ? "" : client.trim();
    String l = locn == null ? "" : locn.trim();
    if (c.isEmpty() && l.isEmpty()) return null;
    if (UNKNOWN.equals(c) && l.isEmpty()) {
      return RuleViolation.fieldError("clientNumber", "sil.web.error.field.client.invalid2", "Client Location");
    }
    if (c.isEmpty()) {
      return RuleViolation.fieldError("clientNumber", "sil.web.error.client_number_mandatory_when_location",
          "Client Location");
    }
    if (!l.isEmpty()) {
      Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.client_location"
          + " WHERE client_number = :c AND client_locn_code = :l",
          new MapSqlParameterSource("c", c).addValue("l", l), Integer.class);
      if (n == null || n == 0) {
        return RuleViolation.fieldError("clientLocnCode", "sil.web.error.field.code.invalid", "Client", "Client Location");
      }
    }
    return null;
  }
}
