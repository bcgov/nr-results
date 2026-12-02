package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Snapshot;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Table;
import ca.bc.gov.nrs.results.api.security.ResultsAuthoritiesConverter;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.ResultSetMetaData;
import java.sql.Struct;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Oracle-side helpers for the legacy parity ITs: configuration from the environment, the signed-in test user,
 * always-rolled-back transactions, table snapshots and the PL/SQL commit check.
 */
public final class ParitySupport {

  /** Env: comma-separated opening ids to compare (added to the automatic sample). */
  public static final String ENV_OPENINGS = "RESULTS_PARITY_OPENINGS";
  /** Env: openings per sample category (default 1; 0 = only the configured ids). */
  public static final String ENV_SAMPLE = "RESULTS_PARITY_SAMPLE";
  /** Env: the test user's IDIR name (default PARITY_TEST; only written in rolled-back transactions). */
  public static final String ENV_USER = "RESULTS_PARITY_USER";
  /** Env: the test user's FAM roles, comma-separated (default RESULTS_SYSTEM_ADMIN). */
  public static final String ENV_ROLES = "RESULTS_PARITY_ROLES";
  /** Env: comma-separated screen ids to run (default all). */
  public static final String ENV_SCREENS = "RESULTS_PARITY_SCREENS";
  /** Env: fail the IT when an unexpected difference is found (default false: report only). */
  public static final String ENV_STRICT = "RESULTS_PARITY_STRICT";
  /**
   * Env: objects whose COMMIT was reviewed and is not on a read path (reads only; never honoured for writes).
   */
  public static final String ENV_REVIEWED = "RESULTS_PARITY_REVIEWED_COMMITS";

  /**
   * Reviewed for reads: the COMMIT is reached only by a write action of the package (docs/legacy/plsql-catalog.md
   * "Commit / transaction behaviour"). Never honoured by the write parity.
   */
  public static final Map<String, String> READ_REVIEWED = Map.of(
      "RESULTS_401_ATTACHMENTS", "COMMIT only after the OPENING_ATTACHMENT insert/update (SAVE); GET is read-only");

  private ParitySupport() {}

  public static String env(String name, String dflt) {
    String v = System.getenv(name);
    return v == null || v.isBlank() ? dflt : v.trim();
  }

  public static List<String> envList(String name) {
    String v = env(name, "");
    if (v.isEmpty()) return List.of();
    return Arrays.stream(v.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
  }

  public static List<Long> configuredOpenings() {
    return envList(ENV_OPENINGS).stream().map(Long::valueOf).toList();
  }

  public static boolean strict() {
    return "true".equalsIgnoreCase(env(ENV_STRICT, "false"));
  }

  public static boolean screenSelected(String id) {
    List<String> only = envList(ENV_SCREENS);
    return only.isEmpty() || only.stream().anyMatch(s -> s.equalsIgnoreCase(id));
  }

  // ------------------------------------------------------------------ user

  /** The test user's roles (canonical names, scope suffixes removed). */
  public static Set<String> roles() {
    Set<String> out = new LinkedHashSet<>();
    for (String r : envList(ENV_ROLES).isEmpty() ? List.of(ResultsRoles.SYSTEM_ADMIN) : envList(ENV_ROLES)) {
      String c = ResultsRoles.canonicalRoleFor(r);
      if (c != null) out.add(c);
    }
    return out;
  }

  /**
   * Signs the test user in (a synthetic Keycloak/FAM token in the SecurityContext), so
   * {@code UserContextService.current()} and {@code @webade.can} see it. Clear with {@link #signOut()}.
   */
  public static void signIn() {
    List<String> roles = envList(ENV_ROLES).isEmpty() ? List.of(ResultsRoles.SYSTEM_ADMIN) : envList(ENV_ROLES);
    String user = env(ENV_USER, "PARITY_TEST");
    Jwt jwt = Jwt.withTokenValue("parity").header("alg", "none").issuedAt(Instant.now())
        .expiresAt(Instant.now().plusSeconds(36000))
        .subject(user.toLowerCase(Locale.ROOT) + "@idir")
        .claim("identity_provider", "idir")
        .claim("idir_username", user.toUpperCase(Locale.ROOT))
        .claim("preferred_username", user.toLowerCase(Locale.ROOT) + "@idir")
        .claim("client_roles", roles)
        .build();
    var auth = new JwtAuthenticationToken(jwt, new ResultsAuthoritiesConverter().convert(jwt));
    SecurityContextHolder.getContext().setAuthentication(auth);
  }

  public static void signOut() {
    SecurityContextHolder.clearContext();
  }

  /** The tombstone user parameters legacy passed with every call ({@code ResultsAction.initTombstoneFromUser}). */
  public static Map<String, Object> userParams(UserContext u) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("P_USER_IS_MINISTRY_IND", u.ministryInd());
    m.put("P_USERID", u.userId());
    m.put("P_USER_CLIENT_NUMBER", u.clientNumber());
    m.put("P_USER_CLIENT_LOCN_CODE", u.clientLocnCode());
    m.put("P_USER_ORG_UNIT_NO", u.orgUnitNo() == null ? null : u.orgUnitNo().toString());
    return m;
  }

