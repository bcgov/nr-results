package ca.bc.gov.nrs.results.api.parity.legacy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Picks a varied sample of openings on TEST: the newest few per status, and per data shape (activities, forest
 * cover, archived forest cover, declared milestones, several tenures, standards amendments, attachments).
 * Unverified SQL until run on TEST; each category that fails is reported and skipped.
 */
public final class ParitySampler {

  /** Category → WHERE predicate on {@code OPENING o}. */
  static final Map<String, String> CATEGORIES = new LinkedHashMap<>();

  static {
    for (String status : List.of("APP", "AMD", "SUB", "AMG", "DFT", "FG", "RET")) {
      CATEGORIES.put("status " + status, "o.opening_status_code = '" + status + "'");
    }
    CATEGORIES.put("activities and disturbances", "EXISTS (SELECT 1 FROM the.activity_treatment_unit a"
        + " WHERE a.opening_id = o.opening_id AND a.silv_base_code = 'DN') AND (SELECT COUNT(*)"
        + " FROM the.activity_treatment_unit a WHERE a.opening_id = o.opening_id AND a.silv_base_code <> 'DN') >= 3");
    CATEGORIES.put("planting", "EXISTS (SELECT 1 FROM the.activity_treatment_unit a JOIN the.planting_rslt p"
        + " ON p.activity_treatment_unit_id = a.activity_treatment_unit_id WHERE a.opening_id = o.opening_id)");
    CATEGORIES.put("forest cover", "EXISTS (SELECT 1 FROM the.forest_cover f WHERE f.opening_id = o.opening_id)");
    CATEGORIES.put("archived forest cover",
        "EXISTS (SELECT 1 FROM the.forest_cover_archive f WHERE f.opening_id = o.opening_id)");
    CATEGORIES.put("milestones declared", "EXISTS (SELECT 1 FROM the.stocking_milestone m"
        + " JOIN the.stocking_standard_unit s ON s.stocking_standard_unit_id = m.stocking_standard_unit_id"
        + " WHERE s.opening_id = o.opening_id AND m.declared_date IS NOT NULL)");
    CATEGORIES.put("multiple tenures", "(SELECT COUNT(*) FROM the.cut_block_open_admin c"
        + " WHERE c.opening_id = o.opening_id AND c.forest_file_id IS NOT NULL) >= 2");
    CATEGORIES.put("standards amendments", "EXISTS (SELECT 1 FROM the.opening_amendment_history h"
        + " WHERE h.opening_id = o.opening_id)");
    CATEGORIES.put("attachments", "EXISTS (SELECT 1 FROM the.opening_attachment t WHERE t.opening_id = o.opening_id)");
  }

  private ParitySampler() {}

  /** The SQL of one category (newest openings first, with a prime tenure so the tombstone resolves). */
  static String sql(String predicate) {
    return "SELECT o.opening_id FROM the.opening o WHERE " + predicate
        + " AND EXISTS (SELECT 1 FROM the.cut_block_open_admin p WHERE p.opening_id = o.opening_id"
        + " AND p.opening_prime_licence_ind = 'Y')"
        + " ORDER BY o.opening_id DESC FETCH FIRST :n ROWS ONLY";
  }

  /**
   * Opening id → the categories it was picked for (configured ids first, as "configured").
   *
   * @param problems receives "category: error" for categories whose query failed
   */
  public static Map<Long, List<String>> sample(NamedParameterJdbcTemplate jdbc, List<Long> configured, int perCategory,
      List<String> problems) {
    Map<Long, List<String>> out = new LinkedHashMap<>();
    configured.forEach(id -> out.computeIfAbsent(id, k -> new ArrayList<>()).add("configured"));
    if (perCategory <= 0) return out;
    for (Map.Entry<String, String> c : CATEGORIES.entrySet()) {
      try {
        for (Long id : jdbc.queryForList(sql(c.getValue()), new MapSqlParameterSource("n", perCategory), Long.class)) {
          out.computeIfAbsent(id, k -> new ArrayList<>()).add(c.getKey());
        }
      } catch (RuntimeException e) {
        problems.add(c.getKey() + ": " + ReadComparator.rootMessage(e));
      }
    }
    return out;
  }
}
