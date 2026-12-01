package ca.bc.gov.nrs.results.api.geometry;

import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * A NamedParameterJdbcTemplate double: records every statement and answers from stubs keyed by exact SQL.
 * Unstubbed: lists empty, objects null, updates 1 row. Row lists are answered in turn (the last repeats).
 */
final class GeoJdbc {

  record Call(String method, String sql, Map<String, Object> params) {}

  final List<Call> calls = new ArrayList<>();
  final Map<String, List<List<Map<String, Object>>>> rows = new HashMap<>();
  final Map<String, List<?>> scalars = new HashMap<>();
  final Map<String, Object> objects = new HashMap<>();
  final Map<String, Integer> updates = new HashMap<>();
  final NamedParameterJdbcTemplate jdbc;

  GeoJdbc() {
    jdbc = mock(NamedParameterJdbcTemplate.class, inv -> {
      String method = inv.getMethod().getName();
      String sql = inv.getArgument(0);
      Object p = inv.getArguments().length > 1 ? inv.getArgument(1) : null;
      Map<String, Object> params = p instanceof MapSqlParameterSource m ? new HashMap<>(m.getValues()) : Map.of();
      calls.add(new Call(method, sql, params));
      return switch (method) {
        case "update" -> updates.getOrDefault(sql, 1);
        case "queryForObject" -> objects.get(sql);
        case "queryForList" -> inv.getArguments().length == 3 ? scalars.getOrDefault(sql, List.of()) : nextRows(sql);
        default -> throw new UnsupportedOperationException(method);
      };
    });
  }

  private List<Map<String, Object>> nextRows(String sql) {
    List<List<Map<String, Object>>> q = rows.get(sql);
    if (q == null || q.isEmpty()) return List.of();
    return q.size() > 1 ? q.remove(0) : q.get(0);
  }

  List<String> dml() {
    return calls.stream().filter(c -> c.method().equals("update")).map(Call::sql).toList();
  }

  Call last(String sql) {
    for (int i = calls.size() - 1; i >= 0; i--) {
      if (calls.get(i).sql().equals(sql)) return calls.get(i);
    }
    return null;
  }

  static Map<String, Object> row(Object... kv) {
    Map<String, Object> m = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }
}