  /** {@code P_ACTION='GET'}, {@code P_NEW_OPENING_ID} (legacy auto "Go" on tab entry) plus the user. */
  public static Map<String, Object> tombstoneGet(long openingId, UserContext u) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("P_ACTION", "GET");
    m.put("P_NEW_OPENING_ID", Long.toString(openingId));
    m.putAll(userParams(u));
    return m;
  }

  // ------------------------------------------------------------------ transactions

  /** Runs {@code work} in a new transaction that is always rolled back. */
  public static <T> T rolledBack(PlatformTransactionManager tm, Supplier<T> work) {
    TransactionTemplate t = new TransactionTemplate(tm);
    t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return t.execute(status -> {
      status.setRollbackOnly();
      return work.get();
    });
  }

  // ------------------------------------------------------------------ snapshots

  /** Reads every watched table's rows (values as text; LOBs and objects summarised). */
  public static Snapshot snapshot(NamedParameterJdbcTemplate jdbc, List<Table> tables, Map<String, ?> params) {
    Map<String, Map<String, Map<String, String>>> out = new LinkedHashMap<>();
    for (Table t : tables) {
      List<Map<String, String>> rows = jdbc.query("SELECT * FROM " + t.name() + " WHERE " + t.where(),
          new MapSqlParameterSource(new HashMap<>(params)), (rs, n) -> {
            ResultSetMetaData md = rs.getMetaData();
            Map<String, String> row = new LinkedHashMap<>();
            for (int c = 1; c <= md.getColumnCount(); c++) {
              Object v = rs.getObject(c);
              String text;
              if (v instanceof Clob clob) text = clob.getSubString(1, (int) Math.min(clob.length(), 4000));
              else if (v instanceof Blob blob) text = "(blob " + blob.length() + " bytes)";
              else if (v instanceof Struct) text = "(object)";
              else if (v instanceof java.sql.Timestamp || v instanceof java.sql.Date) text = rs.getString(c);
              else text = ParityValues.text(v);
              row.put(md.getColumnLabel(c).toUpperCase(Locale.ROOT), text);
            }
            return row;
          });
      out.put(t.name(), TableEffects.keyRows(t, rows));
    }
    return new Snapshot(out);
  }

  // ------------------------------------------------------------------ commit check

  /**
   * Problems (COMMIT, ROLLBACK, autonomous transaction, dynamic DDL) in the source of {@code pkg}, everything it
   * depends on in schema THE (ALL_DEPENDENCIES, transitively; package specs pull their bodies in), and the
   * triggers of {@code tables}. Empty = safe to call inside the rolled-back transaction.
   */
  public static List<String> commitProblems(NamedParameterJdbcTemplate jdbc, String pkg, List<String> tables,
      boolean forRead) {
    Set<String> seen = new LinkedHashSet<>();
    List<String> queue = new ArrayList<>(List.of(pkg.toUpperCase(Locale.ROOT)));
    if (!tables.isEmpty()) {
      List<String> bare = tables.stream().map(t -> t.toUpperCase(Locale.ROOT).replaceFirst("^THE\\.", "")).toList();
      queue.addAll(jdbc.queryForList("SELECT trigger_name FROM all_triggers WHERE owner = 'THE'"
          + " AND table_name IN (:tables) AND status = 'ENABLED'", new MapSqlParameterSource("tables", bare),
          String.class));
    }
    while (!queue.isEmpty()) {
      String name = queue.remove(0);
      if (!seen.add(name)) continue;
      queue.addAll(jdbc.queryForList(
          "SELECT DISTINCT referenced_name FROM all_dependencies WHERE owner = 'THE' AND name = :name"
              + " AND type IN ('PACKAGE','PACKAGE BODY','PROCEDURE','FUNCTION','TRIGGER','TYPE BODY')"
              + " AND referenced_owner = 'THE'"
              + " AND referenced_type IN ('PACKAGE','PROCEDURE','FUNCTION','TYPE')",
          new MapSqlParameterSource("name", name), String.class));
    }
    Set<String> reviewed = new LinkedHashSet<>();
    if (forRead) {
      reviewed.addAll(READ_REVIEWED.keySet());
      envList(ENV_REVIEWED).forEach(r -> reviewed.add(r.toUpperCase(Locale.ROOT)));
    }
    List<String> problems = new ArrayList<>();
    for (String object : seen) {
      if (reviewed.contains(object)) continue;
      List<String> lines = jdbc.queryForList(
          "SELECT text FROM all_source WHERE owner = 'THE' AND name = :name"
              + " AND type IN ('PACKAGE BODY','PROCEDURE','FUNCTION','TRIGGER','TYPE BODY') ORDER BY type, line",
          new MapSqlParameterSource("name", object), String.class);
      problems.addAll(PlsqlSafety.scan(object, String.join("", lines)));
    }
    return problems;
  }
}
