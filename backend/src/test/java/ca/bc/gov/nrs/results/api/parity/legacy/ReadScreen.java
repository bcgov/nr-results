package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * One legacy screen read to compare: given an opening (or nothing, for searches), the cases to run. Each case is
 * one legacy procedure call and one new service call on the same input. Add a screen in {@link ReadScreens}.
 *
 * @param id          screen id used in the report and in {@code RESULTS_PARITY_SCREENS} ({@code 315})
 * @param perOpening  true: {@link #cases} runs for every sampled opening; false: once, with a null opening
 * @param description what is compared (report)
 * @param cases       builds the cases
 */
public record ReadScreen(String id, boolean perOpening, String description, CaseSource cases) {

  /** Builds the cases of a screen for one opening (null for a global screen). */
  @FunctionalInterface
  public interface CaseSource {
    List<Case> build(Context ctx, Long openingId) throws Exception;
  }

  /**
   * One comparison.
   *
   * @param subject      shown in the report ({@code opening 123 / ATU 456})
   * @param signature    the legacy procedure
   * @param legacyInputs its IN values by parameter name
   * @param modern       the new service call (its result is flattened with {@link ModernResult#of})
   * @param mapping      how the two line up
   */
  public record Case(String subject, ProcSignature signature, Map<String, ?> legacyInputs, Callable<Object> modern,
      ScreenMapping mapping) {}

  /** What a case builder can use: SQL for picking ids, Spring beans, the signed-in test user. */
  public record Context(NamedParameterJdbcTemplate jdbc, ApplicationContext beans, UserContext user,
      Set<String> roles) {

    public <T> T bean(Class<T> type) {
      return beans.getBean(type);
    }

    /** Ids from a query with an {@code :openingId} parameter (first column, as long). */
    public List<Long> ids(String sql, Long openingId) {
      return jdbc.queryForList(sql, new MapSqlParameterSource("openingId", openingId), Long.class);
    }

    public List<Map<String, Object>> rows(String sql, Long openingId) {
      return jdbc.queryForList(sql, new MapSqlParameterSource("openingId", openingId));
    }
  }

  public static ReadScreen opening(String id, String description, CaseSource cases) {
    return new ReadScreen(id, true, description, cases);
  }

  public static ReadScreen global(String id, String description, CaseSource cases) {
    return new ReadScreen(id, false, description, cases);
  }
}
