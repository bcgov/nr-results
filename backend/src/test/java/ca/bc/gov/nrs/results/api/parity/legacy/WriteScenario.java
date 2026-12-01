package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Table;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * One write scenario of {@code LegacyWriteParityIT}: the same change made once through the legacy procedure and
 * once through the new service, each on the same starting data in its own always-rolled-back transaction.
 * Add one in {@link WriteScenarios}.
 *
 * @param id          report id ({@code W305-prime})
 * @param description what the scenario does and the legacy section it follows
 * @param legacyPkg   the legacy package called (checked for COMMIT / autonomous transactions before use)
 * @param prepare     picks the data (read-only, outside any transaction); empty = nothing suitable on TEST
 * @param tables      the tables whose rows the scenario may touch, plus the audit tables
 * @param legacy      the legacy call(s)
 * @param modern      the new service call(s)
 */
public record WriteScenario(String id, String description, String legacyPkg, Preparer prepare,
    TableSource tables, LegacyRun legacy, ModernRun modern) {

  /** The data a scenario runs on: the opening, and whatever ids / values the calls need. */
  public record Setup(String subject, long openingId, Map<String, Object> values) {
    public String str(String key) {
      Object v = values.get(key);
      return v == null ? null : v.toString();
    }

    public Long num(String key) {
      Object v = values.get(key);
      return v == null ? null : Long.valueOf(v.toString());
    }

    /** The named SQL parameters for the table predicates. */
    public Map<String, Object> params(long auditMark) {
      Map<String, Object> p = new LinkedHashMap<>(values);
      p.put("openingId", openingId);
      p.put("auditMark", auditMark);
      return p;
    }
  }

  @FunctionalInterface
  public interface Preparer {
    Optional<Setup> prepare(Context ctx);
  }

  @FunctionalInterface
  public interface TableSource {
    List<Table> tables(Setup s);
  }

  @FunctionalInterface
  public interface LegacyRun {
    LegacyResult run(Context ctx, Setup s, LegacyProcCaller caller);
  }

  @FunctionalInterface
  public interface ModernRun {
    Object run(Context ctx, Setup s) throws Exception;
  }

  /** What a scenario can use. */
  public record Context(NamedParameterJdbcTemplate jdbc, ApplicationContext beans, UserContext user,
      Set<String> roles, List<Long> preferredOpenings) {

    public <T> T bean(Class<T> type) {
      return beans.getBean(type);
    }

    /**
     * First row of {@code sql}, tried with {@code alias.opening_id IN (RESULTS_PARITY_OPENINGS)} added in place of
     * the {@code /*OPENINGS*}{@code /} marker first, then without it.
     */
    public Optional<Map<String, Object>> first(String sql, String alias) {
      if (!preferredOpenings.isEmpty()) {
        String ids = preferredOpenings.stream().map(String::valueOf).collect(Collectors.joining(","));
        List<Map<String, Object>> r = jdbc.queryForList(
            sql.replace("/*OPENINGS*/", " AND " + alias + ".opening_id IN (" + ids + ")"), new MapSqlParameterSource());
        if (!r.isEmpty()) return Optional.of(r.get(0));
      }
      List<Map<String, Object>> r = jdbc.queryForList(sql.replace("/*OPENINGS*/", ""), new MapSqlParameterSource());
      return r.isEmpty() ? Optional.empty() : Optional.of(r.get(0));
    }

    /** The tombstone key check the screens send (loaded = current: nothing changed). */
    public TombstoneKeyCheck keyCheck(long openingId) {
      TombstoneKeys k = bean(TombstoneService.class).get(openingId, user).keys();
      return new TombstoneKeyCheck(openingId, k, k);
    }
  }

  /** The audit rows created by a run: events of the opening above the mark, and their details. */
  public static List<Table> auditTables() {
    List<Table> t = new ArrayList<>();
    t.add(Table.of("THE.RESULTS_AUDIT_EVENT",
        "opening_id = :openingId AND results_audit_event_id > :auditMark", "RESULTS_AUDIT_EVENT_ID"));
    t.add(Table.of("THE.RESULTS_AUDIT_DETAIL",
        "results_audit_event_id IN (SELECT e.results_audit_event_id FROM the.results_audit_event e"
            + " WHERE e.opening_id = :openingId AND e.results_audit_event_id > :auditMark)",
        "RESULTS_AUDIT_DETAIL_ID").ref("RESULTS_AUDIT_EVENT_ID", "THE.RESULTS_AUDIT_EVENT"));
    return t;
  }
}
