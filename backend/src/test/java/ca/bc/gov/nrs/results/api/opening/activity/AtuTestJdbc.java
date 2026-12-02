package ca.bc.gov.nrs.results.api.opening.activity;

import static org.mockito.Mockito.mock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * A NamedParameterJdbcTemplate double that records every statement in order and answers from stubs keyed by
 * the exact SQL. A stub given several answers returns them in turn, the last one repeating. Unstubbed: queries
 * return no rows, updates 1 row.
 */
final class AtuTestJdbc {

  record Call(String method, String sql, Map<String, Object> params) {}

  final List<Call> calls = new ArrayList<>();
  private final Map<String, Deque<List<Map<String, Object>>>> rows = new HashMap<>();
  private final Map<String, Deque<List<?>>> scalars = new HashMap<>();
  private final Map<String, Integer> updates = new HashMap<>();
  private final Map<String, Integer> prefixUpdates = new HashMap<>();
  final NamedParameterJdbcTemplate jdbc;

  AtuTestJdbc() {
    jdbc = mock(NamedParameterJdbcTemplate.class, inv -> {
      String method = inv.getMethod().getName();
      String sql = inv.getArgument(0);
      Object p = inv.getArguments().length > 1 ? inv.getArgument(1) : null;
      Map<String, Object> params = p instanceof MapSqlParameterSource m ? new HashMap<>(m.getValues()) : Map.of();
      calls.add(new Call(method, sql, params));
      return switch (method) {
        case "update" -> updateCount(sql);
        case "queryForList" -> inv.getArguments().length == 3 ? next(scalars, sql) : next(rows, sql);
        default -> throw new UnsupportedOperationException(method);
      };
    });
  }

  @SafeVarargs
  final AtuTestJdbc rows(String sql, List<Map<String, Object>>... answers) {
    rows.put(sql, new ArrayDeque<>(List.of(answers)));
    return this;
  }

  AtuTestJdbc scalar(String sql, Object... answers) {
    Deque<List<?>> q = new ArrayDeque<>();
    for (Object a : answers) {
      List<Object> l = new ArrayList<>();
      l.add(a);
      q.add(a == null ? List.of() : l);
    }
    scalars.put(sql, q);
    return this;
  }

  AtuTestJdbc scalarList(String sql, List<?> answer) {
    Deque<List<?>> q = new ArrayDeque<>();
    q.add(answer);
    scalars.put(sql, q);
    return this;
  }

  AtuTestJdbc updates(String sql, int count) {
    updates.put(sql, count);
    return this;
  }

  /** Row count for every DML starting with {@code prefix} (generated SQL such as LockedWrite's). */
  AtuTestJdbc updatesStartingWith(String prefix, int count) {
    prefixUpdates.put(prefix, count);
    return this;
  }

  private int updateCount(String sql) {
    if (updates.containsKey(sql)) return updates.get(sql);
    for (Map.Entry<String, Integer> e : prefixUpdates.entrySet()) {
      if (sql.startsWith(e.getKey())) return e.getValue();
    }
    return 1;
  }

  @SuppressWarnings("unchecked")
  private static <T> T next(Map<String, Deque<T>> stubs, String sql) {
    Deque<T> q = stubs.get(sql);
    if (q == null || q.isEmpty()) return (T) List.of();
    return q.size() > 1 ? q.poll() : q.peek();
  }

  /** The DML statements, in execution order. */
  List<String> dml() {
    return calls.stream().filter(c -> c.method().equals("update")).map(Call::sql).toList();
  }

  List<String> all() {
    return calls.stream().map(Call::sql).toList();
  }

  Call last(String sql) {
    for (int i = calls.size() - 1; i >= 0; i--) {
      if (calls.get(i).sql().equals(sql)) return calls.get(i);
    }
    return null;
  }

  Call lastStartingWith(String prefix) {
    for (int i = calls.size() - 1; i >= 0; i--) {
      if (calls.get(i).sql().startsWith(prefix)) return calls.get(i);
    }
    return null;
  }

  static Map<String, Object> row(Object... kv) {
    Map<String, Object> m = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }
}
