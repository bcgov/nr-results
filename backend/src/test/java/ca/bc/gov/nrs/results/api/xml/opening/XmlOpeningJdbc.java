package ca.bc.gov.nrs.results.api.xml.opening;

import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * A NamedParameterJdbcTemplate double (the {@code AmgJdbc} style): records every statement in order and answers from
 * stubs keyed by the exact SQL. Unstubbed: row / scalar lists are empty, queryForObject null, updates 1 row.
 * {@link #answers} computes a result from the parameters (checked first).
 */
final class XmlOpeningJdbc {

  record Call(String method, String sql, Map<String, Object> params) {}

  final List<Call> calls = new ArrayList<>();
  final Map<String, List<Map<String, Object>>> rows = new HashMap<>();
  final Map<String, List<?>> scalars = new HashMap<>();
  final Map<String, Object> objects = new HashMap<>();
  final Map<String, Integer> updates = new HashMap<>();
  final Map<String, Function<Map<String, Object>, Object>> answers = new HashMap<>();
  final Map<String, RuntimeException> failures = new HashMap<>();
  final NamedParameterJdbcTemplate jdbc;

  XmlOpeningJdbc() {
    jdbc = mock(NamedParameterJdbcTemplate.class, inv -> {
      String method = inv.getMethod().getName();
      String sql = inv.getArgument(0);
      Object p = inv.getArguments().length > 1 ? inv.getArgument(1) : null;
      Map<String, Object> params = p instanceof MapSqlParameterSource m ? new HashMap<>(m.getValues()) : Map.of();
      calls.add(new Call(method, sql, params));
      if (failures.containsKey(sql)) throw failures.get(sql);
      if (answers.containsKey(sql)) return answers.get(sql).apply(params);
      return switch (method) {
        case "update" -> updates.getOrDefault(sql, 1);
        case "queryForObject" -> objects.get(sql);
        case "queryForList" -> inv.getArguments().length == 3
            ? scalars.getOrDefault(sql, List.of())
            : rows.getOrDefault(sql, List.of());
        default -> throw new UnsupportedOperationException(method);
      };
    });
  }

  /** The DML statements, in execution order. */
  List<String> dml() {
    return calls.stream().filter(c -> c.method().equals("update")).map(Call::sql).toList();
  }

  List<String> sqls() {
    return calls.stream().map(Call::sql).toList();
  }

  List<Call> callsOf(String sql) {
    return calls.stream().filter(c -> c.sql().equals(sql)).toList();
  }

  static Map<String, Object> row(Object... kv) {
    Map<String, Object> m = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }
}
