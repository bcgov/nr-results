package ca.bc.gov.nrs.results.api.opening.delete;

import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * A NamedParameterJdbcTemplate double that records every statement in order and answers queries from
 * stubs keyed by the exact SQL. Unstubbed: row/scalar queries return no rows, counts 0, updates 1 row.
 */
final class RecordingJdbc {

  record Call(String method, String sql, Map<String, Object> params) {}

  final List<Call> calls = new ArrayList<>();
  final Map<String, List<Map<String, Object>>> rows = new HashMap<>();
  final Map<String, List<?>> scalars = new HashMap<>();
  final Map<String, Long> counts = new HashMap<>();
  final Map<String, Integer> updates = new HashMap<>();
  final NamedParameterJdbcTemplate jdbc;

  RecordingJdbc() {
    jdbc = mock(NamedParameterJdbcTemplate.class, inv -> {
      String method = inv.getMethod().getName();
      String sql = inv.getArgument(0);
      Object p = inv.getArguments().length > 1 ? inv.getArgument(1) : null;
      Map<String, Object> params = p instanceof MapSqlParameterSource m ? new HashMap<>(m.getValues()) : Map.of();
      calls.add(new Call(method, sql, params));
      return switch (method) {
        case "update" -> updates.getOrDefault(sql, 1);
        case "queryForObject" -> counts.getOrDefault(sql, 0L);
        case "queryForList" -> inv.getArguments().length == 3
            ? scalars.getOrDefault(sql, List.of())
            : rows.getOrDefault(sql, List.of());
        default -> throw new UnsupportedOperationException(method);
      };
    });
  }

  /** The DML statements (INSERT/UPDATE/DELETE), in execution order. */
  List<String> dml() {
    return calls.stream().filter(c -> c.method().equals("update")).map(Call::sql).toList();
  }

  /** Every statement, in execution order. */
  List<String> all() {
    return calls.stream().map(Call::sql).toList();
  }

  Call lastCall(String sql) {
    for (int i = calls.size() - 1; i >= 0; i--) {
      if (calls.get(i).sql().equals(sql)) return calls.get(i);
    }
    return null;
  }
}
