package ca.bc.gov.nrs.results.api.parity.sql;

import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Logger;
import javax.sql.DataSource;

/**
 * A database-free {@link DataSource} that records every SQL string the application prepares or
 * executes. Put a real {@code NamedParameterJdbcTemplate} on top of it, so the recorded text is
 * exactly what Spring hands the driver (named parameters already expanded to {@code ?}, IN lists
 * expanded). Each query returns no rows or one row of placeholder values, per the current
 * {@link RowMode}, and
 * updates report one row affected, so code paths past the first statement keep going.
 */
public final class RecordingDataSource implements DataSource {

  /** One statement and the application class that issued it ({@code "?"} when none on the stack). */
  public record Recorded(String owner, String sql) {}

  private static final String APP = "ca.bc.gov.nrs.results.api.";
  private static final String SELF = APP + "parity.";
  private static final int BUDGET = 400;

  private final List<Recorded> recorded = Collections.synchronizedList(new ArrayList<>());

  /** Rows each query returns: 0 (empty result) or 1 (one row of placeholder values). */
  /** How many rows the n-th query since {@link #clear()} returns. */
  public enum RowMode {
    NONE, ONE, ONE_THEN_NONE, ALTERNATE;

    int rows(int n) {
      return switch (this) {
        case NONE -> 0;
        case ONE -> 1;
        case ONE_THEN_NONE -> n == 0 ? 1 : 0;
        case ALTERNATE -> n % 2 == 0 ? 1 : 0;
      };
    }
  }

  private volatile RowMode mode = RowMode.NONE;
  private final java.util.concurrent.atomic.AtomicInteger queries = new java.util.concurrent.atomic.AtomicInteger();

  public List<String> recorded() {
    return recorded.stream().map(Recorded::sql).toList();
  }

  public List<Recorded> recordedWithOwner() {
    synchronized (recorded) {
      return List.copyOf(recorded);
    }
  }

  private void record(String sql) {
    if (recorded.size() >= BUDGET) {
      // Stops loops that repeat while an update reports a row (e.g. "delete until none left").
      throw new IllegalStateException("statement budget exhausted");
    }
    String owner = StackWalker.getInstance().walk(frames -> frames
        .map(StackWalker.StackFrame::getClassName)
        .filter(c -> c.startsWith(APP) && !c.startsWith(SELF))
        .findFirst()
        .map(c -> c.indexOf('$') < 0 ? c : c.substring(0, c.indexOf('$')))
        .orElse("?"));
    recorded.add(new Recorded(owner, sql));
  }

  public void clear() {
    recorded.clear();
    queries.set(0);
  }

  public void rows(RowMode mode) {
    this.mode = mode;
  }

  @Override
  public Connection getConnection() {
    return connection();
  }

  @Override
  public Connection getConnection(String username, String password) {
    return connection();
  }

  @Override
  public PrintWriter getLogWriter() {
    return null;
  }

  @Override
  public void setLogWriter(PrintWriter out) {
    // not used
  }

  @Override
  public void setLoginTimeout(int seconds) {
    // not used
  }

  @Override
  public int getLoginTimeout() {
    return 0;
  }

  @Override
  public Logger getParentLogger() throws SQLFeatureNotSupportedException {
    throw new SQLFeatureNotSupportedException();
  }

  @Override
  public <T> T unwrap(Class<T> iface) {
    return null;
  }

  @Override
  public boolean isWrapperFor(Class<?> iface) {
    return false;
  }

  private Connection connection() {
    Connection[] self = new Connection[1];
    DatabaseMetaData meta = proxy(DatabaseMetaData.class, (p, m, a) -> switch (m.getName()) {
      case "getDatabaseProductName" -> "Oracle";
      case "getDatabaseProductVersion" -> "Oracle Database 19c";
      case "getDriverName" -> "Oracle JDBC driver";
      case "getURL" -> "jdbc:oracle:thin:@recording";
      case "getUserName" -> "RECORDING";
      case "supportsBatchUpdates", "supportsGetGeneratedKeys" -> true;
      case "getConnection" -> self[0];
      default -> defaultValue(m.getReturnType());
    });
    self[0] = proxy(Connection.class, (p, m, a) -> switch (m.getName()) {
      case "prepareStatement", "prepareCall" -> {
        record((String) a[0]);
        yield statement(self[0], m.getName().equals("prepareCall")
            ? java.sql.CallableStatement.class : PreparedStatement.class);
      }
      case "createStatement" -> statement(self[0], Statement.class);
      case "getMetaData" -> meta;
      case "getAutoCommit" -> true;
      case "isClosed" -> false;
      case "isValid" -> true;
      case "getTransactionIsolation" -> Connection.TRANSACTION_READ_COMMITTED;
      case "unwrap" -> null;
      case "isWrapperFor" -> false;
      case "nativeSQL" -> a[0];
      case "toString" -> "RecordingConnection";
      case "hashCode" -> System.identityHashCode(p);
      case "equals" -> p == a[0];
      default -> defaultValue(m.getReturnType());
    });
    return self[0];
  }

