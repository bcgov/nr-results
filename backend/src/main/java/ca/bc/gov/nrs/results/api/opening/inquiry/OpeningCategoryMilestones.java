package ca.bc.gov.nrs.results.api.opening.inquiry;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDates;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_MILESTONES.OPENING_CATEGORY} (body V9.00869 lines 1058-1186), called by
 * 301 CHANGE after the OPENING update: recompute every milestone's due dates from the
 * (already saved) category's compliance-date rule ({@code CALCULATE_DATA}).
 *
 * <p>Kept from legacy: the {@code p_open_category_code} argument is unused (the category
 * is re-read from OPENING); for an AMD/APP opening a MIL event
 * ("Opening/related details were modified.") is started before <em>each</em> milestone
 * update (reused within the same second, D11); the UPDATE bumps {@code revision_count}
 * but leaves {@code update_userid}/{@code update_timestamp} alone, and has no revision check.
 */
@Component
public class OpeningCategoryMilestones {

  static final String MIL_DESCRIPTION = "Opening/related details were modified.";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;

  public OpeningCategoryMilestones(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  /** One STOCKING_MILESTONE row read by {@code cur_milestones}. */
  record Milestone(long ssuId, String type, Integer earlyYears, Integer lateYears) {}

  public void recalculate(long openingId, UserContext user) {
    String status = first(jdbc.queryForList("SELECT opening_status_code FROM the.opening WHERE opening_id = :id",
        id(openingId), String.class));
    List<Long> ssus = jdbc.queryForList("SELECT stocking_standard_unit_id FROM the.stocking_standard_unit"
        + " WHERE opening_id = :id ORDER BY stocking_standard_unit_id", id(openingId), Long.class);
    for (Long ssu : ssus) {
      for (Milestone m : milestones(ssu)) {
        MilestoneDates.Due due = calculate(openingId, m);
        if ("AMD".equals(status) || "APP".equals(status)) {
          audit.startEvent(AuditEventRequest.forOpening(openingId, "MIL", MIL_DESCRIPTION, user.userId()));
        }
        update(m, due);
      }
    }
  }

  List<Milestone> milestones(long ssuId) {
    return jdbc.query("SELECT silv_milestone_type_code, early_offset_years, late_offset_years"
            + " FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu ORDER BY silv_milestone_type_code",
        new MapSqlParameterSource("ssu", ssuId),
        (rs, i) -> new Milestone(ssuId, rs.getString(1), intOrNull(rs.getObject(2)), intOrNull(rs.getObject(3))));
  }

  /** {@code CALCULATE_DATA} (the shared {@link MilestoneDates}): the rule's anchor date, then the due dates. */
  MilestoneDates.Due calculate(long openingId, Milestone m) {
    return MilestoneDates.due(m.type(), MilestoneDates.anchorDate(jdbc, openingId, m.type()), m.earlyYears(),
        m.lateYears());
  }

  /** The keyed UPDATE (offsets rewritten unchanged, due dates recomputed, revision + 1), audited per row. */
  private void update(Milestone m, MilestoneDates.Due due) {
    MapSqlParameterSource key = new MapSqlParameterSource("ssu", m.ssuId()).addValue("type", m.type());
    List<Map<String, Object>> before = jdbc.queryForList("SELECT * FROM the.stocking_milestone"
        + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type FOR UPDATE", key);
    jdbc.update("UPDATE the.stocking_milestone SET early_offset_years = :early, late_offset_years = :late,"
            + " due_early_date = :dueEarly, due_late_date = :dueLate, revision_count = revision_count + 1"
            + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type",
        new MapSqlParameterSource("ssu", m.ssuId()).addValue("type", m.type())
            .addValue("early", m.earlyYears()).addValue("late", m.lateYears())
            .addValue("dueEarly", due.early()).addValue("dueLate", due.late()));
    List<Map<String, Object>> after = jdbc.queryForList("SELECT * FROM the.stocking_milestone"
        + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type", key);
    for (int i = 0; i < before.size(); i++) {
      audit.record("STOCKING_MILESTONE", "U", before.get(i), i < after.size() ? after.get(i) : null);
    }
  }

  private static MapSqlParameterSource id(long openingId) {
    return new MapSqlParameterSource("id", openingId);
  }

  private static Integer intOrNull(Object o) {
    return o == null ? null : ((Number) o).intValue();
  }

  private static <T> T first(List<T> l) {
    return l.isEmpty() ? null : l.get(0);
  }
}
