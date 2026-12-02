package ca.bc.gov.nrs.results.api.parity.sql;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.mockito.Mockito;
import org.springframework.asm.ClassReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Produces the runtime-built SQL of the classes whose SQL constants are only fragments or
 * templates. Each class is built for real on a {@link RecordingDataSource} (its SQL-owning
 * collaborators too; everything else is a Mockito mock) and every method it declares is called
 * many times with generated arguments: all nulls, all blanks, then each short string constant of
 * the class in turn (so {@code "APP".equals(status)}-style branches are taken), enum constants in
 * turn, booleans alternating, one- and two-element collections, and with queries answering zero
 * rows, one row, or a mix ({@link RecordingDataSource.RowMode}). Every statement Spring hands the
 * driver is recorded with the application class that issued it (from the stack); builders that
 * return their SQL are harvested from the return value. Nothing touches a database.
 */
public final class DynamicSqlDriver implements AutoCloseable {

  /** A statement the application issued while being driven. */
  public record Issued(String owner, String sql) {}

  static final String ROOT = "ca.bc.gov.nrs.results.api.";
  private static final String SELF = ROOT + "parity.";
  /** Never built for real: they talk to the network or storage, not the database. */
  private static final List<String> NEVER_REAL = List.of(
      ROOT + "notification.", ROOT + "storage.", ROOT + "upload.", ROOT + "config.");
  private static final int MAX_CANDIDATES = 150;
  private static final int MAX_DEPTH = 4;
  private static final long CALL_TIMEOUT_MS = 3000;
  private static final Pattern BLANK_NAME = Pattern.compile(
      "\\.(\\s|,|\\)|\\.|:|$)|\\b(EXISTS|IN)\\s*\\(\\s*\\)|\\b(FROM|JOIN)\\s+(WHERE|SET|ORDER|GROUP|,|\\)|$)"
          + "|\\b(INTO|UPDATE)\\s+(WHERE|SET|,|\\(|\\)|$)",
      Pattern.CASE_INSENSITIVE);

  private final RecordingDataSource dataSource = new RecordingDataSource();
  private final NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(dataSource);
  private final Set<String> sqlOwners;
  private final Properties appProperties = loadAppProperties();
  private final Map<Class<?>, Object> instances = new HashMap<>();
  private final List<String> problems = new ArrayList<>();
  /** Text values generated for the current call (to spot arguments concatenated into SQL). */
  private final Set<String> generated = new java.util.HashSet<>();
  private int tainted;
  private ExecutorService executor = newExecutor();

  /**
   * @param sqlOwners classes that own SQL constants; these collaborators are built for real so
   *     their statements are recorded too
   */
  public DynamicSqlDriver(Set<String> sqlOwners) {
    this.sqlOwners = sqlOwners;
  }

  /**
   * Statements recorded with a generated value spliced into the SQL text (a helper that takes a
   * table or column name, called with "Y" or null) are dropped; real calls pass identifiers.
   */
  public int taintedCount() {
    return tainted;
  }

  /**
   * True when a generated text value (or Java's "null") appears as a token of the statement
   * outside quoted literals. Proper statements carry values as binds, so this means the value was
   * concatenated in as an identifier: the statement is an artefact of the generated input.
   */
  static boolean isTainted(String sql, Set<String> generatedValues) {
    String bare = SqlConstantExtractor.stripLiterals(sql);
    // A blank value spliced in leaves an empty name ("the. WHERE") or a dangling keyword.
    if (!SqlConstantExtractor.isComplete(sql) || BLANK_NAME.matcher(bare).find()) {
      return true;
    }
    Set<String> tokens = new java.util.HashSet<>(List.of(bare.split("[^A-Za-z0-9_$#-]+")));
    if (tokens.contains("null")) {
      return true;
    }
    // An empty value spliced between two words leaves a double space ("UPDATE  x SET").
    if (generatedValues.contains("") && Pattern.compile("[^\\s] {2}[^\\s]").matcher(bare).find()) {
      return true;
    }
    for (String g : generatedValues) {
      if (g == null || g.isBlank()) {
        continue;
      }
      if (g.chars().allMatch(Character::isDigit)) {
        // Digits are normal SQL tokens; only flag them where a name belongs.
        if (Pattern.compile("(\\.\\s*" + g + "\\b|\\b" + g + "\\s*\\.|\\b(FROM|INTO|UPDATE|JOIN|TABLE)\\s+" + g
            + "\\b|\\b(AND|OR|WHERE|SET|ON)\\s+" + g + "\\s*($|\\)|\\b(AND|OR|WHERE|ORDER|GROUP|FOR)\\b)"
            + "|\\bEXISTS\\s*\\(\\s*" + g + "\\s*\\))",
            Pattern.CASE_INSENSITIVE).matcher(bare).find()) {
          return true;
        }
        continue;
      }
      // Spring turns :name into ? in the recorded text; compare a spliced clause the same way.
      String clause = g.replaceAll(":[A-Za-z_][A-Za-z0-9_]*", "?");
      if (g.matches("[A-Za-z0-9_$#-]+") ? tokens.contains(g) : bare.contains(clause) || bare.contains(g)) {
        return true;
      }
    }
    return false;
  }

