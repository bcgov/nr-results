package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Set;

/**
 * {@code RESULTS_SILVICULTURE_PROJECT.validate} and its defaults (nr-mof-db {@code PACKAGE_BODIES/V9.00878}
 * 689-1016, 1532-1573; docs/legacy/plsql-catalog.md "RESULTS_SILVICULTURE_PROJECT.validate", ".add", ".change"),
 * one method per rule. Every rule accumulates (legacy appended {@code key:args;} and carried on).
 */
public final class SilvProjectRules {

  public static final String PLANNED = "PLN";
  public static final String ACTIVE = "ACT";
  public static final String COMPLETE = "COM";
  public static final String CANCELLED = "CAN";

  private SilvProjectRules() {}

  /** {@code c_activity}: all activities of the project and those with a completion date. */
  public record ActivityCounts(long all, long completed) {}

  /**
   * The column values a save writes (the package's {@code g_*} after every setter). Empty text is NULL (Oracle).
   */
  public record Values(
      String silvBaseCode,
      BigDecimal fiscalYear,
      Long orgUnitNo,
      String projectSequence,
      String projectLocation,
      String projectStatusCode,
      String clientNumber,
      LocalDate startDate,
      LocalDate viewDate,
      String coordinatorUserid,
      BigDecimal overheadCost,
      String crewContractHireCode,
      String distAdminZone,
      String unitBidCode) {

    Values withStatus(String s) {
      return new Values(silvBaseCode, fiscalYear, orgUnitNo, projectSequence, projectLocation, s, clientNumber,
          startDate, viewDate, coordinatorUserid, overheadCost, crewContractHireCode, distAdminZone, unitBidCode);
    }

    Values withFiscalYear(BigDecimal fy) {
      return new Values(silvBaseCode, fy, orgUnitNo, projectSequence, projectLocation, projectStatusCode,
          clientNumber, startDate, viewDate, coordinatorUserid, overheadCost, crewContractHireCode, distAdminZone,
          unitBidCode);
    }
  }

  /**
   * {@code derived_fiscal_year} (689-714): the fiscal year when set; else from the start date, April-December
   * belonging to the next year's fiscal year (BC fiscal year Apr 1 - Mar 31, named by its ending year); else NULL.
   */
  public static BigDecimal derivedFiscalYear(BigDecimal fiscalYear, LocalDate startDate) {
    if (fiscalYear != null) return fiscalYear;
    if (startDate == null) return null;
    int y = startDate.getYear();
    return BigDecimal.valueOf(startDate.getMonthValue() > 3 ? y + 1 : y);
  }

  /**
   * {@code validate_mandatories} (836-884), the five required columns in legacy order, then the contractor: a
   * project with any completed activity needs a client ({@code Proj.Cntrctr}).
   */
  static void mandatories(Values v, ActivityCounts c, java.util.List<RuleViolation> out) {
    if (v.silvBaseCode() == null) out.add(RuleViolation.error("sil.error.usr.required", "Project Type"));
    if (v.orgUnitNo() == null) out.add(RuleViolation.error("sil.error.usr.required", "Org Unit"));
    if (v.projectSequence() == null) out.add(RuleViolation.error("sil.error.usr.required", "Project Sequence"));
    if (v.startDate() == null) out.add(RuleViolation.error("sil.error.usr.required", "Start Date"));
    if (v.unitBidCode() == null) out.add(RuleViolation.error("sil.error.usr.required", "Unit Bid Code"));
    if (v.clientNumber() == null && c.completed() > 0) {
      out.add(RuleViolation.error("results.web.usr.database.record.Proj.Cntrctr"));
    }
  }

  /**
   * {@code validate_dup_project} (804-834): another project (not this one) has the same base, derived fiscal year,
   * org unit and sequence.
   */
  static RuleViolation duplicate(Long projectId, Long existingId) {
    if (existingId == null) return null;
    return existingId.equals(projectId == null ? -999999999999L : projectId) ? null
        : RuleViolation.error("results.web.usr.database.record.ProjDup");
  }

  /**
   * {@code validate_status} (886-926): only when the status differs from the stored one (always on insert), with
   * the activity counts: COM/CAN with some activity incomplete; PLN/ACT with every activity complete; ACT/COM with no
   * activity.
   */
  static void status(String newStatus, String storedStatus, ActivityCounts c, java.util.List<RuleViolation> out) {
    if (Objects.equals(nvl(newStatus, "!"), nvl(storedStatus, "!!"))) return;
    if (Set.of(COMPLETE, CANCELLED).contains(newStatus) && c.all() > 0 && c.all() != c.completed()) {
      out.add(RuleViolation.error("results.web.error.project.status.notCompleteCancelled"));
    }
    if (Set.of(PLANNED, ACTIVE).contains(newStatus) && c.all() > 0 && c.all() == c.completed()) {
      out.add(RuleViolation.error("results.web.error.project.status.notPlannedActive"));
    }
    if (Set.of(ACTIVE, COMPLETE).contains(newStatus) && c.all() == 0) {
      out.add(RuleViolation.error("results.web.error.project.status.notActiveComplete"));
    }
  }

  /** {@code validate_admin_zone} (771-802): with an org unit and a zone, the pair must exist. */
  static RuleViolation adminZone(Long orgUnitNo, String zone, boolean pairExists) {
    if (orgUnitNo == null || zone == null) return null;
    return pairExists ? null : RuleViolation.error("results.web.usr.database.record.AdmZnOrg");
  }

  /**
   * {@code validate_start_date} (716-747): with an org unit and an admin zone (legacy's copy/paste condition: no
   * check without a zone), no activity may be completed before the start date.
   */
  static RuleViolation startDate(Long orgUnitNo, String zone, long completedBefore) {
    if (orgUnitNo == null || zone == null) return null;
    return completedBefore > 0 ? RuleViolation.error("results.web.usr.database.record.Proj.StartDt") : null;
  }

  /** {@code set_add_defaults} (1003-1016): fiscal year derived, status Planned when blank. */
  static Values addDefaults(Values v) {
    Values out = v.withFiscalYear(derivedFiscalYear(v.fiscalYear(), v.startDate()));
    return out.projectStatusCode() == null ? out.withStatus(PLANNED) : out;
  }

  /**
   * {@code set_change_defaults} (1532-1573): when the user left the status unchanged, a project not Cancelled or
   * Complete whose activities are all complete becomes Complete; a blank status becomes Planned.
   */
  static String changeStatus(String newStatus, String storedStatus, ActivityCounts c) {
    String s = newStatus;
    if (Objects.equals(nvl(newStatus, "!"), nvl(storedStatus, "!")) && storedStatus != null
        && !Set.of(CANCELLED, COMPLETE).contains(storedStatus) && c.all() > 0 && c.completed() == c.all()) {
      s = COMPLETE;
    }
    return s == null ? PLANNED : s;
  }

  /**
   * {@code validate_remove} (955-1001): no activities ({@code childrenExist:Project,Activities}) and not Active or
   * Complete ({@code ProjDelStatus}); both accumulate.
   */
  static void remove(long activityCount, String status, java.util.List<RuleViolation> out) {
    if (activityCount > 0) {
      out.add(RuleViolation.error("results.web.usr.database.record.childrenExist", "Project", "Activities"));
    }
    if (ACTIVE.equals(status) || COMPLETE.equals(status)) {
      out.add(RuleViolation.error("results.web.usr.database.record.ProjDelStatus"));
    }
  }

  private static String nvl(String s, String d) {
    return s == null ? d : s;
  }
}
