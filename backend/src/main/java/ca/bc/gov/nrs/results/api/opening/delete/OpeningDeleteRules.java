package ca.bc.gov.nrs.results.api.opening.delete;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** The RESULTS301 Delete rules: who may press it, and {@code RESULTS_301_OPENING_INQUIRY.VERIFY_DELETE}. */
@Component
public class OpeningDeleteRules {

  /** "Opening cannot be deleted because the cut block status does not equal 'DD' or 'EE'." */
  public static final String CUT_BLOCK = "results.web.error.opening.delete.cut.block";
  /** "Opening cannot be deleted because there are active {0}." */
  public static final String ACTIVE = "results.web.error.opening.delete";

  static final String CUT_BLOCK_STATUS =
      "SELECT COUNT(cb.block_status_st) FROM the.cut_block_open_admin cboa, the.cut_block cb"
          + " WHERE cboa.opening_id = :id AND cboa.cb_skey = cb.cb_skey AND cb.block_status_st NOT IN ('DD', 'EE')";
  static final String FOREST_COVERS = "SELECT COUNT(forest_cover_id) FROM the.forest_cover fc WHERE fc.opening_id = :id";
  static final String ACTIVITIES = "SELECT COUNT(activity_treatment_unit_id) FROM the.activity_treatment_unit atu"
      + " WHERE atu.opening_id = :id AND atu.results_ind = 'Y'";
  static final String DECLARED_MILESTONES =
      "SELECT COUNT(sm.stocking_standard_unit_id) FROM the.stocking_milestone sm, the.stocking_standard_unit ssu"
          + " WHERE ssu.opening_id = :id AND ssu.stocking_standard_unit_id = sm.stocking_standard_unit_id"
          + " AND sm.declared_date IS NOT NULL";
  static final String ADMIN_DISTRICT = "SELECT admin_district_no FROM the.opening WHERE opening_id = :id";

  /**
   * The caller as {@code ResultsUser} saw them for this button.
   *
   * @param systemAdmin legacy {@code getIsSystemAdmin()}: holds RESULTS_SYSTEM_ADMIN
   * @param approval    legacy {@code getIsApproval()}: holds RESULTS_APPROVAL itself (not via the hierarchy)
   */
  public record Caller(UserContext user, boolean systemAdmin, boolean approval) {}

  private final NamedParameterJdbcTemplate jdbc;

  public OpeningDeleteRules(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * {@code Results301OpeningInquiryForm.getDeleteEnabled()} (Results301OpeningInquiryForm.java:683-713),
   * which legacy applied only by disabling the button; enforced here because the API is the only gate.
   * <ul>
   *   <li>status RET or AMG: the button was disabled, so the status changed after the page was loaded:
   *       {@code results.web.usr.database.opening.status.changed} (422);</li>
   *   <li>neither SYSTEM_ADMIN nor APPROVAL held, or an APPROVAL holder outside the opening's admin
   *       district (checked even when the user also holds SYSTEM_ADMIN, as legacy did): 403.</li>
   * </ul>
   */
  public void assertDeleteEnabled(long openingId, String openingStatusCode, Caller caller) {
    if (openingStatusCode != null
        && ("RET".equalsIgnoreCase(openingStatusCode.trim()) || "AMG".equalsIgnoreCase(openingStatusCode.trim()))) {
      throw new BusinessRuleException(RuleViolation.error(OpeningWriteSupport.STATUS_CHANGED));
    }
    if (!caller.systemAdmin() && !caller.approval()) {
      throw new AccessDeniedException("Delete requires RESULTS_SYSTEM_ADMIN or RESULTS_APPROVAL");
    }
    if (caller.approval()) {
      List<Long> district = jdbc.queryForList(ADMIN_DISTRICT, new MapSqlParameterSource("id", openingId), Long.class);
      Long adminDistrict = district.isEmpty() ? null : district.get(0);
      if (!Objects.equals(caller.user().orgUnitNo(), adminDistrict)) {
        throw new AccessDeniedException("An approver may delete only openings of their own org unit");
      }
    }
  }

  /**
   * {@code VERIFY_DELETE} (nr-mof-db {@code PACKAGE_BODIES/V9.00797__RESULTS_301_OPENING_INQUIRY.sql:92-148}),
   * skipped by the caller for system admins ({@code p_user_is_sys_admin}). All four checks accumulate.
   */
  public void verifyDelete(long openingId) {
    MapSqlParameterSource id = new MapSqlParameterSource("id", openingId);
    List<RuleViolation> errors = new ArrayList<>();
    if (count(CUT_BLOCK_STATUS, id) > 0) errors.add(RuleViolation.error(CUT_BLOCK));
    if (count(FOREST_COVERS, id) > 0) errors.add(RuleViolation.error(ACTIVE, "Forest Covers"));
    if (count(ACTIVITIES, id) > 0) errors.add(RuleViolation.error(ACTIVE, "Activities"));
    if (count(DECLARED_MILESTONES, id) > 0) errors.add(RuleViolation.error(ACTIVE, "Milestones"));
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
  }

  private long count(String sql, MapSqlParameterSource p) {
    Long n = jdbc.queryForObject(sql, p, Long.class);
    return n == null ? 0 : n;
  }
}