  /** The recording template the driven classes share (for samples that call lambdas directly). */
  public NamedParameterJdbcTemplate jdbc() {
    return jdbc;
  }

  /** Runs {@code body} with every query answering one row; returns what it issued. */
  public List<Issued> recordWhile(Runnable body) {
    dataSource.rows(RecordingDataSource.RowMode.ONE);
    dataSource.clear();
    try {
      body.run();
    } catch (RuntimeException e) {
      // only the SQL matters
    }
    return dataSource.recordedWithOwner().stream().map(r -> new Issued(r.owner(), r.sql())).toList();
  }

  /** Classes that could not be built or driven, with the reason. */
  public List<String> problems() {
    return List.copyOf(problems);
  }

  /** Drives every class in {@code classNames}; returns distinct issued statements. */
  public List<Issued> drive(Collection<String> classNames) {
    Set<Issued> out = new LinkedHashSet<>();
    for (String name : new java.util.TreeSet<>(classNames)) {
      out.addAll(driveClass(name));
    }
    return new ArrayList<>(out);
  }

  @Override
  public void close() {
    executor.shutdownNow();
  }

  private Set<Issued> driveClass(String name) {
    Set<Issued> out = new LinkedHashSet<>();
    Class<?> type;
    try {
      type = Class.forName(name, false, Thread.currentThread().getContextClassLoader());
    } catch (ClassNotFoundException | LinkageError e) {
      problems.add(name + ": not loadable (" + e + ")");
      return out;
    }
    if (type.isInterface() || Modifier.isAbstract(type.getModifiers())
        || NEVER_REAL.stream().anyMatch(name::startsWith)) {
      problems.add(name + ": not driven (interface, abstract or excluded package)");
      return out;
    }
    out.addAll(staticFields(type));
    Object target = null;
    try {
      target = instance(type, 0);
    } catch (RuntimeException | LinkageError e) {
      problems.add(name + ": could not be built (" + e + "); static methods only");
    }
    List<String> candidates = candidates(type);
    for (Method m : drivableMethods(type)) {
      if (!Modifier.isStatic(m.getModifiers()) && target == null) {
        continue;
      }
      int runs = 2 + Math.max(candidates.size(), maxEnumConstants(m));
      for (RecordingDataSource.RowMode rows : RecordingDataSource.RowMode.values()) {
        dataSource.rows(rows);
        for (int run = 0; run < runs; run++) {
          Object[] args;
          generated.clear();
          try {
            args = arguments(m, run, candidates);
          } catch (RuntimeException | LinkageError e) {
            continue;
          }
          for (Issued i : call(m, target, args)) {
            if (isTainted(i.sql(), generated)) {
              tainted++;
            } else {
              out.add(i);
            }
          }
        }
      }
    }
    return out;
  }

  // ---------------------------------------------------------------- hand-written samples

  /**
   * Calls {@code className.method} (static, or on the driver-built instance) with the given
   * arguments, with every query answering one row; returns what it issued or returned. Used by
   * {@link SqlSamples} for builders whose branches need specific, related inputs.
   */
  public List<Issued> sample(String className, String method, Object... args) {
    dataSource.rows(RecordingDataSource.RowMode.ONE);
    Class<?> type = load(className);
    for (Method m : drivableMethods(type)) {
      if (m.getName().equals(method) && m.getParameterCount() == args.length && accepts(m, args)) {
        Object target = Modifier.isStatic(m.getModifiers()) ? null : instance(type, 0);
        return call(m, target, args);
      }
    }
    throw new IllegalArgumentException("no method " + className + "." + method + "/" + args.length);
  }

