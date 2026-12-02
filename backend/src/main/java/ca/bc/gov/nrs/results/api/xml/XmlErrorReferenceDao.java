package ca.bc.gov.nrs.results.api.xml;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The {@code RESULTS_ERROR_REFERENCE} catalogue (docs/legacy/esf-submissions.md Appendix A), read as legacy's
 * {@code RESULTS_XML_ERRORS.get_formatted_esf_message} read it, for the ids and {@code error_in_string} keys that the
 * {@code results.esf.error.<n>} message keys do not cover. Loaded once and kept (the table is reference data);
 * a failed load is thrown (recoverable: the file is retried) and retried on the next call.
 */
@Repository
public class XmlErrorReferenceDao {

  /** One catalogue row. */
  public record Row(int id, String in, String out) {}

  private final NamedParameterJdbcTemplate jdbc;
  private volatile Catalogue catalogue;

  public XmlErrorReferenceDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private record Catalogue(Map<Integer, Row> byId, Map<String, List<Row>> byKey) {}

  /** The row with this id, or null. */
  public Row byId(int id) {
    return load().byId().get(id);
  }

  /** The rows whose {@code error_in_string} equals {@code key} (0, 1 or, legacy TOO_MANY_ROWS, more). */
  public List<Row> byKey(String key) {
    return load().byKey().getOrDefault(key, List.of());
  }

  private Catalogue load() {
    Catalogue c = catalogue;
    if (c != null) return c;
    synchronized (this) {
      if (catalogue == null) {
        Map<Integer, Row> byId = new HashMap<>();
        Map<String, List<Row>> byKey = new HashMap<>();
        jdbc.query("SELECT results_error_reference_id, error_in_string, error_out_string"
            + " FROM the.results_error_reference", new MapSqlParameterSource(), rs -> {
              Row r = new Row(rs.getInt(1), rs.getString(2), rs.getString(3));
              byId.put(r.id(), r);
              if (r.in() != null) byKey.computeIfAbsent(r.in(), k -> new ArrayList<>()).add(r);
            });
        catalogue = new Catalogue(Map.copyOf(byId), Map.copyOf(byKey));
      }
      return catalogue;
    }
  }
}
