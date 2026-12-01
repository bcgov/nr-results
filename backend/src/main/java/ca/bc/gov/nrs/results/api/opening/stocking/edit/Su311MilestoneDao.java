package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDates;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The parts of {@code RESULTS_MILESTONES} (nr-mof-db {@code PACKAGE_BODIES/V9.00869__RESULTS_MILESTONES.sql})
 * RESULTS311 calls: {@code DERIVE_STOCKING_STANDARD_INFO}, {@code CALCULATE_OBLIGATION_IND},
 * {@code REGEN_NO_REGEN_EDIT} (:249), {@code CREATE_MILESTONES} (:1501, :1383), {@code UPDATE_SU_MILESTONES}
 * (:1194), {@code CALCULATE_DATA}, {@code INSERT_MILESTONE} (:682), {@code DELETE_MILESTONE} (:730).
 * Every STOCKING_MILESTONE write is audited ({@code RESULTS_SM_AR_IUD_TRG}) under the event in force.
 */
@Repository
public class Su311MilestoneDao {

  static final String MILESTONE_ROW = "SELECT * FROM the.stocking_milestone"
      + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type";

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;

  public Su311MilestoneDao(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  /**
   * {@code DERIVE_STOCKING_STANDARD_INFO}: RG late offset (regen delay), FG and NR early/late offsets and the three
   * declared dates ('YYYY-MM-DD'); obligation = {@code CALCULATE_OBLIGATION_IND} ('N' when an NR row exists).
   * An unknown or new SU gives all NULL and 'Y'.
   */
  public record Derived(String obligation, Integer regenDelay, String regenDeclared, Integer fgEarly, Integer fgLate,
      String fgDeclared, Integer nrEarly, Integer nrLate, String nrDeclared) {
    static final Derived NONE = new Derived("Y", null, null, null, null, null, null, null, null);

    Su311Locks.Declared declared() {
      return new Su311Locks.Declared(nz(regenDeclared), nz(fgDeclared), nz(nrDeclared));
    }
  }

  public Derived derive(Long ssu) {
    if (ssu == null) return Derived.NONE;
    List<Map<String, Object>> rows = jdbc.queryForList("SELECT silv_milestone_type_code, early_offset_years,"
        + " late_offset_years, TO_CHAR(declared_date, 'YYYY-MM-DD') declared"
        + " FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu", new MapSqlParameterSource("ssu", ssu));
    String obl = "Y";
    Integer rg = null;
    String rgD = null;
    Integer fgE = null;
    Integer fgL = null;
    String fgD = null;
    Integer nrE = null;
    Integer nrL = null;
    String nrD = null;
    for (Map<String, Object> r : rows) {
      String type = (String) r.get("SILV_MILESTONE_TYPE_CODE");
      Integer early = intOrNull(r.get("EARLY_OFFSET_YEARS"));
      Integer late = intOrNull(r.get("LATE_OFFSET_YEARS"));
      String declared = (String) r.get("DECLARED");
      switch (type == null ? "" : type) {
        case "RG" -> {
          rg = late;
          rgD = declared;
        }
        case "FG" -> {
          fgE = early;
          fgL = late;
          fgD = declared;
        }
        case "NR" -> {
          obl = "N";
          nrE = early;
          nrL = late;
          nrD = declared;
        }
        default -> {
          // PH carries no offsets.
        }
      }
    }
    return new Derived(obl, rg, rgD, fgE, fgL, fgD, nrE, nrL, nrD);
  }

  /** The SU has milestones (the list cursor's obligation, MIN(DECODE(type,'NR','N','Y')), is NULL without). */
  public boolean hasAny(long ssu) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu",
        new MapSqlParameterSource("ssu", ssu), Integer.class);
    return n != null && n > 0;
  }

  /** {@code CALCULATE_OBLIGATION_IND}: 'N' when the SU has an NR milestone, else 'Y'. */
  public String obligation(long ssu) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.stocking_milestone"
        + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = 'NR'",
        new MapSqlParameterSource("ssu", ssu), Integer.class);
    return n != null && n > 0 ? "N" : "Y";
  }

  /**
   * {@code REGEN_NO_REGEN_EDIT} online: Y to N with a declared RG/FG, or N to Y with a declared NR ("declared":
   * declared date, user and indicator all set) is "Obligations cannot be modified because milestones have been
   * declared." ({@code MilestoneNR} / {@code MilestoneRG}).
   */
  public RuleViolation regenNoRegenEdit(long ssu, String oldObl, String newObl) {
    String declared = "SELECT COUNT(*) FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu"
        + " AND declared_date IS NOT NULL AND declared_userid IS NOT NULL AND declare_ind IS NOT NULL"
        + " AND silv_milestone_type_code IN (:types)";
    if ("Y".equals(oldObl) && "N".equals(newObl) && count(declared, ssu, List.of("RG", "FG")) > 0) {
      return RuleViolation.error("results.web.usr.database.record.MilestoneNR");
    }
    if ("N".equals(oldObl) && "Y".equals(newObl) && count(declared, ssu, List.of("NR")) > 0) {
      return RuleViolation.error("results.web.usr.database.record.MilestoneRG");
    }
    return null;
  }

  /**
   * {@code CREATE_MILESTONES(opening, ssu, regime, NULL x4, user, NULL)}: no regime gives PH, RG and FG with no
   * offsets; a regime gives PH, then RG + FG (obligation Y) or NR (N) with the regime's offsets; an unknown
   * regime gives nothing.
   */
  public void createMilestones(long openingId, long ssu, Long regimeId, UserContext user) {
    if (regimeId == null) {
      insert(openingId, ssu, "PH", null, null, user);
      insert(openingId, ssu, "RG", null, null, user);
      insert(openingId, ssu, "FG", null, null, user);
      return;
    }
    List<Map<String, Object>> regimes = jdbc.queryForList("SELECT regen_delay_offset_yrs, regen_obligation_ind,"
        + " no_regen_early_offset_yrs, no_regen_late_offset_yrs, free_growing_early_offset_yrs,"
        + " free_growing_late_offset_yrs FROM the.standards_regime WHERE standards_regime_id = :id",
        new MapSqlParameterSource("id", regimeId));
    for (Map<String, Object> r : regimes) {
      insert(openingId, ssu, "PH", null, null, user);
      String obl = (String) r.get("REGEN_OBLIGATION_IND");
      if ("Y".equals(obl)) {
        insert(openingId, ssu, "RG", null, intOrNull(r.get("REGEN_DELAY_OFFSET_YRS")), user);
        insert(openingId, ssu, "FG", intOrNull(r.get("FREE_GROWING_EARLY_OFFSET_YRS")),
            intOrNull(r.get("FREE_GROWING_LATE_OFFSET_YRS")), user);
      } else if ("N".equals(obl)) {
        insert(openingId, ssu, "NR", intOrNull(r.get("NO_REGEN_EARLY_OFFSET_YRS")),
            intOrNull(r.get("NO_REGEN_LATE_OFFSET_YRS")), user);
      }
    }
  }

  /**
   * {@code UPDATE_SU_MILESTONES}: a changed obligation (a NULL on either side is "unchanged") swaps NR for RG+FG
   * or RG+FG for NR (comment links deleted, comments orphaned as legacy); otherwise RG+FG or NR are rewritten
   * (no revision check, a missing row ignored). PH is always rewritten with no offsets.
   */
  public void updateSuMilestones(long openingId, long ssu, String newObl, String derivedObl, Integer delay,
      Integer fgEarly, Integer fgLate, Integer nrEarly, Integer nrLate, UserContext user) {
    boolean changed = newObl != null && derivedObl != null && !newObl.equals(derivedObl);
    if (changed) {
      if ("Y".equals(newObl)) {
        delete(ssu, "NR");
        insert(openingId, ssu, "RG", null, delay, user);
        insert(openingId, ssu, "FG", fgEarly, fgLate, user);
      } else if ("N".equals(newObl)) {
        delete(ssu, "RG");
        delete(ssu, "FG");
        insert(openingId, ssu, "NR", nrEarly, nrLate, user);
      }
    } else if ("Y".equals(derivedObl)) {
      update(openingId, ssu, "RG", null, delay, user);
      update(openingId, ssu, "FG", fgEarly, fgLate, user);
    } else {
      update(openingId, ssu, "NR", nrEarly, nrLate, user);
    }
    update(openingId, ssu, "PH", null, null, user);
  }

  /** RESULTS_311_APP_VAR.REMOVE steps 1 and 5: milestone comment links, then the milestones (audited). */
  public void removeSu(long ssu) {
    MapSqlParameterSource p = new MapSqlParameterSource("ssu", ssu);
    jdbc.update("DELETE FROM the.stocking_milestone_cmt_link WHERE stocking_standard_unit_id = :ssu", p);
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT * FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu FOR UPDATE", p);
    for (Map<String, Object> before : rows) {
      jdbc.update(
          "DELETE FROM the.stocking_milestone WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type",
          key(ssu, (String) before.get("SILV_MILESTONE_TYPE_CODE")));
      audit.record("STOCKING_MILESTONE", "D", before, null);
    }
  }

  // ── internals ────────────────────────────────────────────────────────

  /** {@code CALCULATE_DATA} + {@code INSERT_MILESTONE} (extent_feasible_declared_ind 'N'). */
  void insert(long openingId, long ssu, String type, Integer early, Integer late, UserContext user) {
    MilestoneDates.Due due = MilestoneDates.due(type, anchorDate(openingId, type), early, late);
    jdbc.update("INSERT INTO the.stocking_milestone (stocking_standard_unit_id, silv_milestone_type_code,"
            + " early_offset_years, late_offset_years, due_early_date, due_late_date, entry_timestamp, entry_userid,"
            + " revision_count, update_timestamp, update_userid, extent_feasible_declared_ind)"
            + " VALUES (:ssu, :type, :early, :late, :dueEarly, :dueLate, SYSDATE, :user, 1, SYSDATE, :user, 'N')",
        key(ssu, type).addValue("early", early).addValue("late", late)
            .addValue("dueEarly", sqlDate(due.early())).addValue("dueLate", sqlDate(due.late()))
            .addValue("user", user.userId()));
    audit.record("STOCKING_MILESTONE", "I", null, row(ssu, type));
  }

  /** The keyed UPDATE of {@code UPDATE_SU_MILESTONES} (no revision check; 0 rows is fine). */
  void update(long openingId, long ssu, String type, Integer early, Integer late, UserContext user) {
    MapSqlParameterSource k = key(ssu, type);
    List<Map<String, Object>> before = jdbc.queryForList(MILESTONE_ROW + " FOR UPDATE", k);
    if (before.isEmpty()) return;
    MilestoneDates.Due due = MilestoneDates.due(type, anchorDate(openingId, type), early, late);
    jdbc.update("UPDATE the.stocking_milestone SET early_offset_years = :early, late_offset_years = :late,"
            + " due_early_date = :dueEarly, due_late_date = :dueLate, update_userid = :user,"
            + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type",
        k.addValue("early", early).addValue("late", late).addValue("dueEarly", sqlDate(due.early()))
            .addValue("dueLate", sqlDate(due.late())).addValue("user", user.userId()));
    audit.record("STOCKING_MILESTONE", "U", before.get(0), row(ssu, type));
  }

  /** {@code DELETE_MILESTONE}: its comment links, then the row (the linked comments are orphaned, as legacy). */
  void delete(long ssu, String type) {
    MapSqlParameterSource k = key(ssu, type);
    jdbc.update("DELETE FROM the.stocking_milestone_cmt_link"
        + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type", k);
    List<Map<String, Object>> before = jdbc.queryForList(MILESTONE_ROW + " FOR UPDATE", k);
    jdbc.update("DELETE FROM the.stocking_milestone"
        + " WHERE stocking_standard_unit_id = :ssu AND silv_milestone_type_code = :type", k);
    for (Map<String, Object> b : before) audit.record("STOCKING_MILESTONE", "D", b, null);
  }

  /** {@code CALCULATE_DATA}'s anchor (the shared {@link MilestoneDates#anchorDate}). */
  LocalDate anchorDate(long openingId, String type) {
    return MilestoneDates.anchorDate(jdbc, openingId, type);
  }

  private Map<String, Object> row(long ssu, String type) {
    List<Map<String, Object>> r = jdbc.queryForList(MILESTONE_ROW, key(ssu, type));
    return r.isEmpty() ? null : r.get(0);
  }

  private int count(String sql, long ssu, List<String> types) {
    Integer n = jdbc.queryForObject(sql, new MapSqlParameterSource("ssu", ssu).addValue("types", types),
        Integer.class);
    return n == null ? 0 : n;
  }

  private static MapSqlParameterSource key(long ssu, String type) {
    return new MapSqlParameterSource("ssu", ssu).addValue("type", type);
  }

  private static Date sqlDate(LocalDate d) {
    return d == null ? null : Date.valueOf(d);
  }

  static Integer intOrNull(Object o) {
    return o == null ? null : ((Number) o).intValue();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