  /** A record of {@code className} with the named components set; the rest null, false or 0. */
  public Object record(String className, Map<String, Object> values) {
    Class<?> type = load(className);
    RecordComponent[] comps = type.getRecordComponents();
    Set<String> unknown = new java.util.TreeSet<>(values.keySet());
    Class<?>[] types = new Class<?>[comps.length];
    Object[] args = new Object[comps.length];
    for (int i = 0; i < comps.length; i++) {
      types[i] = comps[i].getType();
      unknown.remove(comps[i].getName());
      args[i] = values.containsKey(comps[i].getName())
          ? values.get(comps[i].getName()) : RecordingDataSource.defaultValue(types[i]);
    }
    if (!unknown.isEmpty()) {
      throw new IllegalArgumentException(className + " has no components " + unknown);
    }
    try {
      Constructor<?> c = type.getDeclaredConstructor(types);
      c.setAccessible(true);
      return c.newInstance(args);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(className + ": " + e, e);
    }
  }

  /** The {@code sql} component of a {@code Query} record a builder returned. */
  public static String sqlOf(Object query) {
    List<Issued> out = new ArrayList<>();
    harvest("", query, out, 0);
    return out.isEmpty() ? null : out.get(0).sql();
  }

  /** Invokes a static method and returns its result (for building inputs). */
  public Object callStatic(String className, String method, Object... args) {
    Class<?> type = load(className);
    for (Method m : drivableMethods(type)) {
      if (m.getName().equals(method) && Modifier.isStatic(m.getModifiers())
          && m.getParameterCount() == args.length && accepts(m, args)) {
        try {
          m.setAccessible(true);
          return m.invoke(null, args);
        } catch (ReflectiveOperationException e) {
          throw new IllegalStateException(className + "." + method + ": " + e.getCause(), e);
        }
      }
    }
    throw new IllegalArgumentException("no static " + className + "." + method + "/" + args.length);
  }

  private static boolean accepts(Method m, Object[] args) {
    Class<?>[] types = m.getParameterTypes();
    for (int i = 0; i < types.length; i++) {
      Class<?> t = types[i].isPrimitive() ? java.lang.invoke.MethodType.methodType(types[i]).wrap().returnType() : types[i];
      if (args[i] == null ? types[i].isPrimitive() : !t.isInstance(args[i])) {
        return false;
      }
    }
    return true;
  }

  private static Class<?> load(String className) {
    try {
      return Class.forName(className, true, Thread.currentThread().getContextClassLoader());
    } catch (ClassNotFoundException e) {
      throw new IllegalArgumentException(className, e);
    }
  }