  private Statement statement(Connection conn, Class<? extends Statement> type) {
    Statement[] self = new Statement[1];
    self[0] = proxy(type, (p, m, a) -> switch (m.getName()) {
      case "executeQuery" -> {
        if (a != null && a.length > 0 && a[0] instanceof String sql) {
          record(sql);
        }
        yield resultSet(self[0]);
      }
      case "execute" -> {
        if (a != null && a.length > 0 && a[0] instanceof String sql) {
          record(sql);
        }
        yield false;
      }
      case "executeUpdate" -> {
        if (a != null && a.length > 0 && a[0] instanceof String sql) {
          record(sql);
        }
        yield 1;
      }
      case "executeLargeUpdate" -> 1L;
      case "addBatch" -> {
        if (a != null && a.length > 0 && a[0] instanceof String sql) {
          record(sql);
        }
        yield null;
      }
      case "executeBatch" -> new int[] {1};
      case "executeLargeBatch" -> new long[] {1};
      case "getResultSet", "getGeneratedKeys" -> resultSet(self[0]);
      case "getUpdateCount" -> -1;
      case "getMoreResults" -> false;
      case "getConnection" -> conn;
      case "isClosed" -> false;
      case "unwrap" -> null;
      case "isWrapperFor" -> false;
      case "toString" -> "RecordingStatement";
      case "hashCode" -> System.identityHashCode(p);
      case "equals" -> p == a[0];
      default -> defaultValue(m.getReturnType());
    });
    return self[0];
  }

  private ResultSet resultSet(Statement owner) {
    int[] cursor = {0};
    int total = mode.rows(queries.getAndIncrement());
    boolean[] lastNull = {false};
    ResultSetMetaData meta = proxy(ResultSetMetaData.class, (p, m, a) -> switch (m.getName()) {
      case "getColumnCount" -> 1;
      case "getColumnLabel", "getColumnName" -> "VALUE";
      case "getColumnType" -> Types.VARCHAR;
      case "getColumnTypeName" -> "VARCHAR2";
      case "getColumnClassName" -> String.class.getName();
      default -> defaultValue(m.getReturnType());
    });
    return proxy(ResultSet.class, (p, m, a) -> switch (m.getName()) {
      case "next" -> ++cursor[0] <= total;
      case "isBeforeFirst" -> cursor[0] == 0 && total > 0;
      case "getMetaData" -> meta;
      case "getStatement" -> owner;
      case "wasNull" -> lastNull[0];
      case "findColumn" -> 1;
      case "getString", "getNString" -> "1";
      case "getInt" -> 1;
      case "getLong" -> 1L;
      case "getShort" -> (short) 1;
      case "getByte" -> (byte) 1;
      case "getDouble" -> 1d;
      case "getFloat" -> 1f;
      case "getBoolean" -> true;
      case "getBigDecimal" -> BigDecimal.ONE;
      case "getTimestamp" -> Timestamp.valueOf(LocalDateTime.now());
      case "getDate" -> java.sql.Date.valueOf(LocalDate.now());
      case "getBytes" -> new byte[16];
      case "getObject" -> a.length > 1 && a[1] instanceof Class<?> c ? typed(c) : BigDecimal.ONE;
      case "isClosed" -> false;
      case "unwrap" -> null;
      case "isWrapperFor" -> false;
      case "toString" -> "RecordingResultSet";
      case "hashCode" -> System.identityHashCode(p);
      case "equals" -> p == a[0];
      default -> defaultValue(m.getReturnType());
    });
  }

  private static Object typed(Class<?> c) {
    if (c == String.class) {
      return "1";
    }
    if (c == Long.class) {
      return 1L;
    }
    if (c == Integer.class) {
      return 1;
    }
    if (c == BigDecimal.class) {
      return BigDecimal.ONE;
    }
    if (c == Double.class) {
      return 1d;
    }
    if (c == Boolean.class) {
      return true;
    }
    if (c == LocalDate.class) {
      return LocalDate.now();
    }
    if (c == LocalDateTime.class) {
      return LocalDateTime.now();
    }
    if (c == Timestamp.class) {
      return Timestamp.valueOf(LocalDateTime.now());
    }
    if (c == java.sql.Date.class) {
      return java.sql.Date.valueOf(LocalDate.now());
    }
    return null;
  }

  static Object defaultValue(Class<?> type) {
    if (!type.isPrimitive() || type == void.class) {
      return null;
    }
    if (type == boolean.class) {
      return false;
    }
    if (type == char.class) {
      return '\0';
    }
    if (type == long.class) {
      return 0L;
    }
    if (type == double.class) {
      return 0d;
    }
    if (type == float.class) {
      return 0f;
    }
    if (type == short.class) {
      return (short) 0;
    }
    if (type == byte.class) {
      return (byte) 0;
    }
    return 0;
  }

  @SuppressWarnings("unchecked")
  private static <T> T proxy(Class<T> type, InvocationHandler handler) {
    return (T) Proxy.newProxyInstance(
        RecordingDataSource.class.getClassLoader(), new Class<?>[] {type}, handler);
  }
}