  private List<Issued> call(Method m, Object target, Object[] args) {
    dataSource.clear();
    m.setAccessible(true);
    String owner = ownerOf(m.getDeclaringClass().getName());
    List<Issued> returned = new ArrayList<>();
    Future<?> f = executor.submit(() -> {
      try {
        harvest(owner, m.invoke(target, args), returned, 0);
      } catch (InvocationTargetException | IllegalAccessException | RuntimeException e) {
        // Expected: generated arguments break most business rules. Only the SQL matters.
      }
      return null;
    });
    try {
      f.get(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      problems.add(m.getDeclaringClass().getName() + "." + m.getName() + ": timed out");
      executor.shutdownNow();
      executor = newExecutor();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (java.util.concurrent.ExecutionException e) {
      // the task swallows everything it can; an Error lands here
    }
    List<Issued> out = new ArrayList<>(returned);
    dataSource.recordedWithOwner().forEach(r -> out.add(new Issued(r.owner(), r.sql())));
    return out;
  }

  /**
   * Builders that return their SQL ({@code record Query(String sql, ...)}, a plain String, a map
   * or list of statements) are harvested from the return value or static field as well.
   */
  static void harvest(String owner, Object value, List<Issued> out, int depth) {
    if (value == null || depth > 3) {
      return;
    }
    if (value instanceof String s) {
      if (SqlConstantExtractor.classify(s) == SqlConstantExtractor.Kind.STATEMENT) {
        out.add(new Issued(owner, s));
      }
    } else if (value instanceof Map<?, ?> map) {
      map.values().forEach(v -> harvest(owner, v, out, depth + 1));
    } else if (value instanceof Collection<?> c) {
      c.forEach(v -> harvest(owner, v, out, depth + 1));
    } else if (value instanceof Optional<?> o) {
      o.ifPresent(v -> harvest(owner, v, out, depth + 1));
    } else if (value instanceof Object[] arr) {
      for (Object v : arr) {
        harvest(owner, v, out, depth + 1);
      }
    } else if (value.getClass().isRecord()) {
      for (RecordComponent rc : value.getClass().getRecordComponents()) {
        try {
          Method accessor = rc.getAccessor();
          accessor.setAccessible(true);
          harvest(owner, accessor.invoke(value), out, depth + 1);
        } catch (ReflectiveOperationException | RuntimeException e) {
          // skip the component
        }
      }
    }
  }

  /** Statements held in static fields (maps or lists of SQL built in a static initialiser). */
  private static List<Issued> staticFields(Class<?> type) {
    List<Issued> out = new ArrayList<>();
    String owner = ownerOf(type.getName());
    List<Class<?>> types = new ArrayList<>(List.of(type));
    types.addAll(List.of(type.getDeclaredClasses()));
    for (Class<?> t : types) {
      for (java.lang.reflect.Field f : t.getDeclaredFields()) {
        if (!Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) {
          continue;
        }
        try {
          f.setAccessible(true);
          harvest(owner, f.get(null), out, 0);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
          // skip the field
        }
      }
    }
    return out;
  }

  private static ExecutorService newExecutor() {
    return Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "sql-driver");
      t.setDaemon(true);
      return t;
    });
  }

  private static List<Method> drivableMethods(Class<?> type) {
    List<Method> methods = new ArrayList<>();
    for (Method m : type.getDeclaredMethods()) {
      if (m.isSynthetic() || m.isBridge() || m.getName().startsWith("lambda$")
          || Set.of("equals", "hashCode", "toString", "main").contains(m.getName())) {
        continue;
      }
      methods.add(m);
    }
    methods.sort(Comparator.comparing(Method::toGenericString));
    return methods;
  }

  private static int maxEnumConstants(Method m) {
    int max = 0;
    for (Class<?> p : m.getParameterTypes()) {
      if (p.isEnum()) {
        max = Math.max(max, p.getEnumConstants().length);
      }
    }
    return max;
  }

  // ---------------------------------------------------------------- instances

  private Object instance(Class<?> type, int depth) {
    Object existing = instances.get(type);
    if (existing != null) {
      return existing;
    }
    if (depth > MAX_DEPTH) {
      throw new IllegalStateException("dependency chain too deep at " + type.getName());
    }
    Constructor<?> ctor = widest(type.getDeclaredConstructors());
    ctor.setAccessible(true);
    Parameter[] params = ctor.getParameters();
    Object[] args = new Object[params.length];
    for (int i = 0; i < params.length; i++) {
      args[i] = dependency(params[i], depth);
    }
    try {
      Object o = ctor.newInstance(args);
      instances.put(type, o);
      return o;
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(type.getName() + ": " + e.getCause(), e);
    }
  }

  private Object dependency(Parameter p, int depth) {
    Class<?> t = p.getType();
    if (t == NamedParameterJdbcTemplate.class || t == NamedParameterJdbcOperations.class) {
      return jdbc;
    }
    if (t == JdbcTemplate.class || t == JdbcOperations.class) {
      return jdbc.getJdbcTemplate();
    }
    if (t == DataSource.class) {
      return dataSource;
    }
    if (t == PlatformTransactionManager.class || t == DataSourceTransactionManager.class) {
      return new DataSourceTransactionManager(dataSource);
    }
    if (t == TransactionTemplate.class) {
      return new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }
    if (t == Clock.class) {
      return Clock.systemDefaultZone();
    }
    if (t == ObjectMapper.class) {
      return new ObjectMapper().findAndRegisterModules();
    }
    Value value = p.getAnnotation(Value.class);
    if (value != null) {
      return convert(resolve(value.value()), t);
    }
    if (t == String.class) {
      return "THE";
    }
    if (t.isPrimitive() || Number.class.isAssignableFrom(t) || t == Boolean.class) {
      return scalar(t, 2);
    }
    String n = t.getName();
    if (n.startsWith(ROOT) && !n.startsWith(SELF) && sqlOwners.contains(ownerOf(n))
        && !t.isInterface() && !Modifier.isAbstract(t.getModifiers())
        && NEVER_REAL.stream().noneMatch(n::startsWith)) {
      try {
        return instance(t, depth + 1);
      } catch (RuntimeException e) {
        // fall through to a mock
      }
    }
    return mock(t);
  }

  private static Object mock(Class<?> t) {
    if (t.isPrimitive() || t.isArray() || Modifier.isFinal(t.getModifiers()) && t.isRecord()) {
      return null;
    }
    try {
      return Mockito.mock(t);
    } catch (RuntimeException | LinkageError e) {
      return null;
    }
  }

  /** {@code ${key:default}} resolved against application.properties, then the default. */
  String resolve(String expression) {
    Matcher m = Pattern.compile("^\\$\\{([^:}]+)(?::(.*))?}$").matcher(expression.strip());
    if (!m.matches()) {
      return expression;
    }
    String fromFile = appProperties.getProperty(m.group(1));
    if (fromFile != null) {
      return resolve(fromFile);
    }
    return m.group(2) == null ? "" : resolve(m.group(2));
  }

  private static Object convert(String s, Class<?> t) {
    if (t == String.class) {
      return s;
    }
    try {
      if (t == int.class || t == Integer.class) {
        return Integer.parseInt(s.strip());
      }
      if (t == long.class || t == Long.class) {
        return Long.parseLong(s.strip());
      }
      if (t == boolean.class || t == Boolean.class) {
        return Boolean.parseBoolean(s.strip());
      }
    } catch (NumberFormatException e) {
      return scalar(t, 2);
    }
    return mock(t);
  }

  private static Properties loadAppProperties() {
    Properties p = new Properties();
    try (InputStream in = DynamicSqlDriver.class.getResourceAsStream("/application.properties")) {
      if (in != null) {
        p.load(in);
      }
    } catch (IOException e) {
      // defaults only
    }
    return p;
  }

  // ---------------------------------------------------------------- arguments

  /** Short non-SQL string constants of the class and its nested classes, plus a few generic values. */
  List<String> candidates(Class<?> type) {
    Set<String> out = new LinkedHashSet<>();
    collectStrings(type, out);
    for (Class<?> nested : type.getDeclaredClasses()) {
      collectStrings(nested, out);
    }
    // Lookup keys and codes often live in a sibling class of the same package (e.g. CodeListSql).
    String pkg = type.getPackageName() + ".";
    for (String sibling : sqlOwners) {
      if (sibling.startsWith(pkg) && sibling.indexOf('.', pkg.length()) < 0 && !sibling.equals(type.getName())) {
        try {
          collectStrings(Class.forName(sibling, false, type.getClassLoader()), out);
        } catch (ClassNotFoundException | LinkageError e) {
          // no candidates from it
        }
      }
    }
    out.addAll(List.of("1", "Y", "N"));
    List<String> list = new ArrayList<>(out);
    return list.size() > MAX_CANDIDATES ? list.subList(0, MAX_CANDIDATES) : list;
  }

  private static void collectStrings(Class<?> type, Set<String> out) {
    String resource = "/" + type.getName().replace('.', '/') + ".class";
    try (InputStream in = type.getResourceAsStream(resource)) {
      if (in == null) {
        return;
      }
      ClassReader reader = new ClassReader(in);
      char[] buf = new char[reader.getMaxStringLength()];
      for (int i = 1; i < reader.getItemCount(); i++) {
        int offset = reader.getItem(i);
        if (offset == 0) {
          continue;
        }
        int tag = reader.readByte(offset - 1);
        if (tag == 8) {
          String s = reader.readUTF8(offset, buf);
          if (!s.isBlank() && s.length() <= 60 && s.indexOf('\u0001') < 0
              && SqlConstantExtractor.classify(s) == null) {
            out.add(s);
          }
        } else if (tag == 5 || tag == 6) {
          i++;
        }
      }
    } catch (IOException e) {
      // no candidates from this class
    }
  }

  private Object[] arguments(Executable e, int run, List<String> candidates) {
    Parameter[] params = e.getParameters();
    Type[] generic = e.getGenericParameterTypes();
    Object[] args = new Object[params.length];
    for (int i = 0; i < params.length; i++) {
      Type g = i < generic.length && generic.length == params.length ? generic[i] : params[i].getType();
      args[i] = value(params[i].getType(), g, run, candidates, 0);
    }
    return args;
  }

  /**
   * Run 0: nulls; run 1: blanks; run k: the (k-2)th candidate string, enum constant k, booleans
   * alternating, boxed numbers null every third run, dates absent on run 0 only.
   */
  Object value(Class<?> t, Type g, int run, List<String> candidates, int depth) {
    if (t == String.class) {
      if (run == 0) {
        return null;
      }
      String v = run == 1 ? "" : candidates.get((run - 2) % candidates.size());
      generated.add(v);
      return v;
    }
    if (t.isPrimitive() || Number.class.isAssignableFrom(t) || t == Boolean.class
        || t == Character.class) {
      // Boxed values are also null on every third run, so "number absent, text given" paths run.
      boolean nullBoxed = !t.isPrimitive() && (run == 0 || run >= 2 && run % 3 == 0);
      return nullBoxed ? null : scalar(t, run);
    }
    if (t.isEnum()) {
      Object[] constants = t.getEnumConstants();
      if (constants.length == 0) {
        return null;
      }
      generated.add(((Enum<?>) constants[run % constants.length]).name());
      return constants[run % constants.length];
    }
    Object time = time(t, run);
    if (time != null) {
      return run == 0 ? null : time;
    }
    if (t == Object.class) {
      String v = run == 0 ? null : candidates.get(Math.max(0, run - 2) % candidates.size());
      generated.add(v);
      return v;
    }
    if (depth > MAX_DEPTH) {
      return null;
    }
    if (t == byte[].class) {
      return new byte[] {1, 2, 3};
    }
    if (t.isArray()) {
      Object arr = Array.newInstance(t.getComponentType(), run < 2 ? 0 : 1);
      if (run >= 2) {
        Array.set(arr, 0, value(t.getComponentType(), t.getComponentType(), run, candidates, depth + 1));
      }
      return arr;
    }
    Type[] typeArgs = g instanceof ParameterizedType pt ? pt.getActualTypeArguments() : new Type[0];
    if (t == Optional.class) {
      Object v = run < 2 ? null : element(typeArgs, 0, run, candidates, depth);
      return Optional.ofNullable(v);
    }
    if (Collection.class.isAssignableFrom(t)) {
      Collection<Object> c = Set.class.isAssignableFrom(t) ? new LinkedHashSet<>() : new ArrayList<>();
      int n = run < 2 ? 0 : 1 + run % 2;
      for (int i = 0; i < n; i++) {
        Object v = element(typeArgs, 0, run + i, candidates, depth);
        if (v != null) {
          c.add(v);
        }
      }
      return c;
    }
    if (Map.class.isAssignableFrom(t)) {
      Map<Object, Object> map = t.isAssignableFrom(TreeMap.class) && !t.isAssignableFrom(LinkedHashMap.class)
          ? new TreeMap<>() : new LinkedHashMap<>();
      if (run >= 2) {
        Object k = element(typeArgs, 0, run, candidates, depth);
        Object v = element(typeArgs, 1, run, candidates, depth);
        if (k != null) {
          map.put(k, v);
        }
      }
      return map;
    }
    if (t == InputStream.class) {
      return new ByteArrayInputStream(new byte[0]);
    }
    if (t.isRecord()) {
      return record(t, run, candidates, depth);
    }
    if (t.getName().startsWith(ROOT) && !t.isInterface() && !Modifier.isAbstract(t.getModifiers())) {
      Object bean = bean(t, run, candidates, depth);
      if (bean != null) {
        return bean;
      }
    }
    return mock(t);
  }

  private Object element(Type[] typeArgs, int i, int run, List<String> candidates, int depth) {
    Type a = i < typeArgs.length ? typeArgs[i] : Object.class;
    Class<?> raw = raw(a);
    return raw == null ? null : value(raw, a, Math.max(run, 2), candidates, depth + 1);
  }

  private static Class<?> raw(Type t) {
    if (t instanceof Class<?> c) {
      return c;
    }
    if (t instanceof ParameterizedType p && p.getRawType() instanceof Class<?> c) {
      return c;
    }
    if (t instanceof java.lang.reflect.WildcardType w && w.getUpperBounds().length > 0) {
      return raw(w.getUpperBounds()[0]);
    }
    return Object.class;
  }

  private Object record(Class<?> t, int run, List<String> candidates, int depth) {
    RecordComponent[] comps = t.getRecordComponents();
    Class<?>[] types = new Class<?>[comps.length];
    Object[] args = new Object[comps.length];
    for (int i = 0; i < comps.length; i++) {
      types[i] = comps[i].getType();
      args[i] = value(types[i], comps[i].getGenericType(), run, candidates, depth + 1);
    }
    try {
      Constructor<?> c = t.getDeclaredConstructor(types);
      c.setAccessible(true);
      return c.newInstance(args);
    } catch (ReflectiveOperationException | RuntimeException e) {
      return null;
    }
  }

  private Object bean(Class<?> t, int run, List<String> candidates, int depth) {
    try {
      Constructor<?> c = widest(t.getDeclaredConstructors());
      c.setAccessible(true);
      Object o = c.newInstance(arguments(c, run, candidates));
      if (run >= 1) {
        for (Method m : t.getMethods()) {
          if (m.getName().startsWith("set") && m.getParameterCount() == 1
              && !Modifier.isStatic(m.getModifiers())) {
            try {
              m.invoke(o, value(m.getParameterTypes()[0], m.getGenericParameterTypes()[0], run,
                  candidates, depth + 1));
            } catch (ReflectiveOperationException | RuntimeException e) {
              // leave the property unset
            }
          }
        }
      }
      return o;
    } catch (ReflectiveOperationException | RuntimeException e) {
      return null;
    }
  }

  private static Constructor<?> widest(Constructor<?>[] ctors) {
    Constructor<?> best = ctors[0];
    for (Constructor<?> c : ctors) {
      if (c.getParameterCount() > best.getParameterCount()) {
        best = c;
      }
    }
    return best;
  }

  private static Object scalar(Class<?> t, int run) {
    long n = run <= 1 ? run : 1 + run % 3;
    if (t == boolean.class || t == Boolean.class) {
      return run % 2 == 0;
    }
    if (t == int.class || t == Integer.class) {
      return (int) n;
    }
    if (t == long.class || t == Long.class) {
      return n;
    }
    if (t == short.class || t == Short.class) {
      return (short) n;
    }
    if (t == byte.class || t == Byte.class) {
      return (byte) n;
    }
    if (t == double.class || t == Double.class) {
      return (double) n;
    }
    if (t == float.class || t == Float.class) {
      return (float) n;
    }
    if (t == char.class || t == Character.class) {
      return 'Y';
    }
    if (t == BigDecimal.class) {
      return BigDecimal.valueOf(n);
    }
    if (t == BigInteger.class) {
      return BigInteger.valueOf(n);
    }
    return null;
  }

  private static Object time(Class<?> t, int run) {
    LocalDate d = LocalDate.of(2024, 4, 1).plusDays(run);
    if (t == LocalDate.class) {
      return d;
    }
    if (t == LocalDateTime.class) {
      return d.atStartOfDay();
    }
    if (t == Instant.class) {
      return d.atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
    }
    if (t == OffsetDateTime.class) {
      return d.atStartOfDay().atOffset(java.time.ZoneOffset.UTC);
    }
    if (t == ZonedDateTime.class) {
      return d.atStartOfDay(java.time.ZoneOffset.UTC);
    }
    if (t == java.sql.Timestamp.class) {
      return java.sql.Timestamp.valueOf(d.atStartOfDay());
    }
    if (t == java.sql.Date.class) {
      return java.sql.Date.valueOf(d);
    }
    if (t == java.util.Date.class) {
      return java.util.Date.from(d.atStartOfDay(java.time.ZoneOffset.UTC).toInstant());
    }
    return null;
  }

  static String ownerOf(String className) {
    int dollar = className.indexOf('$');
    return dollar < 0 ? className : className.substring(0, dollar);
  }
}
